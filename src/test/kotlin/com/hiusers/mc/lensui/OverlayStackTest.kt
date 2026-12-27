package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.LensOverlayKind.*
import com.hiusers.mc.lensui.LensOverlayReason.*
import kotlin.test.*

class OverlayStackTest {
    private val screen = AuctionFixture.screen()
    private val base = TreeState(screen)
    private val stack = OverlayStack(base, true)
    private val empty = Dataset.read(emptyMap<String, Any>())
    private fun present(layer: OverlayLayer) {
        repeat(layer.spec.screen.transition.duration) { layer.tree.advance() }
        layer.tree.markPresented()
        layer.presented = true
    }
    private fun open() = stack.push(MODAL, "confirm-purchase", LensOverlayOptions(), empty, "list/g2/list-buy")
    private fun point(x: Int, y: Int) = base.pointer.absolute((x-240)/10f,(y-135)/10f)

    @Test fun modalBlocksUnderlyingClicksThroughBothAnimationsAndReturnsOnce() {
        point(398,153)
        base.markPresented()
        val effect = assertIs<Effect.Overlay>(base.clickPresented { true })
        assertEquals("modal:confirm-purchase",effect.action)
        val layout = base.layout
        val modal = open()
        assertFalse(stack.acceptsInput)
        assertNull(base.presentedControl())
        assertSame(base.pointer,modal.tree.pointer)
        assertFails { open() }
        present(modal)
        assertNull(stack.invalid())
        assertTrue(stack.acceptsInput)
        assertEquals("GOLD_INGOT",modal.tree.layout.node("preview")!!.src)
        assertTrue(stack.outside())
        assertFalse(modal.spec.dismissOnOutside)
        assertNull(stack.current.clickPresented { true })
        point(299,181)
        assertFalse(stack.outside())
        assertEquals("resolve:confirm",assertIs<Effect.Overlay>(modal.tree.clickPresented { true }).action)
        assertTrue(stack.beginClose(RESOLVED,"confirm"))
        assertFalse(stack.beginClose(DISMISSED))
        assertFalse(stack.acceptsInput)
        assertTrue(modal.result!!.confirmed)
        assertEquals(1,modal.result!!.int("amount"))
        repeat(3) { modal.tree.advance() }
        assertTrue(modal.tree.finished)
        assertSame(modal, stack.pop())
        assertSame(base,stack.current)
        assertSame(layout, base.layout)
        assertNull(base.presentedControl())
    }

    @Test fun programmaticCloseDuringEditingCompletesExit() {
        val modal = open()
        present(modal)
        assertNotNull(modal.tree.focusField("amount"))
        modal.tree.change("7")
        assertTrue(stack.beginClose(RESOLVED,"confirm"))
        repeat(3) { modal.tree.advance() }
        assertTrue(modal.tree.finished)
        assertEquals(7,modal.result!!.int("amount"))
    }

    @Test fun cancelledEditorReturnsItsRolledBackValue() {
        val modal = open()
        present(modal)
        modal.tree.focusField("amount")
        modal.tree.change("6")
        assertTrue(stack.beginClose(DISMISSED))
        val result = assertNotNull(modal.result)
        assertEquals("1", result.values["amount"])
        assertEquals(modal.tree.values, result.values)
        assertFalse(result.confirmed)
    }

    @Test fun detachedActionCannotPublishFailureOrLaunchQueuedTransaction() {
        val result = java.util.concurrent.CompletableFuture<Map<String, *>>()
        val status = mutableMapOf<String, String>()
        var started = 0
        val handler = AsyncHandler(LensActionOptions(LensActionPolicy.QUEUE)) {
            started++
            result
        }
        val jobs = ActionJobs(mapOf("buy" to handler), { it.run() }, status, {}) { _, _ ->
            fail("Closed overlay received a result")
        }
        val viewer = java.util.UUID.randomUUID()
        val intent = LensIntent(viewer,viewer,"main","buy","g2",emptyMap(),emptyMap(),"yes",9)
        assertTrue(jobs.submit(intent))
        assertTrue(jobs.submit(intent))
        jobs.forgetLayer(9)
        assertFalse(result.isCancelled)
        result.completeExceptionally(IllegalStateException("late"))
        jobs.tick()
        assertEquals(1, started)
        assertEquals("false", status["action.buy.busy"])
        assertNotEquals("true", status["action.buy.failed"])
    }

