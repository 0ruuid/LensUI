package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.*
import java.util.concurrent.*
import java.util.function.Consumer
import java.util.function.Supplier
import java.util.logging.Level
import java.util.logging.Logger

/** Poll only on the owning entity. Retirement drops all user code. */
internal class SessionScope(private val session: LensSession, private val workers: Executor,
                            private val log: Logger, private val checkOwner: () -> Unit) : LensScope {
    private class Job(val due: Long, val future: FutureTask<*>?, val invoke: Runnable) : LensTask {
        @Volatile var cancelled = false
        override fun cancel() { cancelled=true; future?.cancel(true) }
    }
    private val jobs=mutableListOf<Job>()
    private val cleanup=mutableListOf<Runnable>()
    private var age=0L
    private var closed=false
    private fun validate() {
        checkOwner()
        check(!closed && jobs.size < 128) { "Session task limit or closed scope" }
    }
    override fun delay(ticks: Int, task: Consumer<LensSession>): LensTask {
        validate()
        require(ticks >= 0)
        return Job(age+ticks.coerceAtLeast(1),null,Runnable { task.accept(session) }).also { jobs.add(it) }
    }
    override fun <T> async(work: Supplier<T>, thenOnOwner: Consumer<T>): LensTask {
        validate()
        val result = FutureTask(Callable { work.get() })
        workers.execute(result)
        return Job(age,result,Runnable { thenOnOwner.accept(result.get()) }).also { jobs.add(it) }
    }
    override fun onClose(task: Runnable): LensSubscription {
        validate()
        cleanup.add(task)
        return LensSubscription { checkOwner(); cleanup.remove(task) }
    }
    fun tick() {
        age++
        if (jobs.isEmpty()) return
        for (job in jobs.toList()) {
            if (closed) return
            if (job.cancelled) { jobs.remove(job); continue }
            if (job.due<=age && job.future?.isDone != false) {
                jobs.remove(job)
                safe(job.invoke)
            }
        }
    }
    private fun safe(task: Runnable) {
        try { task.run() } catch (e: Exception) { log.log(Level.WARNING,"LensUI scoped task failed",e) }
    }
    fun dispose(retired: Boolean=false) {
        if (closed) return
        closed=true
        jobs.forEach { it.cancel() }
        jobs.clear()
        if (!retired) cleanup.toList().forEach(::safe)
        cleanup.clear()
    }
}
