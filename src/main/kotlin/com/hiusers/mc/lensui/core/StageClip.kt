package com.hiusers.mc.lensui.core

import kotlin.math.abs
import kotlin.math.roundToInt

// Wire constants shared with clip.glsl. The distribution tests pin the values on both sides.
internal const val STAGE_UNIT = 0.0035
internal const val CLIP_XY_TILE = 32
internal const val CLIP_Y_ORIGIN = 4096
internal const val CLIP_Z_TILE = 8
internal const val CLIP_EDGE_MASK = 511

/** Translation stamp read by the enhanced shader before it projects display vertices. */
internal data class StageClip(val x: Int, val y: Int, val z: Int) {
    companion object {
        fun forBox(bounds: Rect, visible: Box, pixel: Double): StageClip? {
            // The compact clip wire only encodes non-negative design-space edges.
            if (visible.x < 0 || visible.y < 0 || visible.x+visible.w > 480 || visible.y+visible.h > 270) return null
            // Leave a guard band at the translation tile boundaries for model vertices.
            val extent = maxOf(abs(bounds.x - 240), abs(bounds.x + bounds.w - 240),
                abs(bounds.y - 135), abs(bounds.y + bounds.h - 135))
            if (extent * pixel >= 14) return null
            val right = visible.x + visible.w
            val bottom = visible.y + visible.h
            val minX = if (bounds.x.roundToInt() < visible.x) visible.x + 1 else 0
            val maxX = if ((bounds.x + bounds.w).roundToInt() > right) right + 1 else 0
            val minY = if (bounds.y.roundToInt() < visible.y) visible.y + 1 else 0
            val maxY = if ((bounds.y + bounds.h).roundToInt() > bottom) bottom + 1 else 0
            // Zero leaves that edge open. Put the far edge of a vertical scroll first
            // so a common bottom crop only needs a small translation on one axis.
            val stamp = maxY.toLong() or (minY.toLong() shl 9) or (minX.toLong() shl 18) or (maxX.toLong() shl 27)
            if (stamp == 0L) return null
            return StageClip(
                x = (stamp.toInt() and 4095) * CLIP_XY_TILE,
                y = CLIP_Y_ORIGIN + ((stamp ushr 12).toInt() and 4095) * CLIP_XY_TILE,
                z = -((stamp ushr 24).toInt() + 1) * CLIP_Z_TILE,
            )
        }
    }
}
