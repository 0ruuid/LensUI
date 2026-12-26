package com.hiusers.mc.lensui.script

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue

/** One invocation, one owner. Only submit()'s callback can run on the global thread.
 * No continuation is completed there: completing it may immediately run more Kether. */
internal class ScriptQueue {
    private data class Timer(val due: Long, val result: CompletableFuture<Any?>)
    private val timers = mutableListOf<Timer>()
    private val ready = ConcurrentLinkedQueue<Runnable>()
    private var elapsed = 0L
    @Volatile private var stopped = false

    fun delay(ticks: Long): CompletableFuture<Any?> {
        check(!stopped)
        val future = CompletableFuture<Any?>()
        timers += Timer(elapsed + ticks.coerceAtLeast(1),future)
        return future
    }

    fun submit(schedule: (() -> Unit) -> Unit, work: () -> Unit): CompletableFuture<Any?> {
        check(!stopped)
        val future = CompletableFuture<Any?>()
        schedule {
            if (!stopped) {
                val result = runCatching(work)
                if (!stopped) ready.add(Runnable {
                    result.fold({ future.complete(null) }, { future.completeExceptionally(it) })
                })
            }
        }
        return future
    }

    fun tick() {
        elapsed++
        while (!stopped) {
            val work = ready.poll() ?: break
            work.run()
        }
        if (timers.isEmpty()) return
        // Detach before completion: the continuation may enqueue another delay or close the UI.
        val due = timers.filter { it.due <= elapsed }
        timers.removeAll(due)
        for (timer in due) if (!stopped) timer.result.complete(null)
    }

    fun discard() {
        stopped = true
        timers.clear()
        ready.clear()
    }
}
