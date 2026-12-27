package com.hiusers.mc.lensui.core

import com.hiusers.mc.lensui.LensPageStatus
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sign

/** The packet carries a hotbar position, not wheel direction. Decode before
 * batching, including the 8 -> 0 wrap. Never echo a correction for each turn. */
internal fun wheelSteps(from: Int, to: Int): Int {
    if (from !in 0..8 || to !in 0..8) return 0
    return (to - from + 13) % 9 - 4
}

/** Only adjacent, same-direction inputs may share a layout pass. */
internal class WheelBatch {
    private var steps = 0
    var turns = 0L; private set
    var batches = 0L; private set
    fun add(delta: Int, dispatch: (Int) -> Unit) {
        if (delta == 0) return
        if (steps != 0 && steps.sign != delta.sign) flush(dispatch)
        steps += delta
        turns += abs(delta)
    }
    fun flush(dispatch: (Int) -> Unit) {
        if (steps == 0) return
        val total = steps
        steps = 0
        batches++
        dispatch(total)
    }
}

/** Keep thumb geometry in absolute data coordinates. A sliding cache is
 * not the coordinate system the player is looking at. */
internal data class ScrollExtent(val start: Double, val limit: Double) {
    fun position(local: Int, travel: Int): Int {
        if (limit <= 0 || travel <= 0) return 0
        return ((start + local) * travel / limit).roundToInt().coerceIn(0,travel)
    }
    fun local(fraction: Double, windowLimit: Int): Int =
        (fraction.coerceIn(0.0,1.0) * limit - start).roundToInt().coerceIn(0,windowLimit)

    companion object {
        fun of(n: Node, status: LensPageStatus?, windowLimit: Int): ScrollExtent {
            val repeat = n.repeat
            val total = status?.totalCount
            if (repeat == null || status == null || total == null || total < status.loadedCount ||
                status.offset > total - status.loadedCount) return ScrollExtent(0.0,windowLimit.toDouble())
            val pitch = (repeat.rowHeight + n.gap).toDouble()
            return ScrollExtent(status.offset * pitch, windowLimit + (total - status.loadedCount) * pitch)
        }
    }
}

/** Per-viewport, bounded prediction. Motion is in rows per owner tick and
 * latency includes dispatch, query and publication. Never prefetch on idle. */
internal class PrefetchLead {
    private var last: Double? = null
    private var velocity = 0.0
    private var latencyTicks = 1.0
    var extra = 0; private set
    fun reset() { last = null; velocity = 0.0; extra = 0 }
    fun measured(nanos: Long) {
        val sample = (nanos / 50_000_000.0).coerceIn(1.0, 20.0)
        latencyTicks = maxOf(sample, latencyTicks * .75 + sample * .25)
    }
    fun observe(absolute: Double, remaining: Double, pageSize: Int): Int {
        val delta = absolute - (last ?: absolute)
        last = absolute
        velocity = when {
            abs(delta) < .001 -> velocity * .45
            velocity * delta <= 0 -> delta
            else -> delta * .6 + velocity * .4
        }
        val projected = velocity * (latencyTicks + 1.0)
        val lead = if (remaining * projected < 0) remaining else projected + remaining
        extra = if (abs(lead) < .12) 0 else lead.sign.toInt() *
            ceil(abs(lead)).toInt().coerceAtMost(pageSize / 2)
        return extra
    }
}
