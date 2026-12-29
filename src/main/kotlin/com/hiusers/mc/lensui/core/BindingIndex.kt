package com.hiusers.mc.lensui.core

/** Compiled once per page, never stores viewer data, layer indices or row objects. */
internal class BindingIndex(root: Node) {
    class Target(val source: Node, val owner: Node?)
    private val targets = hashMapOf<String, MutableSet<Target>>()
    private val structural = hashSetOf<String>()

    // A cached flow is valid only for a fixed logical viewport. Scrollers and
    // canvases have their own windows, offsets and per-frame status updates.
    val fixed = root.walk().none { it.repeat != null || it.fitContent || it.type == Kind.SCROLL || it.type == Kind.CANVAS }
    private val boundaries = mutableMapOf<String, String>()
    private val unsafe = hashSetOf<String>()
    val scheduler = Invalidation(this)
    val stateKeys get() = (targets.keys + structural).filter { it.startsWith("state.") }.map { it.drop(6) }

    init { visit(root, null, null) }

    val boundaryIds = boundaries.values.toSet()
    fun boundary(keys: Set<String>): String? {
        if (!fixed) return null
        var parent: String? = null
        for (key in keys) {
            if (key in unsafe || key in targets) return null
            val candidate = boundaries[key] ?: continue
            if (parent != null && parent != candidate) return null
            parent = candidate
        }
        return parent
    }

    // Share preview dependencies with row editing; no expression scan at session creation.
    val previews = (structural + targets.keys).filter { ".preview." in it }
        .mapTo(hashSetOf()) { it.substringBefore('.') }

    private fun visit(n: Node, owner: Node?, parent: Node?) {
        val target = Target(n, owner)
        fun index(expression: String?, reflow: Boolean = false, boundary: String? = null) {
            if (expression == null || '$' !in expression) return
            for (match in binding.findAll(expression)) {
                val key = match.groupValues[1]
                if (reflow || n.transitions.spatial || n.type == Kind.TOOLTIP || owner?.canvas != null) {
                    structural += key
                    if (boundary == null || boundaries.getOrPut(key) { boundary } != boundary) unsafe += key
                } else targets.getOrPut(key) { linkedSetOf() }.add(target)
            }
        }
        index(n.visibleWhen, true, parent?.id)
        index(n.canvas?.focusOn, true)
        n.replayOn?.let { structural += it; unsafe += it }
        index(n.enabledWhen, n.type.container || n.hover.duration > 0 || n.press.duration > 0)
        n.visibleIf?.dependencies?.forEach { index(it,true,parent?.id) }
        n.enabledIf?.dependencies?.forEach { index(it,n.type.container || n.hover.duration>0 || n.press.duration>0) }
        n.variants.forEach { rule ->
            rule.condition.dependencies.forEach { index(it) }
            index(rule.text)
        }
        n.flow?.runs?.forEach { index(it.text) }
        n.hint?.let { tip ->
            index(tip.title)
            index(tip.compareItem)
            index(tip.compareTitle)
            tip.lines.forEach { index(it.text) }
        }
        index(n.text)
        index(n.colorBinding)
        index(n.placeholder)
        index(n.meter)
        index(n.actionContext)
        index(n.src)
        index(n.tooltip)
        index(n.tooltipItem)
        index(n.appearance?.skin)
        n.appearance?.equipment?.values?.forEach { index(it) }
        n.repeat?.let { visit(it.template, n, n) }
        n.children.forEach { visit(it, owner, n) }
    }

    /** null means structural work; an empty result means no consumer on this page. */
    fun affected(keys: Set<String>): Set<Target>? {
        if (keys.any(structural::contains)) return null
        val result = linkedSetOf<Target>()
        for (key in keys) targets[key]?.let(result::addAll)
        return result
    }
}
