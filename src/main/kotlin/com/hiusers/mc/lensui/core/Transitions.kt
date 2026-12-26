package com.hiusers.mc.lensui.core

import kotlin.math.roundToInt

internal fun ease(name: String, fraction: Double): Double {
    val f = fraction.coerceIn(0.0, 1.0)
    return when (name) {
        "in" -> f * f
        "out" -> f * (2 - f)
        "in-out" -> f * f * (3 - 2 * f)
        else -> f
    }
}

internal data class Transition(
    val ticks: Int, val easing: String, val preset: String = "fade",
    val distance: Int = 6, val fromAlpha: Double = 0.0
) {
    fun progress(at: Int) = ease(easing, at.toDouble() / ticks)
}

internal data class Transitions(
    val layout: Transition? = null, val enter: Transition? = null, val leave: Transition? = null,
    val content: Transition? = null, val state: Transition? = null, val tooltip: Transition? = null,
    val sharedKey: String? = null
) {
    val spatial get() = layout != null || enter != null || leave != null || content != null || sharedKey != null
}

/** Retarget colors from their currently painted value. No timeline is kept for idle controls. */
internal class StateColors {
    private data class ColorTrack(val from: Int, val to: Int, val spec: Transition, val start: Int)
    private val colors = mutableMapOf<String, Int>()
    private val tracks = mutableMapOf<String, ColorTrack>()
    private var age = 0
    fun tick(): Boolean {
        if (tracks.isEmpty()) return false
        age++
        return true
    }
    val activeIds: Set<String> get() = tracks.keys
    fun changing(id: String) = id in tracks
    fun retain(ids: Set<String>) {
        tracks.keys.retainAll(ids)
        colors.keys.retainAll(ids)
    }
    fun sample(id: String, wanted: Int, spec: Transition): Int {
        val current = colors.getOrPut(id) { wanted }
        var track = tracks[id]
        if (track?.to != wanted) {
            if (current == wanted) {
                tracks.remove(id)
                return wanted
            }
            track = ColorTrack(current, wanted, spec, age)
            tracks[id] = track
        }
        val elapsed = age - track.start
        // First feedback is visible in the frame where hover/press changed.
        val t = track.spec.progress(elapsed + 1)
        if (elapsed + 1 >= track.spec.ticks) tracks.remove(id)
        fun channel(shift: Int): Int {
            val start = (track.from shr shift) and 255
            val end = (wanted shr shift) and 255
            return (start + (end - start) * t).roundToInt() shl shift
        }
        return (channel(16) or channel(8) or channel(0)).also { colors[id] = it }
    }
}
