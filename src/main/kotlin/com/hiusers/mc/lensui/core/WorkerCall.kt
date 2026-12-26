package com.hiusers.mc.lensui.core

import com.hiusers.mc.lensui.LensCancellation
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean

/** Only immutable request data crosses to the worker. Completion never touches a view. */
internal class WorkerCall<T>(private val executor: Executor, private val now: () -> Long,
                             timeoutMillis: Long, private val stale: () -> Unit = {}, work: (LensCancellation) -> CompletionStage<out T>) {
    private val cancelled = AtomicBoolean()
    private val deadline = now() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
    private val result = CompletableFuture<T>()
    @Volatile private var pending: CompletableFuture<*>? = null
    private val task = FutureTask<Unit> {
        try {
            if (now() - deadline >= 0) throw TimeoutException()
            val future = work(LensCancellation { cancelled.get() }).toCompletableFuture()
            pending = future
            if (cancelled.get()) future.cancel(true)
            future.whenComplete { value,error ->
                when {
                    cancelled.get() -> { if (error==null) stale() }
                    now() - deadline >= 0 -> result.completeExceptionally(TimeoutException())
                    error != null -> result.completeExceptionally(error)
                    else -> result.complete(value)
                }
            }
        } catch (error: Throwable) {
            result.completeExceptionally(error)
        }
    }
    init {
        try { executor.execute(task) } catch (e: RejectedExecutionException) { result.completeExceptionally(e) }
    }
    fun poll(): Result<T>? {
        if (!result.isDone) {
            if (now() - deadline < 0) return null
            cancel()
            return Result.failure(TimeoutException())
        }
        return runCatching { result.join() }
    }
    fun cancel() {
        if (!cancelled.compareAndSet(false,true)) return
        if (result.isDone && !result.isCompletedExceptionally) stale()
        task.cancel(true)
        (executor as? ThreadPoolExecutor)?.remove(task)
        pending?.cancel(true)
    }
}
