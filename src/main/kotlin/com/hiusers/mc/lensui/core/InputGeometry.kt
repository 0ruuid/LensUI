package com.hiusers.mc.lensui.core

internal data class InputLabel(val text: String, val x: Double, val y: Double)
internal data class InputGeometry(val label: InputLabel?, val caret: Rect?)

internal fun inputGeometry(
    value: String, bounds: Rect, clip: Rect, size: Double, align: String,
    tail: Boolean = true, advance: (Int) -> Int = ::vanillaAdvance
): InputGeometry {
    val visible = bounds.intersect(clip) ?: return InputGeometry(null, null)
    val padding = minOf(8.0, bounds.w / 2)
    val fitted = fitLabel(value, ((bounds.w - 2 * padding) / size).toInt(), tail, advance)
    val points = fitted.codePoints().toArray()
    val advances = points.map(advance)
    val width = advances.sum() * size
    val x = when (align) {
        "left" -> bounds.x + padding
        "right" -> bounds.x + bounds.w - padding - width
        else -> bounds.x + (bounds.w - width) / 2
    }
    val y = bounds.y + bounds.h / 2
    val halfHeight = 4.5 * size

    // Keep the line's original position and draw only whole glyphs inside the viewport.
    var label: InputLabel? = null
    if (y - halfHeight >= visible.y && y + halfHeight <= visible.y + visible.h) {
        var start = 0.0
        var end = 0.0
        var offset = 0
        val shown = StringBuilder()
        for (i in points.indices) {
            val left = x + offset * size
            offset += advances[i]
            val right = x + offset * size
            if (left >= visible.x && right <= visible.x + visible.w) {
                if (shown.isEmpty()) start = left
                shown.appendCodePoint(points[i])
                end = right
            }
        }
        if (shown.isNotEmpty()) label = InputLabel(shown.toString(), (start + end) / 2, y)
    }

    // The anvil sends the value only. Anchor the preview caret at the fitted line's end.
    val caretX = if (points.isEmpty()) x - 0.5 else x + width + 1
    val caret = Rect(caretX, y - halfHeight, 1.0, 2 * halfHeight).intersect(visible)
    return InputGeometry(label, caret)
}
