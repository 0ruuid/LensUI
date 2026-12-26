package com.hiusers.mc.lensui.core

import com.hiusers.mc.lensui.LensEventType
import com.hiusers.mc.lensui.LensLoadState
import com.hiusers.mc.lensui.SourceSpec
import java.util.concurrent.*

/** Only load.get() runs off-thread. A detached FutureTask has no reference back to the UI. */
internal class SourceJobs(
    specs: Map<String,SourceSpec>, private val executor: Executor,
    private val status: MutableMap<String,String>, private val apply: (Dataset?) -> Unit,
    private val decode: (Map<String,*>) -> Dataset,
    private val report: (String,String) -> Unit, private val now: () -> Long = System::nanoTime
) {
    private class Job(val spec: SourceSpec) {
        var state: LensLoadState? = null
        var attempt = 0
        var deadline = 0L
        var task: FutureTask<Map<String,*>>? = null
    }
    private val jobs = specs.mapValues { Job(it.value) }
    private var closed = false
    var changed: (String,LensEventType) -> Unit = { _,_ -> }
    fun cancel(id: String) {
        val job=jobs[id] ?: return
        if (job.task==null) return
        cancel(job)
        job.state=null
        status.keys.removeAll { it.startsWith("load.$id.") }
        apply(null)
        changed(id,LensEventType.SOURCE_CANCELLED)
    }
    fun state(id: String) = jobs[id]?.state
    fun start() {
        for ((id,job) in jobs) if (!closed) launch(id,job)
        if (!closed && jobs.isNotEmpty()) apply(null)
    }
    fun load(id: String, retryOnly: Boolean): Boolean {
        val job = jobs[id] ?: return false
        if (closed || retryOnly && job.state != LensLoadState.FAILED) return false
        if (job.task != null) {
            val attempt = job.attempt
            cancel(id)
            // A cancellation listener can close the session or start its own reload.
            if (closed || attempt != job.attempt) return false
        }
        launch(id,job)
        if (!closed) apply(null)
        return true
    }
    private fun publish(id: String, job: Job, state: LensLoadState, error: String = "") {
        job.state = state
        val prefix = "load.$id."
        status[prefix+"loading"] = (state == LensLoadState.LOADING).toString()
        status[prefix+"ready"] = (state == LensLoadState.READY).toString()
        status[prefix+"failed"] = (state == LensLoadState.FAILED).toString()
        status[prefix+"attempt"] = job.attempt.toString()
        status[prefix+"error"] = error
        changed(id,when (state) {
            LensLoadState.LOADING -> LensEventType.SOURCE_LOADING
            LensLoadState.READY -> LensEventType.SOURCE_LOADED
            LensLoadState.FAILED -> LensEventType.SOURCE_FAILED
        })
    }
    private fun launch(id: String, job: Job) {
        val supplier = job.spec.load
        // A slow read may finish between two server ticks. Check the actual completion time
        // on the worker as well as expiring pending work on the main thread.
        val clock = now
        val deadline = clock() + TimeUnit.MILLISECONDS.toNanos(job.spec.timeoutMillis)
        val task = FutureTask(Callable {
            if (clock() - deadline >= 0) throw TimeoutException()
            val result = supplier.get()
            if (clock() - deadline >= 0) throw TimeoutException()
            result
        })
        job.task = task
        job.deadline = deadline
        job.attempt++
        publish(id,job,LensLoadState.LOADING)
        if (closed || job.task!==task) return
        try { executor.execute(task) } catch (_: RejectedExecutionException) {
            cancel(job); fail(id,job,"busy")
        }
    }
    private fun fail(id: String, job: Job, reason: String) {
        publish(id,job,LensLoadState.FAILED,reason)
        report(id,reason)
    }
    fun tick() {
        if (closed || jobs.isEmpty()) return
        for ((id,job) in jobs) {
            val task = job.task ?: continue
            if (!task.isDone) {
                if (now() - job.deadline < 0) continue
                cancel(job); fail(id,job,"timeout"); apply(null); continue
            }
            job.task = null
            val patch = try { decode(task.get()) } catch (e: Exception) {
                fail(id,job,when {
                    e.cause is TimeoutException -> "timeout"
                    e is ExecutionException -> "failed"
                    else -> "invalid"
                })
                apply(null); continue
            }
            apply(patch)
            publish(id,job,LensLoadState.READY)
        }
    }
    private fun cancel(job: Job) {
        val task = job.task ?: return
        job.task = null
        task.cancel(true)
        (executor as? ThreadPoolExecutor)?.remove(task)
    }
    fun close() {
        closed=true
        jobs.values.forEach(::cancel)
    }
}
