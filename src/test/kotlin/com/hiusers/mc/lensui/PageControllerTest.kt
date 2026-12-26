package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.AuctionFixture.data
import com.hiusers.mc.lensui.AuctionFixture.provider
import com.hiusers.mc.lensui.AuctionFixture.screen
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import kotlin.test.*

class PageControllerTest {
    private val viewer=UUID.randomUUID()
    private val runNow=Executor { it.run() }

    private fun grid(pageSize: Int = 4) = TreeState(screen("""{
          "format":"lensui/v1","initial":"list","sources":{"products":{"type":"paged","pageSize":$pageSize,"cachePages":2}},
          "pages":{"list":{"type":"stack","id":"root","children":[
            {"type":"grid","id":"grid","w":160,"h":80,"columns":2,"rows":2,"items":"products",
             "template":{"id":"offer","type":"button","text":"offer","action":"select"}},
            {"type":"button","id":"next","text":"next","x":200,"w":50,"h":40,"action":"next:grid"},
            {"type":"button","id":"prev","text":"prev","x":280,"w":50,"h":40,"action":"prev:grid"}
          ]},"detail":{"type":"stack","id":"detail","children":[]}}
        }"""))

    @Test fun pageControllerPrefetchAndEvictionPreserveAnchor() {
        val state=TreeState(screen())
        val calls=mutableListOf<LensPageRequest>()
        val events=mutableListOf<LensEventType>()
        val controller=PageController(state,mapOf("auction" to provider { calls+=it; data(it.offset,it.limit) }),
            viewer,UUID.randomUUID(),runNow,{ Dataset.read(it) }) { type,_ -> events+=type }
        fun settle() { repeat(3) { controller.tick() } }
        settle()
        val original=state.bindings.store("auction")
        assertEquals(1,calls.size)
        assertEquals(5,state.layout.ranges.getValue("list").count())
        repeat(6) {
            state.scrollTo("list",Int.MAX_VALUE)
            fun top()=state.layout.layers.first { it.node.itemId!=null }.node.itemId
            val anchor=top()
            settle()
            assertEquals(anchor,top())
            assertEquals(it+2,calls.size)
        }
        assertSame(original,state.bindings.store("auction"))
        assertEquals(48,controller.get("auction")!!.status.loadedCount)
        state.scrollTo("list",0)
        settle()
        assertEquals(LensPageDirection.PREVIOUS,calls.last().direction)
        assertTrue(LensEventType.PAGE_APPENDED in events)
        state.values["reverse"]="true"
        settle()
        assertEquals(LensSort("price",true),calls.last().sort)
        assertEquals(0,state.offset("list"))
        controller.close()
    }

    @Test fun finiteGridCanTurnBothWaysAndRestoreWhenReturning() {
        val state=grid()
        val pages=PageController(state,mapOf("products" to provider { data(it.offset,it.limit,14) }),
            viewer,UUID.randomUUID(),runNow,{ Dataset.read(it) }) { _,_-> }
        fun settle() { repeat(3) { pages.tick() } }
        fun top()=state.layout.layers.first { it.node.itemId!=null }.node.itemId
        fun turn(x:Int) {
            state.pointer.absolute((x-240)/10f,-11.5f)
            state.click()
            settle()
        }
        settle()
        assertEquals("g0",top())
        turn(220);assertEquals("g4",top())
        turn(220);assertEquals("g8",top())
        assertTrue(state.switchTo("detail")); settle()
        assertTrue(state.navigate("back"));settle()
        assertEquals("g8",top())
        turn(300);assertEquals("g4",top())
        turn(300);assertEquals("g0",top())
    }

    @Test fun pagingEmptyAndInitialFailureSurviveLeaving() {
        val state = grid()
        var attempts = 0
        val pages = PageController(state, mapOf("products" to provider {
            if (++attempts == 1) error("offline")
            LensPage(emptyList())
        }), viewer, UUID.randomUUID(), runNow, { Dataset.read(it) }) { _, _ -> }
        fun leaveAndReturn() {
            assertTrue(state.switchTo("detail"))
            pages.leave()
            assertFalse(pages.retry("products"))
            assertFalse(pages.refresh("products"))
            assertTrue(state.navigate("back"))
            repeat(3) { pages.tick() }
        }
        repeat(2) { pages.tick() }
        leaveAndReturn()
        val source = pages.get("products")!!
        assertEquals(LensPageState.FAILED,source.status.state)
        assertEquals("failed",source.status.error)
        assertEquals(1,attempts)
        assertTrue(pages.retry("products"))
        repeat(2) { pages.tick() }
        leaveAndReturn()
        assertEquals(LensPageState.EMPTY,source.status.state)
        assertEquals("true",state.bindings.status["load.products.empty"])
        assertEquals(2,attempts)
    }

    @Test fun pagingGridConsumesScreensBeforeFetchingAndRetriesOriginalTurn() {
        val state = grid(8)
        val calls = mutableListOf<String?>()
        val pages = PageController(state, mapOf("products" to provider {
            calls += it.cursor
            if (calls.size == 2) error("offline")
            data(it.offset,it.limit,16)
        }), viewer, UUID.randomUUID(), runNow, { Dataset.read(it) }) { _, _ -> }
        fun top() = state.layout.layers.first { it.node.itemId != null }.node.itemId
        repeat(2) { pages.tick() }
        assertTrue(pages.control("products",1))
        assertEquals("g4",top())
        assertEquals(1,calls.size)
        assertTrue(pages.control("products",1))
        assertFalse(pages.control("products",1))
        repeat(2) { pages.tick() }
        assertTrue(state.switchTo("detail"))
        pages.leave()
        assertTrue(state.navigate("back"))
        pages.tick()
        assertEquals("g4",top())
        assertTrue(pages.retry("products"))
        pages.tick()
        val before = state.layoutCount
        pages.tick()
        assertEquals(before + 1,state.layoutCount)
        assertEquals("g8",top())
        assertTrue(pages.control("products",1))
        assertEquals("g12",top())
        assertFalse(pages.control("products",1))
        assertTrue(pages.control("products",-1))
        assertEquals("g8",top())
        assertEquals(listOf(null,"8","8"),calls)
    }

