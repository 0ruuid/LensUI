package com.hiusers.mc.lensui.core

/** Compiled once per page, never stores viewer data, layer indices or row objects. */
internal class BindingIndex(root: Node) {
    class Target(val source: Node, val owner: Node?)
    private val targets = hashMapOf<String, MutableSet<Target>>()
    private val structural = hashSetOf<String>()

    init { visit(root, null) }

    // Share preview dependencies with row editing; no expression scan at session creation.
    val previews = (structural + targets.keys).filter { ".preview." in it }
        .mapTo(hashSetOf()) { it.substringBefore('.') }

    private fun visit(n: Node, owner: Node?) {
        val target = Target(n, owner)
        fun index(expression: String?, reflow: Boolean = false) {
            if (expression == null || '$' !in expression) return
            for (match in binding.findAll(expression)) {
                val key = match.groupValues[1]
                if (reflow || n.transitions.spatial || n.type == Kind.TOOLTIP || owner?.canvas != null)
                    structural += key
                else targets.getOrPut(key) { linkedSetOf() }.add(target)
            }
        }
        index(n.visibleWhen, true)
        index(n.canvas?.focusOn, true)
        n.replayOn?.let(structural::add)
        index(n.enabledWhen, n.type.container || n.hover.duration > 0 || n.press.duration > 0)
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
        n.repeat?.let { visit(it.template, n) }
        n.children.forEach { visit(it, owner) }
    }

    /** null means structural work; an empty result means no consumer on this page. */
    fun affected(keys: Set<String>): Set<Target>? {
        if (keys.any(structural::contains)) return null
        val result = linkedSetOf<Target>()
        for (key in keys) targets[key]?.let(result::addAll)
        return result
    }
}
