package com.hiusers.mc.lensui.core

import kotlin.math.abs

// lensProject contains a 16:9 design plane with gain 1.64. Fill that plane exactly;
// on other aspect ratios expose additional world instead of stretching it.
internal const val FULLSCREEN_SCALE = 1.0 / (135.0 * STAGE_UNIT * 1.64)
internal val DESIGN = Rect(0.0,0.0,480.0,270.0)
internal val OVERSCAN = Rect(-240.0,-135.0,960.0,540.0)

/** Normal layout and pointer hits use 480 x 270. Only full-bleed paint extends past it. */
internal data class Box(val x: Int, val y: Int, val w: Int, val h: Int, val overscan: Boolean = false) {
    init {
        val frame = if (overscan) OVERSCAN else DESIGN
        require(w > 0 && h > 0 && x >= frame.x && y >= frame.y &&
            x.toDouble()+w <= frame.x+frame.w && y.toDouble()+h <= frame.y+frame.h) { "Invalid bounds: $this" }
    }
    val cx get() = x + w / 2.0
    val cy get() = y + h / 2.0
    fun overlaps(other: Box) = x < other.x + other.w && other.x < x + w && y < other.y + other.h && other.y < y + h
    fun contains(px: Double, py: Double) = px >= x && px < x + w && py >= y && py < y + h
}

// A null axis means relative zero: keep the *client's* latest rotation on that axis.
internal data class EdgeCorrection(val yaw: Float?, val pitch: Float?)

internal class Pointer(private val sensitivity: Double, private val localSensitivity: Int) {
    private val yawLimit = 240f / localSensitivity
    private val pitchLimit = 135f / localSensitivity
    var x = 240.0; private set
    var y = 135.0; private set
    // Inverse of absolute(): native screens release the mouse and can move it away
    // from the field. Resume from the last confirmed LensUI hotspot, not the OS cursor.
    val viewYaw get() = ((x - 240.0) / localSensitivity).toFloat()
    val viewPitch get() = ((y - 135.0) / localSensitivity).toFloat()
    private var yaw: Float? = null
    private var pitch = 0f

    fun rotation(nextYaw: Float, nextPitch: Float) {
        if (!nextYaw.isFinite() || !nextPitch.isFinite()) return
        yaw?.let {
            val delta = ((nextYaw.toDouble() - it) % 360 + 540) % 360 - 180
            x = (x + delta * sensitivity).coerceIn(0.0, 479.99)
            y = (y + (nextPitch - pitch) * sensitivity).coerceIn(0.0, 269.99)
        }
        yaw = nextYaw
        pitch = nextPitch
    }
    // The local renderer reads absolute look angles from ModelViewMat, not a stream of deltas.
    private fun wrappedYaw(raw: Float) = ((raw.toDouble() % 360 + 540) % 360) - 180
    fun absolute(nextYaw: Float, nextPitch: Float) {
        if (!nextYaw.isFinite() || !nextPitch.isFinite()) return
        val wrapped = wrappedYaw(nextYaw)
        x = (240 + wrapped * localSensitivity).coerceIn(0.0, 479.99)
        y = (135 + nextPitch.toDouble() * localSensitivity).coerceIn(0.0, 269.99)
    }
    // Recenter at the nearest boundary, not at the middle. This prevents accumulating
    // invisible travel beyond the panel or leaving the avatar outside the client frustum.
    fun correction(rawYaw: Float, rawPitch: Float): EdgeCorrection? {
        if (!rawYaw.isFinite() || !rawPitch.isFinite()) return null
        val angle = wrappedYaw(rawYaw).toFloat()
        val horizontal = if (abs(angle) > yawLimit + 0.2f) angle.coerceIn(-yawLimit, yawLimit) else null
        val vertical = if (abs(rawPitch) > pitchLimit + 0.2f) rawPitch.coerceIn(-pitchLimit, pitchLimit) else null
        if (horizontal == null && vertical == null) return null
        return EdgeCorrection(horizontal, vertical)
    }
    fun reset() { yaw = null }
    fun nearLimit() = abs(pitch) > 70 && yaw != null
}

// Advance widths measured from the 26.2 ASCII provider. Unifont fallback is conservative.
private const val asciiWidths = "42466662444626266666666666225656766666666466666666666666666464663666665662653666666646666664247"
internal fun vanillaAdvance(code: Int): Int = if(code in 32..126) asciiWidths[code-32]-'0' else 10

internal fun fitLabel(value: String, width: Int, tail: Boolean = false, advance: (Int)->Int = ::vanillaAdvance): String {
    val points = value.codePoints().toArray()
    val widths = points.map(advance)
    if (widths.sum() <= width) return value
    var remaining = width - advance('…'.code)
    if (remaining < 0) return ""
    var count=0
    for (i in points.indices) {
        remaining -= widths[if(tail) points.lastIndex-i else i]
        if (remaining < 0) break
        count++
    }
    return if (tail) "…"+String(points,points.size-count,count) else String(points,0,count)+"…"
}