    @Test fun pagingCancellationIsIdempotentAndNeverSignalsSuccess() {
        val state = grid(8)
        val events = mutableListOf<LensEventType>()
        val calls = mutableListOf<LensPageRequest>()
        val pages = PageController(state, mapOf("products" to PageProvider(null) {
            calls += it
            if (it.direction == LensPageDirection.REFRESH) CompletableFuture.completedFuture(data(0,8))
            else CompletableFuture<LensPage>()
        }), viewer, UUID.randomUUID(), runNow, { Dataset.read(it) }) { type, _ -> events += type }
        pages.tick()
        assertTrue(pages.cancel("products"))
        assertFalse(pages.cancel("products"))
        repeat(3) { pages.tick() }
        assertEquals(1,calls.size)
        assertTrue(calls.first().cancellation.isCancelled())
        assertEquals(listOf(LensEventType.SOURCE_LOADING,LensEventType.SOURCE_CANCELLED),events)
        assertTrue(pages.refresh("products"))
        repeat(2) { pages.tick() }
        assertFalse(pages.cancel("products"))
        assertTrue(pages.control("products",1))
        assertTrue(pages.control("products",1))
        pages.tick()
        assertTrue(pages.control("products",-1))
        repeat(3) { pages.tick() }
        assertTrue(calls.last().cancellation.isCancelled())
        assertEquals(0,state.bindings.pages["grid"])
        assertEquals(2,events.count { it == LensEventType.SOURCE_CANCELLED })
        assertEquals(1,events.count { it == LensEventType.SOURCE_LOADED })
        assertFalse(LensEventType.PAGE_APPENDED in events)
    }

    @Test fun pagingOffWindowStockAndHiddenInvalidationDoNotFetch() {
        val state = grid()
        var reads = 0
        val pages = PageController(state, mapOf("products" to provider {
            reads++
            data(it.offset,it.limit)
        }), viewer, UUID.randomUUID(), runNow, { Dataset.read(it) }) { _, _ -> }
        fun edit(op: RowOp,id: String) {
            val edits = listOf(RowEdit("products",op,listOf(mapOf("id" to id,"stock" to "25"))))
            state.applyUpdates(null,emptySet(),edits)
            pages.edit(edits)
        }
        repeat(2) { pages.tick() }
        edit(RowOp.PATCH,"g9999")
        repeat(2) { pages.tick() }
        assertEquals(1,reads)
        assertEquals(4,pages.get("products")!!.status.loadedCount)
        assertTrue(state.switchTo("detail"))
        pages.leave()
        edit(RowOp.REMOVE,"g0")
        pages.tick()
        assertEquals(1,reads)
        assertTrue(state.navigate("back"))
        repeat(2) { pages.tick() }
        assertEquals(2,reads)
    }

    @Test fun pagingDebounceCancellationAndCloseInsideCallback() {
        val state = TreeState(screen())
        val events = mutableListOf<LensEventType>()
        lateinit var pages: PageController
        pages = PageController(state, mapOf("auction" to provider { data(it.offset,it.limit) }),
            viewer, UUID.randomUUID(), runNow, { Dataset.read(it) }) { type, _ ->
            events += type
            if (type == LensEventType.SOURCE_CANCELLED) pages.close()
        }
        repeat(2) { pages.tick() }
        state.values["query"] = "old"
        pages.tick()
        state.values["query"] = "new"
        pages.tick()
        assertFalse(pages.tick())
        assertEquals(1,events.count { it == LensEventType.SOURCE_CANCELLED })
        assertEquals(LensEventType.SOURCE_CANCELLED,events.last())
        assertFalse(pages.refresh("auction"))
    }

    @Test fun twoViewportsUseIndependentQueriesAndHorizontalRange() {
        val definition=screen("""{
          "format":"lensui/v1","initial":"main","pages":{"main":{"type":"stack","id":"root","children":[
           {"type":"scroll","direction":"row","id":"rail","items":"loot","w":90,"h":28,"itemWidth":30,
            "template":{"type":"text","id":"reward","text":"row"}},
           {"type":"scroll","id":"mail","items":"letters","y":40,"w":120,"h":60,"rowHeight":20,
            "template":{"type":"text","id":"line","text":"mail"}}]}}
        }""")
        val state=TreeState(definition)
        val pages=PageController(state,listOf("loot","letters").associateWith {
            provider { data(it.offset,it.limit) }
        },viewer,UUID.randomUUID(),runNow,{ Dataset.read(it) }) { _,_-> }
        repeat(4){pages.tick()}
        state.scrollTo("rail",100000)
        repeat(4){pages.tick()}
        assertEquals(64,pages.get("loot")!!.status.loadedCount)
        assertEquals(32,pages.get("letters")!!.status.loadedCount)
        assertEquals(0,state.offset("mail"))
        assertEquals(3,state.layout.ranges.getValue("rail").count())
    }
}
