package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.AuctionFixture.data
import com.hiusers.mc.lensui.AuctionFixture.fixture
import com.hiusers.mc.lensui.AuctionFixture.provider
import com.hiusers.mc.lensui.AuctionFixture.screen
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import kotlin.test.*

class PagedRowsTest {
    private val viewer=UUID.randomUUID()
    private val runNow=Executor { it.run() }
    private val query=RemoteQuery("",null,emptyMap())

    private fun pager(loader: PageProvider,policy: LensPagePolicy=LensPagePolicy(pageSize=16,cachePages=3),
                      clock: () -> Long=System::nanoTime) =
        PagedRows("auction",viewer,UUID.randomUUID(),policy,loader,runNow,{ Dataset.read(it) },clock)

    @Test fun hundredThousandRowsStayBoundedAndCursorCanReverse() {
        var reads=0
        val p=pager(provider {
            assertEquals(if (reads==0) null else it.offset.toString(),it.cursor)
            reads++
            data(it.offset,it.limit)
        })
        p.change(query)
        p.tick(null,false)
        while(p.status.hasNext) {
            assertTrue(p.more(true))
            assertFalse(p.more(true))
            p.tick(null,false)
            assertTrue(p.status.loadedCount<=48)
        }
        assertEquals(6250,reads)
        assertEquals(100000L,p.status.totalCount)
        assertEquals("g99999",p.rows.last()["id"])
        assertTrue(p.more(false))
        p.tick(null,false)
        assertEquals("g99936",p.rows.first()["id"])
        assertEquals(LensPageState.READY,p.status.state)
    }

    @Test fun debounceAndIgnoredCancellationCannotPublishAnOldResponse() {
        var clock=0L
        val seen=mutableListOf<LensPageRequest>()
        val stages=mutableListOf<CompletableFuture<LensPage>>()
        val p=pager(PageProvider(null) { req ->
            seen+=req
            object:CompletableFuture<LensPage>() { override fun cancel(interrupt: Boolean)=false }.also { stages+=it }
        },clock={clock})
        p.change(query)
        for (v in listOf("d","di","diam","diamond")) {
            clock+=50_000_000
            p.change(query.copy(search=v))
            p.tick(null)
        }
        assertTrue(seen.first().cancellation.isCancelled())
        assertEquals(1,seen.size)
        clock+=250_000_000
        p.tick(null)
        assertEquals("diamond",seen.last().search)
        stages[1].complete(data(0,4,4)); p.tick(null)
        stages[0].complete(data(0,5)); p.tick(null)
        assertEquals(1L,p.discarded)
        assertEquals(4,p.status.loadedCount)
        assertFalse(p.status.hasNext)
    }

    @Test fun failureKeepsPriorRowsAndRetriesTheFailedCursor() {
        var fail=true
        val p=pager(provider {
            if (it.offset>0 && fail) error("offline")
            data(it.offset,it.limit,19)
        })
        p.change(query);p.tick(null);p.more(true);p.tick(null)
        assertEquals(LensPageState.FAILED,p.status.state)
        assertEquals(16,p.rows.size)
        fail=false
        assertTrue(p.retry());p.tick(null)
        assertEquals(19,p.rows.size)
        assertFalse(p.status.hasNext)
    }

    @Test fun offsetSeekTimeoutAndClose() {
        var clock=0L
        val p=pager(PageProvider(null) {
            if (it.offset==0L) CompletableFuture<LensPage>() else CompletableFuture.completedFuture(data(it.offset,it.limit))
        },LensPagePolicy(mode=LensPaging.OFFSET),{clock})
        p.change(query)
        clock=9_000_000_000
        p.tick(null)
        assertEquals("timeout",p.status.error)
        assertTrue(p.seek(99980));p.tick(null)
        assertEquals(20,p.rows.size)
        assertTrue(p.more(false)); p.tick(null)
        assertEquals(99948L,p.status.offset)
        p.close()
        assertFalse(p.refresh())
    }

    @Test fun malformedAndOversizedPagesFailClosed() {
        val p=pager(provider { data(0,17) })
        p.change(query);p.tick(null)
        assertEquals("invalid",p.status.error)
        assertEquals(0,p.status.loadedCount)
        assertFails { screen(fixture.replace("\"query\",\n", "\"bad\",\n")) }
        assertFails { screen(fixture.replace("\"cachePages\": 3","\"cachePages\": 1")) }
    }

    @Test fun offsetWithoutCountCanEndOnFullBoundary() {
        val pager=pager(provider {
            LensPage(if(it.offset==0L) List(4) { i -> mapOf("id" to "id$i") } else emptyList())
        }, LensPagePolicy(4,1,mode=LensPaging.OFFSET))
        pager.change(query);pager.tick(null)
        assertTrue(pager.more(true));pager.tick(null)
        assertEquals(LensPageState.READY,pager.status.state)
        assertFalse(pager.status.hasNext)
        assertEquals(4,pager.rows.size)
    }

    @Test fun pagingSortPatchBurstKeepsVisibleRowsAndStartsOneRefresh() {
        var clock = 0L
        val requests = mutableListOf<LensPageRequest>()
        val p = pager(provider { requests += it; data(it.offset,it.limit) }, clock = { clock })
        p.change(query.copy(sort = LensSort("price",false)))
        p.tick(null)
        val store = RowStore(p.consume()!!)
        repeat(7) { index ->
            val edits = listOf(RowEdit("auction", RowOp.PATCH, listOf(mapOf(
                "id" to "g0", "price" to (100 + index).toString(), "stock" to "25"))))
            store.plan(edits)()
            p.edit(edits,store,setOf("price"),true)
            clock += 150_000_000
            p.tick(null)
            assertNull(p.consume())
            assertEquals(16,p.status.loadedCount)
            assertEquals(LensPageState.REFRESHING,p.status.state)
        }
        assertEquals("106",p.rows.first()["price"])
        assertEquals(1,requests.size)
        clock += 100_000_000
        p.tick(null)
        assertEquals(LensPageDirection.REFRESH,requests.last().direction)
        assertEquals(2,requests.size)
        assertEquals(0L,p.cancelled)
        p.tick(null)
        assertEquals(LensPageState.READY,p.status.state)
    }

    @Test fun staleSnapshotAndRepeatedCursorNeverJoinTheWindow() {
        val p=pager(provider {
            if (it.offset==0L) data(0,16) else LensPage(listOf(mapOf("id" to "g16")),"16","0",100000,2)
        })
        p.change(query);p.tick(null);p.more(true);p.tick(null)
        assertEquals(LensPageState.FAILED,p.status.state)
        assertEquals(16,p.rows.size)
    }
}
