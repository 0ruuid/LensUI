package com.hiusers.mc.lensui.core

import kotlin.math.roundToInt

/** Client game ticks, not day time. The legacy renderer takes the signed remainder modulo 24000.
 * Leave room for partial ticks and delayed updates inside each slot. See legacy-stage.glsl. */
internal class LegacyClock(scale: Double, gain: Int) {
    private val percent = (scale * 100).roundToInt().coerceIn(50, 130)
    private val slot = (gain - 7) * 81 + percent - 50
    val scale = percent / 100.0
    init { require(gain in 7..16) }
    fun ticks(editing: Boolean) = -1013L - 14L * (slot + if (editing) 810 else 0)
    companion object { const val REFRESH = 4 }
}
