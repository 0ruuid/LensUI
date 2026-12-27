package com.hiusers.mc.lensui.core

import kotlin.math.abs
import kotlin.math.roundToInt

internal fun scrollLimit(layout: Layout, id: String): Int = layout.limits[id]?.coerceAtLeast(0) ?: 0

/** Static scroll only: Layout owns the exact cumulative item starts. */
internal fun staticScrollStops(layout: Layout, id: String): List<Int> =
    layout.stops[id].orEmpty().ifEmpty { listOf(0, scrollLimit(layout,id)).distinct() }

internal fun itemStep(node: Node, layout: Layout): Int {
    if (node.repeat != null) return (node.repeat.rowHeight + node.gap).coerceAtLeast(1)
    val stops = staticScrollStops(layout,node.id)
    return (stops.getOrNull(1)?.minus(stops[0]) ?: 20).coerceAtLeast(1)
}

/** Snap a scrollbar position without constructing a dynamic stop list. */
internal fun snapScrollOffset(value: Int, node: Node, layout: Layout): Int {
    val limit = scrollLimit(layout,node.id)
    val raw = value.coerceIn(0,limit)
    if (!node.scrollSpec.snapToItems) return raw
    if (node.repeat == null) {
        return staticScrollStops(layout,node.id).minByOrNull { abs(it-raw) } ?: raw
    }
    val pitch = itemStep(node,layout)
    val lower = (raw / pitch) * pitch
    val upper = (lower + pitch).coerceAtMost(limit)
    return if (raw-lower <= upper-raw) lower else upper
}

internal fun dynamicRowIndex(node: Node, bindings: Bindings, itemId: String?): Int? {
    if (node.repeat == null || itemId == null) return null
    return bindings.rows(node).position(itemId)
}

internal fun dynamicRowOffset(node: Node, index: Int, inside: Int): Int =
    index * (node.repeat!!.rowHeight + node.gap) + inside

internal fun staticAnchorOffset(node: Node, layout: Layout, itemId: String?, inside: Int): Int? {
    val index = node.flowChildren.indexOfFirst { it.id == itemId }
    if (index < 0) return null
    val start = staticScrollStops(layout,node.id).getOrNull(index) ?: return null
    return start + inside
}

internal data class ScrollRegionState(
    var offset: Int = 0,
    var target: Int = 0,
    var age: Int = 0,
    var endEmitted: Boolean = false,
    var endPending: Boolean = false,
    var motion: ScrollMotion? = null,
) {
    fun rearm() {
        age = 0
        endEmitted = false
        endPending = false
    }

    fun settleAt(position: Int) {
        offset = position
        target = position
        motion = null
        endPending = false
    }

    fun clamp(limit: Int) {
        val visible = offset.coerceIn(0,limit)
        val destination = target.coerceIn(0,limit)
        if (visible != offset || destination != target) settleAt(visible)
    }
}

/** Monotone cubic with carried velocity and a hard stop at the new target. */
internal data class ScrollMotion(val start: Int, val target: Int, val ticks: Int,
                                 var age: Int = 0, val initialSpeed: Double = 0.0) {
    private val distance = (target - start).toDouble()
    private val tangent = if (initialSpeed * distance <= 0) 1.6
        else (initialSpeed * ticks / distance).coerceIn(1.0, 2.6)
    private var speed = initialSpeed
    fun step(): Int {
        val t = (++age / ticks.toDouble()).coerceAtMost(1.0)
        val rest = 1.0 - t
        val progress = t * t * (3.0 - 2.0*t) + tangent*t*rest*rest
        speed = distance * (6*t*rest + tangent*rest*(1-3*t)) / ticks
        return if (age >= ticks) target else (start + distance * progress).roundToInt()
    }
    fun retarget(from: Int, to: Int, duration: Int) =
        ScrollMotion(from, to, duration, initialSpeed = speed)
}
