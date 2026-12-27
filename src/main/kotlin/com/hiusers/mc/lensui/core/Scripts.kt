package com.hiusers.mc.lensui.core

/** The offline parser only validates references. TabooLib compiles the source on Paper. */
internal data class ScreenScripts(val sources: Map<String,String>, val events: Map<String,String>) {
    fun reference(name: Any?, path: String): String {
        require(name is String && name in sources) { "$path: unknown Kether script '$name'" }
        return name
    }

    fun events(raw: Map<*,*>, path: String, allowed: Set<String>): Map<String,String> {
        if ("on" !in raw) return emptyMap()
        val hooks = raw["on"] as? Map<*,*> ?: error("$path.on: expected object")
        return hooks.entries.associate { (event, target) ->
            require(event is String && event in allowed) { "$path.on: unsupported event $event" }
            event to reference(target,"$path.on.$event")
        }
    }

    fun behavior(raw: Map<*,*>, type: Kind, action: String?, path: String): Behavior {
        if (action?.startsWith("kether:") == true) reference(action.substringAfter(':'),"$path.action")
        val allowed = if (action == "select") setOf("select")
            else if (action?.startsWith("clear:") == true) setOf("clear")
            else when(type) {
            Kind.INPUT -> setOf("submit","cancel")
            Kind.SLIDER, Kind.CHECKBOX -> setOf("change")
            else -> emptySet()
        }
        val hooks = events(raw,path,allowed + when(type) {
            Kind.INPUT -> setOf("focus","blur","input")
            Kind.SCROLL -> setOf("scrollStart","scrollEnd","reachStart","reachEnd")
            Kind.CANVAS -> setOf("dragStart","dragEnd")
            else -> emptySet()
        } + setOf("hoverEnter","hoverLeave","doubleClick"))
        val condition = if ("condition" in raw) reference(raw["condition"],"$path.condition") else null
        val denied = if ("denied" in raw) reference(raw["denied"],"$path.denied") else null
        val cooldown = (raw["cooldown"] ?: 0) as? Int ?: error("$path.cooldown: expected ticks")
        require(cooldown in 0..1200) { "$path.cooldown: expected 0..1200 ticks" }
        require(denied==null || condition!=null) { "$path.denied requires condition" }
        if (condition!=null || cooldown>0 || hooks.isNotEmpty()) {
            require((type.control || type in setOf(Kind.SCROLL,Kind.CANVAS) || action!=null) && "meter" !in raw) { "$path: hooks require an interactive component" }
        }
        val input = raw["onInput"]?.let { event ->
            require(type == Kind.INPUT && event is String && event.startsWith("emit:") && id.matches(event.substringAfter(':'))) {
                "$path.onInput must be an input emit action"
            }
            event.substringAfter(':')
        }
        val debounce = (raw["debounceTicks"] ?: 3) as? Int ?: error("$path.debounceTicks: expected ticks")
        require(debounce in 1..40 && ("debounceTicks" !in raw || input != null)) {
            "$path.debounceTicks requires onInput and 1..40 ticks"
        }
        return Behavior(hooks,condition,denied,cooldown,input,debounce)
    }

    companion object {
        private val id = Regex("[a-z][a-z0-9_-]{0,47}")
        fun parse(raw: Map<*,*>): ScreenScripts {
            val source = (raw["scripts"] ?: emptyMap<String,String>()) as? Map<*,*> ?: error("scripts: expected object")
            require(source.size <= 128) { "At most 128 scripts per screen" }
            val scripts = source.entries.associate { (key, value) ->
                require(key is String && id.matches(key)) { "Invalid Kether script id: $key" }
                val text = when (value) {
                    is String -> value
                    is List<*> -> {
                        require(value.size in 1..128 && value.all { it is String }) { "scripts.$key: expected Kether lines" }
                        value.joinToString("\n")
                    }
                    else -> error("scripts.$key: expected Kether source")
                }.trim()
                require(text.isNotBlank() && text.length<=16384 && '\u0000' !in text) { "scripts.$key: invalid length or content" }
                require("\${" !in text) { "scripts.$key: use Kether &variables, never interpolate screen data" }
                key to text
            }
            val result = ScreenScripts(scripts,emptyMap())
            return result.copy(events=result.events(raw,"screen",setOf("open","page","close","sourceLoading","sourceLoaded","sourceFailed","sourceCancelled","pageAppended","rowsChanged","overlayOpen","overlayClose","overlayResult")))
        }
    }
}

internal data class Behavior(val hooks: Map<String,String>, val condition: String?, val denied: String?, val cooldown: Int,
                             val input: String?, val debounceTicks: Int)

/** One cooldown budget per viewer and component (including row identity). */
internal class Cooldowns {
    private val deadlines = mutableMapOf<String,Int>()
    fun accept(node: Node, tick: Int): Boolean {
        if (node.behavior.cooldown==0) return true
        if ((deadlines[node.id] ?: 0)>tick) return false
        if (deadlines.size>=128) deadlines.entries.removeIf { it.value<=tick }
        deadlines[node.id]=tick+node.behavior.cooldown
        return true
    }
}
