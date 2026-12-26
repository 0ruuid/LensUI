package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.script.ScriptQueue
import java.util.concurrent.CompletionException
import kotlin.test.*

class ScriptQueueTest {
    @Test fun delayResumesOnlyOnTheOwnerTickAndCanScheduleAgain() {
        val queue = ScriptQueue()
        val trace = mutableListOf<String>()
        queue.delay(2).thenRun { trace += "first"; queue.delay(0).thenRun { trace += "next" } }
        queue.tick()
        assertTrue(trace.isEmpty())
        queue.tick()
        assertEquals(listOf("first"),trace)
        queue.tick()
        assertEquals(listOf("first","next"),trace)
    }

    @Test fun consoleDoesNotRunPlayerContinuationsOnTheGlobalThread() {
        val queue = ScriptQueue()
        val owner = Thread.currentThread()
        lateinit var global: Thread
        var resumed: Thread? = null
        val result = queue.submit({ run -> global = Thread(run) }) {
            check(Thread.currentThread() !== owner)
        }.thenRun { resumed = Thread.currentThread() }
        global.start()
        global.join(2000)
        assertFalse(result.isDone)
        queue.tick()
        assertSame(owner,resumed)
    }

    @Test fun discardBeforeAndAfterDispatchSuppressesStaleEffects() {
        val queue = ScriptQueue()
        lateinit var command: () -> Unit
        var called = false
        queue.submit({ command = it }) { called = true }
        queue.submit({ it() }) {}.thenRun { called = true }
        queue.delay(1).thenRun { called = true }
        queue.discard()
        command()
        queue.tick()
        assertFalse(called)
    }

    @Test fun commandFailureSurfacesOnTheOwnerTick() {
        val queue = ScriptQueue()
        val result = queue.submit({ it() }) { error("rejected") }
        assertFalse(result.isDone)
        queue.tick()
        assertEquals("rejected",assertFailsWith<CompletionException> { result.getNow(null) }.cause?.message)
    }
}
