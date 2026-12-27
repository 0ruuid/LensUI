package com.hiusers.mc.lensui.core

import com.hiusers.mc.lensui.*
import java.util.concurrent.*

/** Owner-thread admission and publication. Timing out, leaving or superseding a
 * job revokes UI ownership only; a submitted transaction is never cancelled. */
internal class ActionJobs(
    private val handlers: Map<String, AsyncHandler>,
    private val workers: Executor,
    private val status: MutableMap<String, String>,
    private val invalidate: () -> Unit,
    private val now: () -> Long = System::nanoTime,
    private val complete: (LensIntent, Result<Map<String, *>>) -> Unit
) {
    private data class Lock(val scope: LensLockScope, val id: String, val page: String? = null)
    private class Job(val intent: LensIntent, val lock: Lock, val page: Long, val deadline: Long) {
        var detached = false
        val result = CompletableFuture<Map<String, *>>()
    }

    private val running = mutableListOf<Job>()
    private val queued = ArrayDeque<Job>()
    private val failedRows = linkedSetOf<String>()
    private var page = 0L
    private var closed = false

    fun contains(name: String) = name in handlers

    /** Owner-thread input gate. Escape/close and programmatic navigation stay
     * available. Repeated actions with a non-IGNORE policy reach admission. */
    fun allows(pageId: String, component: String, rowId: String?, action: String?): Boolean {
        if (closed) return false
        val next = handlers[action]?.options
        return running.none { job ->
            val scope = job.lock.scope
            val matches = when (scope) {
                LensLockScope.SESSION -> true
                LensLockScope.PAGE -> job.intent.pageId == pageId
                LensLockScope.COMPONENT -> job.intent.pageId == pageId && job.intent.componentId == component
                LensLockScope.ROW -> job.intent.pageId == pageId && job.intent.rowId == rowId
                LensLockScope.ACTION -> job.intent.action == action
                LensLockScope.CUSTOM -> false // Resolve once at submission, never on hover.
            }
            matches && handlers.getValue(job.intent.action).options.policy != LensActionPolicy.PARALLEL &&
                (next?.scope != scope || next.policy == LensActionPolicy.IGNORE)
        }
    }

    private fun lock(options: LensActionOptions, intent: LensIntent): Lock {
        val scope = options.scope
        return when (scope) {
            LensLockScope.SESSION -> Lock(scope, "")
            LensLockScope.PAGE -> Lock(scope, intent.pageId)
            LensLockScope.ACTION -> Lock(scope, intent.action)
            LensLockScope.COMPONENT -> Lock(scope, intent.componentId.also { require(it.isNotBlank()) }, intent.pageId)
            LensLockScope.ROW -> Lock(scope, requireNotNull(intent.rowId), intent.pageId)
            LensLockScope.CUSTOM -> Lock(scope, requireNotNull(options.key).apply(intent).also {
                require(it.isNotBlank() && it.length <= 128) { "Invalid action lock key" }
            })
        }
    }

    fun submit(intent: LensIntent): Boolean {
        if (!allows(intent.pageId, intent.componentId, intent.rowId, intent.action)) return false
        val handler = handlers[intent.action] ?: return false
        val options = handler.options
        val generation = page
        val key = try { lock(options, intent) } catch (failure: Exception) {
            if (!closed && generation == page) complete(intent, Result.failure(failure))
            return false
        }
        if (closed || generation != page) return false
        val busy = running.any { it.lock == key } || queued.any { it.lock == key }
        val job = Job(intent, key, page, now() + TimeUnit.MILLISECONDS.toNanos(options.timeoutMillis))
        if (busy) when (options.policy) {
            LensActionPolicy.IGNORE -> return false
            LensActionPolicy.QUEUE -> {
                if (queued.size >= MAX_JOBS) return false
                queued.addLast(job)
                publish(intent, false)
                return true
            }
            LensActionPolicy.LATEST -> {
                val replaced = (running + queued).filter { it.lock == key }
                val retired = replaced.toSet()
                running.removeAll(retired)
                queued.removeAll(retired)
                replaced.forEach { publish(it.intent) }
            }
            LensActionPolicy.PARALLEL -> Unit
        }
        if (running.size >= MAX_JOBS) return false
        start(job)
        return true
    }

    private fun start(job: Job) {
        val intent = job.intent
        val work = handlers.getValue(intent.action).work
        val result = job.result
        val deadline = job.deadline
        val clock = now
        running += job
        publish(intent, false)
        // Do not capture the session, controller or player in the worker.
        try {
            workers.execute {
                try {
                    if (clock() - deadline >= 0) throw TimeoutException()
                    work.apply(intent).whenComplete { patch, error ->
                        when {
                            clock() - deadline >= 0 -> result.completeExceptionally(TimeoutException())
                            error != null -> result.completeExceptionally(error)
                            else -> result.complete(patch ?: emptyMap<String,Any>())
                        }
                    }
                } catch (error: Throwable) {
                    result.completeExceptionally(error)
                }
            }
        } catch (error: RejectedExecutionException) {
            result.completeExceptionally(error)
        }
    }

    private fun publish(intent: LensIntent, failed: Boolean? = null) {
        val name = intent.action
        fun busy(matches: (LensIntent) -> Boolean) =
            running.any { matches(it.intent) } || queued.any { matches(it.intent) }
        status["session.busy"] = running.any { it.lock.scope == LensLockScope.SESSION }.toString()
        val pageKey = "@page/${intent.pageId}/busy"
        if (running.any { it.lock.scope == LensLockScope.PAGE && it.intent.pageId == intent.pageId })
            status[pageKey] = "true"
        else status.remove(pageKey)
        status["action.$name.busy"] = busy { it.action == name }.toString()
        if (failed != null) status["action.$name.failed"] = failed.toString()
        intent.rowId?.let { id ->
            val prefix = rowKey(intent.pageId, id, name)
            if (busy { it.action == name && it.pageId == intent.pageId && it.rowId == id })
                status[prefix + "rowBusy"] = "true"
            else status.remove(prefix + "rowBusy")
            val key = prefix + "rowFailed"
            if (failed == true) {
                failedRows += key
                status[key] = "true"
                if (failedRows.size > 128) {
                    val oldest = failedRows.first()
                    failedRows.remove(oldest)
                    status.remove(oldest)
                }
            } else if (failed == false) {
                failedRows.remove(key)
                status.remove(key)
            }
        }
        invalidate()
    }

    private fun finish(job: Job, result: Result<Map<String, *>>) {
        val current = !job.detached && job.page == page
        publish(job.intent, result.isFailure.takeIf { current })
        if (current) complete(job.intent, result)
    }

    fun tick() {
        if (closed || running.isEmpty() && queued.isEmpty()) return
        for (job in running.toList()) {
            if (closed) return
            val done = job.result.isDone
            if (!done && now() - job.deadline < 0 || !running.remove(job)) continue
            val result = if (done) runCatching { job.result.join() }
                else Result.failure(TimeoutException())
            finish(job, result)
        }
        for (job in queued.toList()) {
            if (closed) return
            val expired = now() - job.deadline >= 0
            if (!expired && (running.size >= MAX_JOBS || running.any { it.lock == job.lock })) continue
            if (!queued.remove(job)) continue
            if (expired) finish(job, Result.failure(TimeoutException())) else start(job)
        }
    }

    /** Forget stale writes without trying to roll back a running transaction. */
    fun forgetLayer(instance: Long) {
        for (job in running) if (job.intent.overlayInstanceId == instance) job.detached = true
        val dropped = queued.filter { it.intent.overlayInstanceId == instance }
        queued.removeAll(dropped.toSet())
        dropped.forEach { publish(it.intent) }
    }

    fun leave() {
        page++
        val dropped = queued.toList()
        queued.clear()
        dropped.forEach { publish(it.intent) }
        failedRows.forEach(status::remove)
        failedRows.clear()
        for (name in handlers.keys) status.remove("action.$name.failed")
    }

    fun close() {
        closed = true
        running.clear()
        queued.clear()
        failedRows.clear()
    }

    companion object {
        private const val MAX_JOBS = 32
        fun rowKey(page: String, row: String, action: String) = "@row/$page/$row/$action/"
    }
}