    @Test fun nestedPopoverRestoresDraftAndRespectsLimit() {
        val modal = open()
        present(modal)
        assertNotNull(modal.tree.focusField("amount"))
        modal.tree.change("12")
        val pop = stack.push(POPOVER,"order-help",LensOverlayOptions(),empty,"info")
        present(pop)
        assertTrue(pop.spec.dismissOnOutside)
        assertTrue(pop.depthOffset > modal.depthOffset + modal.spec.plan.span)
        assertNull(stack.invalid())
        assertNull(pop.tree.field)
        point(12,12)
        assertTrue(stack.outside())
        stack.pop()
        assertEquals("amount",stack.current.field)
        assertEquals("12",stack.current.values["amount"])
        stack.current.finish(false)
        assertEquals("1",stack.current.values["amount"])
        val limited = OverlayStack(TreeState(screen.copy(overlayLimit=1)),true)
        limited.push(MODAL,"confirm-purchase",LensOverlayOptions(),empty)
        assertFails { limited.push(POPOVER,"order-help",LensOverlayOptions(),empty) }
        assertEquals(1,limited.layers.size)
    }

    @Test fun popoverFlipsClampsAndDetachesWhenAnchorDisappears() {
        val spec = screen.overlays.getValue("order-help")
        val target = Box(452,242,24,20)
        for (placement in LensPlacement.values()) {
            val b = overlayBox(spec,target,placement,4,4)
            assertTrue(b.x >= 0 && b.y >= 0 && b.x+b.w <= 480 && b.y+b.h <= 270)
            assertFalse(b.overlaps(target))
        }
        val pop = stack.push(POPOVER,"order-help",LensOverlayOptions().anchor("list/g0/list-buy"),empty)
        present(pop)
        assertNull(stack.invalid())
        base.applyUpdates(null,emptySet(),listOf(RowEdit("auction",RowOp.REMOVE,listOf(mapOf("id" to "g0")))))
        assertEquals(pop to ANCHOR_LOST,stack.invalid())
    }

    @Test fun openingAndClosingDoesNotResetListOrAcceptStalePrice() {
        assertTrue(base.scrollTo("list",20))
        val position = base.offset("list")
        val modal = open()
        present(modal)
        assertTrue(modal.validSource())
        val prior = modal.tree.layout.node("quote")!!.text
        base.applyUpdates(null,emptySet(),listOf(RowEdit("auction",RowOp.PATCH,
            listOf(mapOf("id" to "g2","stock" to "0")))))
        assertFalse(modal.validSource())
        assertEquals(prior,modal.tree.layout.node("quote")!!.text)
        modal.tree.refresh(Dataset.read(mapOf("row.stock" to 0)))
        assertNotEquals(prior,modal.tree.layout.node("quote")!!.text)
        stack.pop()
        assertEquals(position,base.offset("list"))
    }

    @Test fun parsesOverlayReferencesAndRejectsInvalidDefinitions() {
        val raw = AuctionFixture.fixture
        fun reject(from: String, to: String) {
            assertContains(raw,from)
            assertFails { AuctionFixture.screen(raw.replace(from,to)) }
        }
        reject("modal:confirm-purchase","modal:missing")
        reject("modal:confirm-purchase","resolve:confirm")
        reject("#88090a12","#123")
        reject("bottom-end","nowhere")
        reject("\"w\": 216","\"w\": 481")
        reject("\"modals\":", "\"overlayLimit\": 4, \"modals\":")
        reject("emit:buy","kether:buy")
    }

    @Test fun stableBudgetRejectsOvercommittedLayersWithoutDisturbingParent() {
        val page = screen.pages.getValue("main")
        val expanded = page.children.map { if (it.id == "list") it.copy(h = 1060) else it }
        val wide = screen.copy(pages = mapOf("main" to page.copy(children = expanded)))
        val root = TreeState(wide)
        val scenes = OverlayStack(root,true)
        val old = root.layout
        assertFails { scenes.push(MODAL,"confirm-purchase",LensOverlayOptions(), empty) }
        assertSame(old,root.layout)
        assertSame(root,scenes.current)
    }

    // Compiles the public receiver API; deliberately does not construct Bukkit types.
    private fun consumer(session: LensSession) {
        session.showModal("confirm-purchase") { data("price", 100) }
            .onResult { result -> if (result.confirmed) session.update("amount",result.int("amount") ?: 1) }
        session.showPopover("order-help") { anchor("info"); placement(LensPlacement.BOTTOM_END); offset(0,4) }
    }
}
