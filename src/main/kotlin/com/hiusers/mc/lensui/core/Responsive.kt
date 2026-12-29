package com.hiusers.mc.lensui.core

import com.hiusers.mc.lensui.LensViewport

/** Only geometry may vary. All branches are parsed, budgeted and validated at load time. */
internal class Breakpoint(val id: String, private val criteria: Map<String,Double>, val screen: TreeScreen) {
    fun matches(view: LensViewport) = criteria.all { (key, limit) ->
        val actual = when (key.drop(3)) {
            "Width" -> view.guiWidth.toDouble()
            "Height" -> view.guiHeight.toDouble()
            "GuiScale" -> view.guiScale.toDouble()
            else -> view.aspect
        }
        if (key.startsWith("min")) actual >= limit else actual <= limit
    }

    companion object {
        private val idPattern = Regex("[a-z][a-z0-9_-]{0,47}")
        private val axes = listOf("Width", "Height", "GuiScale", "Aspect")
        private val allowed = setOf("x","y","w","h","anchor","pivot","gap","padding","grow","columns",
            "direction","size","align","visible","maxLines","lineHeight","valign","wrap")
        fun compile(source: Any?, build: (String, Map<String,Document>) -> TreeScreen): List<Breakpoint> {
            if (source == null) return emptyList()
            require(source is List<*> && source.size in 1..8) { "breakpoints: expected 1..8 entries" }
            val names = mutableSetOf("default")
            return source.map { entry ->
                val spec = entry.document("breakpoint")
                val id = spec["id"]
                require(id is String && idPattern.matches(id) && names.add(id)) { "Invalid or duplicate breakpoint $id" }
                val tests = (spec - setOf("id","overrides")).mapValues { (key,value) ->
                    require(key.take(3) in listOf("min","max") && key.drop(3) in axes &&
                        value is Number && value.toDouble() in 0.01..65535.0) { "$id: invalid threshold $key" }
                    value.toDouble()
                }
                require(tests.isNotEmpty() && axes.all { (tests["min$it"] ?: 0.0) <= (tests["max$it"] ?: Double.MAX_VALUE) }) {
                    "$id: missing or inconsistent breakpoint limits"
                }
                val patches = spec.section("overrides").mapValues { (node, value) ->
                    value.document("$id.$node").also { patch ->
                        require(patch.isNotEmpty() && patch.keys.all { it in allowed }) { "$id.$node: unsupported layout override" }
                    }
                }
                require(patches.size in 1..128) { "$id: expected 1..128 overrides" }
                Breakpoint(id, tests, build(id, patches))
            }
        }
    }
}

internal fun TreeScreen.forViewport(view: LensViewport?, name: String? = null): TreeScreen = when {
    name == "default" -> this
    name != null -> breakpoints.firstOrNull { it.id == name }?.screen ?: error("Unknown layout $name")
    view != null -> breakpoints.firstOrNull { it.matches(view) }?.screen ?: this
    else -> this
}
