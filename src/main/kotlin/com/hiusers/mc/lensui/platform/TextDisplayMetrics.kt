package com.hiusers.mc.lensui.platform

import com.hiusers.mc.lensui.core.StageClip

/**
 * Vanilla positions text from the bottom of the last line. Through 1.21.1 its
 * height is 10 * lines; from 1.21.2 it is 10 * lines - 1. The difference is
 * one glyph unit per display (not per line), before bitmap and world scaling.
 */
internal enum class TextDisplayMetrics(private val trailing: Int) {
    LEGACY(1), CURRENT(0);

    companion object {
        fun forViewer(viewer: MinecraftTarget?) =
            if (viewer != null && viewer.protocol < MinecraftTarget.V12102.protocol) LEGACY else CURRENT
    }

    data class Transform(val x: Float, val y: Float, val z: Float, val width: Float, val height: Float)

    fun transform(
        px: Double, py: Double, sx: Double, sy: Double, depth: Double, unit: Double,
        background: Boolean, backgroundOnly: Boolean, clip: StageClip?,
    ): Transform {
        val pixel = depth * unit
        val bearing = if (background) 0.5 else 1.0
        // Blank quads span [-1, lineHeight]. Keep the bottom fixed and normalize
        // their full height. Text (including rich tooltips) instead keeps its scale.
        val height = if (backgroundOnly) sy * 10.0 / (10 + trailing) else sy
        val baseline = if (backgroundOnly) 5 else 5 + trailing
        return Transform(
            ((px - 240 - sx * bearing) * pixel + (clip?.x ?: 0)).toFloat(),
            ((135 - py - sy * baseline) * pixel + (clip?.y ?: 0)).toFloat(),
            (-depth + (clip?.z ?: 0)).toFloat(),
            (sx * pixel * 40).toFloat(), (height * pixel * 40).toFloat(),
        )
    }
}
