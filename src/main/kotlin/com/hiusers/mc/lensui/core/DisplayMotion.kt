package com.hiusers.mc.lensui.core

import kotlin.math.abs

/** Display transformations are interpolated as a unit. Don't interpolate a
 * recycled actor or cross a clip stamp (those translations encode bits). */
internal object DisplayMotion {
    fun eligible(from: Placed?, to: Placed): Boolean {
        if (from == null || from.identity != to.identity || from.node.id != to.node.id ||
            from.node.type != to.node.type || from.retired || to.retired || !from.whole || !to.whole ||
            from.alpha != 1.0 || to.alpha != 1.0 || from.bounds == to.bounds ||
            from.node.itemId != to.node.itemId || from.node.actionContext != to.node.actionContext ||
            to.node.type in excluded) return false
        val a = from.bounds
        val b = to.bounds
        return abs(a.x-b.x) <= 48 && abs(a.y-b.y) <= 48 && abs(a.w-b.w) <= 24 && abs(a.h-b.h) <= 24
    }

    private val excluded = setOf(Kind.PLAYER,Kind.INPUT,Kind.SLIDER,Kind.TOOLTIP,Kind.SCROLL,Kind.CANVAS)
}

/** Start is an edge-triggered wire field and must be repeated even if zero.
 * Duration is sticky per entity, including when a display ID changes owners. */
internal class InterpolationClock {
    private val enabled = hashSetOf<Int>()
    var starts = 0L; private set

    inline fun apply(id: Int, animate: Boolean, put: (Int,Int) -> Unit) {
        if (animate) {
            if (enabled.add(id)) put(9,1)
            put(8,0)
            starts++
        } else if (enabled.remove(id)) put(9,0)
    }

    fun forget(id: Int) { enabled.remove(id) }
    fun clear() = enabled.clear()
}
