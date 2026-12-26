package com.hiusers.mc.lensui.core

import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/** Only the client is relocated. The server keeps the real player at the opening position. */
internal class StageAnchor(val x: Double, val y: Double, val z: Double) {
    companion object {
        // The server allocates non-negative teleport IDs. Never consume a real teleport confirmation.
        private val sequence = AtomicInteger()
        private const val RETRY_WINDOW = 20
        private const val MAX_REPAIRS = 3
    }

    val teleportId = sequence.incrementAndGet() or Int.MIN_VALUE
    private var window = 0
    private var repairs = 0

    // The stage signature in CameraOffset.x also carries the screen scale.
    fun contains(px: Double, py: Double, pz: Double) =
        abs(px - x) < 1e-7 && abs(py - y) < 1e-5 && abs(pz - z) < 1e-7

    fun canRepair(tick: Int): Boolean {
        if (tick - window >= RETRY_WINDOW) {
            window = tick
            repairs = 0
        }
        return ++repairs <= MAX_REPAIRS
    }
}

/** Bound the post-close filter even if a client never acknowledges a return. */
internal class StageReturn(val anchor: StageAnchor, private val started: Long) {
    fun expired(now: Long) = now - started >= 2_000_000_000L
}
