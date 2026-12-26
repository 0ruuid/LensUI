package com.hiusers.mc.lensui.runtime

/** Bounded recent samples. Sorting happens only when an operator reads stats. */
internal class MetricSamples(size: Int = 128) {
    private val samples = LongArray(size)
    private var next = 0
    private var count = 0

    fun add(value: Long) {
        samples[next] = value
        next = (next + 1) % samples.size
        if (count < samples.size) count++
    }

    fun p95(): Long {
        if (count == 0) return 0
        val sorted = samples.copyOf(count).apply { sort() }
        return sorted[(count * 95 + 99) / 100 - 1]
    }
}
