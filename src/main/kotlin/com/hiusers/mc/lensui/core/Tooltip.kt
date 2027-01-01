package com.hiusers.mc.lensui.core

import kotlin.math.roundToInt

/** Keep the hover delay independent of pointer movement within the same target. */
internal class TooltipState {
    private var target: String? = null
    private var delay = -1
    val visible get() = delay == 0

    fun focus(id: String?, hasTip: Boolean, ticks: Int = 5): Boolean {
        val next = id.takeIf { hasTip }
        if (next == target) return false
        target = next
        delay = if (hasTip) ticks else -1
        return true
    }

    fun due(): Boolean {
        if (delay <= 0) return false
        return --delay == 0
    }
}

internal fun tooltipBox(target: Box, message: String, size: Double, advance: (Int) -> Int = { 10 }): Box {
    val width = (message.codePoints().toArray().sumOf { advance(it) } * size + 14).roundToInt().coerceIn(22, 310)
    val height = (12 * size + 8).roundToInt()
    return tooltipBox(target, width, height)
}

internal fun tooltipBox(target: Box, width: Int, height: Int): Box {
    val x = (target.cx - width / 2.0).roundToInt().coerceIn(2, 478 - width)
    val above = target.y - height - 5
    val below = target.y + target.h + 5
    val y = when {
        above >= 2 -> above
        below + height <= 268 -> below
        target.y >= 270 - target.y - target.h -> 2
        else -> 268 - height
    }
    return Box(x, y, width, height)
}

internal fun pointerTooltipBox(pointer: Pointer, width: Int, height: Int): Box {
    val x = (pointer.x + 5 - width / 2.0).roundToInt().coerceIn(2, 478 - width)
    val below = pointer.y.roundToInt() + 13
    val above = pointer.y.roundToInt() - height - 6
    val y = when {
        below + height <= 268 -> below
        above >= 2 -> above
        pointer.y < 135 -> 268 - height
        else -> 2
    }
    return Box(x, y, width, height)
}

/** One envelope per viewer. The departing tooltip is visual only, never a hit target. */
internal class TooltipFade {
    var alpha = 0.0
        private set
    private var from = 0.0
    private var end = 0.0
    private var tick = 0
    private var motion: Transition? = null

    fun target(show: Boolean, spec: Transition?) {
        val wanted = if (show) 1.0 else 0.0
        if (end == wanted && (spec != null || motion == null)) return
        from = alpha
        end = wanted
        tick = 0
        motion = spec
        if (spec == null) alpha = end else advance()
    }

    fun advance(): Boolean {
        val spec = motion ?: return false
        alpha = from + (end-from)*spec.progress(++tick)
        if (tick >= spec.ticks) motion = null
        return true
    }
}

/** Comparison cards are kept together, never overlapping and never accepting input. */
internal fun hintBoxes(pointer: Pointer, sizes: List<Pair<Int,Int>>): List<Box> {
    require(sizes.size in 1..2)
    val gap = 4
    val limit = if (sizes.size == 1) 476 else (476-gap)/2
    val widths = sizes.map { it.first.coerceIn(1,limit) }
    val frame = pointerTooltipBox(pointer,widths.sum() + gap*(sizes.size-1),
        sizes.maxOf { it.second }.coerceIn(1,266))
    var x = frame.x
    return sizes.mapIndexed { i, size ->
        Box(x,frame.y,widths[i],size.second.coerceIn(1,frame.h)).also { x += widths[i] + gap }
    }
}
