package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.AuctionFixture.screen
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeoutException
import java.util.function.Function
import kotlin.test.*

class ActionJobsTest {
    private val viewer = UUID.randomUUID()
    private val session = UUID.randomUUID()
    private fun intent(row: String? = "g0", component: String = "list/$row/buy", page: String = "main",
                       action: String = "buy") =
        LensIntent(viewer, session, page, action, row, emptyMap(), emptyMap(), component)

    private class Harness(options: LensActionOptions, val status: MutableMap<String,String> = mutableMapOf()) {
        var time = 0L
        val pending = mutableListOf<CompletableFuture<Map<String,*>>>()
        val results = mutableListOf<Result<Map<String,*>>>()
        private val handler = AsyncHandler(options) {
            CompletableFuture<Map<String,*>>().also { future -> pending += future }
        }
        val jobs = ActionJobs(mapOf("buy" to handler, "sell" to handler), Executor { it.run() }, status, {}, { time }) {
            _, result -> results += result
        }
        fun finish(index: Int) {
            pending[index].complete(mapOf("id" to index))
            jobs.tick()
        }
    }

    @Test fun allSixLockScopesUseTheirOwnIdentity() {
        for (scope in LensLockScope.values()) {
            val key = if (scope == LensLockScope.CUSTOM) Function<LensIntent,String> { it.rowId!! } else null
            fun accepts(next: LensIntent): Boolean {
                val h = Harness(LensActionOptions(scope = scope, key = key))
                assertTrue(h.jobs.submit(intent()))
                assertFalse(h.jobs.submit(intent()))
                return h.jobs.submit(next)
            }
            assertEquals(scope in setOf(LensLockScope.COMPONENT, LensLockScope.ROW, LensLockScope.CUSTOM),
                accepts(intent("g1")), scope.name)
            assertEquals(scope in setOf(LensLockScope.PAGE, LensLockScope.ROW, LensLockScope.COMPONENT),
                accepts(intent(page = "other")), scope.name)
            assertEquals(scope == LensLockScope.COMPONENT, accepts(intent(component = "list/g0/other")), scope.name)
            assertEquals(scope == LensLockScope.ACTION, accepts(intent(action = "sell")), scope.name)
        }
    }

    @Test fun rowBindingOnlyDisablesTheSubmittedProductAndRecoversOnRetry() {
        val state = TreeState(screen())
        val h = Harness(LensActionOptions(scope = LensLockScope.ROW), state.bindings.status)
        assertTrue(h.jobs.submit(intent("g2")))
        state.refresh()
        assertFalse(state.layout.node("list/g2/list-buy")!!.enabled)
        assertTrue(state.layout.node("list/g1/list-buy")!!.enabled)
        assertTrue(h.jobs.submit(intent("g1")))
        h.pending[0].completeExceptionally(IllegalStateException())
        h.jobs.tick()
        state.refresh()
        val row = state.bindings.store("auction").get("g2")!!
        assertEquals("true", state.bindings.expand("\${action.buy.rowFailed}", row))
        assertTrue(state.layout.node("list/g2/list-buy")!!.enabled)
        assertEquals("true", h.status["action.buy.busy"])
        assertTrue(h.jobs.submit(intent("g2")))
        assertEquals("false", state.bindings.expand("\${action.buy.rowFailed}", row))
        h.finish(1)
        h.finish(2)
        assertEquals("false", h.status["action.buy.busy"])
    }

    @Test fun timeoutRevokesOnlyUiOwnershipAndQueueBudgetIncludesWait() {
        val h = Harness(LensActionOptions(LensActionPolicy.QUEUE, LensLockScope.ROW, 100))
        assertTrue(h.jobs.submit(intent()))
        assertTrue(h.jobs.submit(intent()))
        h.time = 101_000_000
        h.jobs.tick()
        assertEquals(2, h.results.size)
        assertTrue(h.results.all { it.exceptionOrNull() is TimeoutException })
        assertEquals(1, h.pending.size)
        assertFalse(h.pending[0].isCancelled)
        assertEquals("false", h.status["action.buy.busy"])
        assertTrue(h.jobs.submit(intent()))
        h.finish(0)
        assertEquals(2, h.results.size)
        assertEquals("true", h.status["action.buy.busy"])
        h.finish(1)
        assertEquals(1, h.results.last().getOrThrow()["id"])
    }

    @Test fun invalidKeysNeverReachTheWorkerAndLeavingDiscardsQueuedIntents() {
        assertFails { LensActionOptions(scope = LensLockScope.CUSTOM) }
        assertFails { LensActionOptions(timeoutMillis = 0) }
        val bad = Harness(LensActionOptions(scope = LensLockScope.CUSTOM, key = Function { " " }))
        assertFalse(bad.jobs.submit(intent()))
        assertTrue(bad.pending.isEmpty())
        assertTrue(bad.results.single().isFailure)
        val h = Harness(LensActionOptions(LensActionPolicy.QUEUE, LensLockScope.ROW))
        assertFalse(h.jobs.submit(intent(null)))
        assertTrue(h.jobs.submit(intent()))
        assertTrue(h.jobs.submit(intent()))
        h.jobs.leave()
        h.finish(0)
        assertEquals(1, h.pending.size)
        assertEquals(1, h.results.size)
        assertEquals("false", h.status["action.buy.busy"])
    }

    @Test fun actionPoliciesIsolateStaleResultsFromTransactions() {
        for (policy in LensActionPolicy.values()) {
            val stages=mutableListOf<CompletableFuture<Map<String,*>>>()
            val result=mutableListOf<String>()
            val handler=AsyncHandler(LensActionOptions(policy)) {
                CompletableFuture<Map<String,*>>().also { stages+=it }
            }
            val jobs=ActionJobs(mapOf("buy" to handler),Executor { it.run() },mutableMapOf(),{}) { _,r -> result+=r.getOrThrow()["v"].toString() }
            fun buy()=jobs.submit(LensIntent(viewer,viewer,"main","buy","one",emptyMap(),emptyMap()))
            assertTrue(buy())
            assertEquals(policy!=LensActionPolicy.IGNORE,buy())
            stages.first().complete(mapOf("v" to "1"));jobs.tick()
            if (stages.size==2) { stages.last().complete(mapOf("v" to "2"));jobs.tick() }
            assertEquals(when(policy) {
                LensActionPolicy.IGNORE -> listOf("1")
                LensActionPolicy.LATEST -> listOf("2")
                else -> listOf("1","2")
            },result)
            buy()
            jobs.close()
            assertFalse(stages.last().isCancelled)
        }
    }
}
