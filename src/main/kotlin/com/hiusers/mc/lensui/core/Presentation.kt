package com.hiusers.mc.lensui.core

internal fun parseInk(value: Any?, path: String): Int {
    require(value is String && value.matches(Regex("#?[a-fA-F0-9]{6}"))) { "$path: expected RGB" }
    return value.removePrefix("#").toInt(16)
}

/** Bounded, side-effect-free data comparisons. No Kether or executable strings. */
internal class Predicate private constructor(
    val operands: List<String>, private val op: String, private val children: List<Predicate>
) {
    val dependencies: List<String> = operands + children.flatMap { it.dependencies }

    fun test(read: (String) -> String): Boolean {
        when (op) {
            "all" -> return children.all { it.test(read) }
            "any" -> return children.any { it.test(read) }
            "not" -> return !children.single().test(read)
        }
        val left = read(operands[0])
        val right = read(operands[1])
        if (op == "eq") return left == right
        if (op == "ne") return left != right
        val a = left.toBigDecimalOrNull() ?: return false
        val b = right.toBigDecimalOrNull() ?: return false
        return when (op) {
            "gt" -> a > b
            "gte" -> a >= b
            "lt" -> a < b
            else -> a <= b
        }
    }

    companion object {
        fun parse(raw: Any, path: String): Predicate {
            var budget = 32
            fun part(v: Any?, depth: Int): Predicate {
                require(depth <= 6 && --budget >= 0) { "$path: condition too complex" }
                val (op,args) = v.document(path).entries.singleOrNull() ?: error("$path: expected one operator")
                if (op == "not") return Predicate(emptyList(),op,listOf(part(args,depth+1)))
                require(args is List<*> && args.size in 1..16) { "$path: invalid operands" }
                if (op == "any" || op == "all") return Predicate(emptyList(),op,args.map { part(it,depth+1) })
                require(op in setOf("eq","ne","lt","lte","gt","gte") && args.size == 2) { "$path: invalid comparison" }
                return Predicate(args.map {
                    require(it is Boolean || it is Number || it is String && it.length <= 128 &&
                        ('$' !in it || binding.matches(it))) { "$path: expected scalar or a whole binding" }
                    it.toString()
                },op,emptyList())
            }
            return part(raw,0)
        }
    }
}

internal data class Variant(val condition: Predicate, val text: String?, val color: Int?, val background: Int?) {
    companion object {
        fun parse(raw: Any?, path: String): List<Variant> {
            if (raw == null) return emptyList()
            require(raw is List<*> && raw.size in 1..12) { "$path: expected 1..12 variants" }
            return raw.map {
                val rule = it.document(path)
                require(rule.size >= 2 && rule.keys.all { it in setOf("when","text","color","background") })
                Variant(Predicate.parse(rule.getValue("when"),path),rule["text"]?.let { plainText(it,path,96) },
                    rule["color"]?.let { parseInk(it,path) },rule["background"]?.let { parseInk(it,path) })
            }
        }
    }
}

internal data class Hint(
    val title: String?, val lines: List<TextRun>, val compareItem: String?, val compareTitle: String,
    val background: Int?, val border: Int?, val color: Int, val size: Double, val width: Int, val delay: Int,
    val comparison: Visual? = null, val material: String? = null, val compareMaterial: String? = null
) {
    companion object {
        fun parse(raw: Any?, path: String): Hint? {
            if (raw == null) return null
            val spec = raw.document(path)
            require(spec.keys.all { it in setOf("title","lines","compareItem","compareTitle","background","border","color",
                "size","maxWidth","delay") }) { "$path: unknown hint property" }
            fun int(key: String, default: Int, range: IntRange) = if (key !in spec) default
                else (spec[key] as? Int)?.takeIf { it in range } ?: error("$path.$key invalid")
            val size = (spec["size"] ?: 0.93) as? Number ?: error("$path.size invalid")
            require(size.toDouble() in 0.5..1.5)
            return Hint(spec["title"]?.let { plainText(it,path,96) },parseRuns(spec["lines"],path),
                spec["compareItem"]?.let { plainText(it,path,96).also { expr -> require(binding.matches(expr)) } },
                plainText(spec["compareTitle"] ?: "当前装备",path,96),spec["background"]?.let { parseInk(it,path) },
                spec["border"]?.let { parseInk(it,path) },parseInk(spec["color"] ?: "#ffffff",path),
                size.toDouble(),int("maxWidth",212,48..320),int("delay",5,0..40))
        }
    }
}

internal data class SoundCue(val id: String, val volume: Float, val pitch: Float, val cooldown: Int) {
    companion object {
        private val names = setOf("hover","click","page","success","failure")
        private val soundId = Regex("(?:[a-z0-9._-]+:)?[a-z0-9_./-]{1,100}")
        fun parse(raw: Any?, path: String): Map<String,SoundCue> {
            if (raw == null) return emptyMap()
            return raw.document(path).mapValues { (key,v) ->
                require(key in names) { "$path: unknown sound $key" }
                val spec = if (v is String) mapOf("id" to v) else v.document(path)
                require(spec.keys.all { it in setOf("id","volume","pitch","cooldown") })
                val id = spec["id"]
                require(id is String && id.length <= 128 && id.matches(soundId)) { "$path.$key: invalid sound id" }
                val volume = ((spec["volume"] ?: 0.5) as? Number)?.toFloat()
                val pitch = ((spec["pitch"] ?: 1) as? Number)?.toFloat()
                val cooldown = (spec["cooldown"] ?: if (key == "hover") 3 else 1) as? Int
                require(volume != null && volume in 0f..1f && pitch != null && pitch in 0.5f..2f &&
                    cooldown != null && cooldown in 0..200) { "$path.$key: invalid sound settings" }
                SoundCue(id,volume,pitch,cooldown)
            }
        }
    }
}

internal class SoundGate {
    private val last = mutableMapOf<String,Int>()
    fun accept(event: String, cue: SoundCue, tick: Int): Boolean {
        if (cue.volume == 0f || last[event]?.let { tick-it < cue.cooldown } == true) return false
        last[event] = tick
        return true
    }
}

internal fun validState(default: Any?, raw: String) = when (default) {
    is Boolean -> raw == "true" || raw == "false"
    is Number -> raw.length <= 64 && raw.toDoubleOrNull()?.isFinite() == true && raw.toBigDecimalOrNull() != null
    is String -> raw.length <= 128 && raw.none { it.isISOControl() || it.code == 167 }
    else -> false
}
