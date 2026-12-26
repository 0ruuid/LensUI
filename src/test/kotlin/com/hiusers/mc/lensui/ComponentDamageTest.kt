package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.AuctionFixture.screen
import kotlin.test.*

class ComponentDamageTest {
    @Test fun contentChangeLeavesGeometryAloneButRejectsStaleClicks() {
        val state=TreeState(screen())
        val target=state.layout.node("list/g2/list-buy")!!
        val box=state.layout.placed(target.id)!!.box
        state.pointer.absolute(((box.cx-240)/10).toFloat(),((box.cy-135)/10).toFloat())
        state.markPresented()
        assertNotNull(state.presentedControl())
        val before=state.layoutCount
        state.applyUpdates(null,emptySet(),listOf(RowEdit("auction",RowOp.PATCH,
            listOf(mapOf("id" to "g2","stock" to "19")))))
        assertEquals(before,state.layoutCount)
        assertEquals(1,state.contentPasses)
        assertEquals("19",state.layout.node("list/g2/list-stock")?.text)
        assertNull(state.presentedControl())
        state.markPresented()
        assertEquals("g2",state.presentedControl()?.itemId)
    }

    @Test fun sparseDamageUpdatesOnlyVisibleStockAndItsClickSnapshot() {
        val state = TreeState(screen())
        val layout = state.layout
        assertTrue(layout.damage.full)
        state.markPresented()
        fun patch(id: String, stock: String) {
            state.applyUpdates(null, emptySet(), listOf(RowEdit("auction", RowOp.PATCH,
                listOf(mapOf("id" to id, "stock" to stock)))))
        }
        patch("g5", "62")
        assertFalse(layout.damage.pending)
        patch("g2", "29")
        patch("g2", "28")
        assertSame(layout, state.layout)
        assertFalse(layout.damage.full)
        fun dirty(flag: DirtyFlag) = layout.damage.indices.filter { layout.damage.has(it, flag) }
            .map { layout.layers[it].node.id }
        assertEquals(listOf("list/g2/list-stock"), dirty(DirtyFlag.CONTENT))
        assertContains(dirty(DirtyFlag.INTERACTION), "list/g2/list-buy")
        assertEquals("28", layout.node("list/g2/list-stock")!!.text)
        state.markPresented()
        assertFalse(layout.damage.pending)
        layout.mark("list/g1/list-buy", DirtyFlag.STYLE)
        assertEquals(listOf("list/g1/list-buy"), dirty(DirtyFlag.STYLE))
        state.refresh()
        assertTrue(state.layout.damage.full)
    }
}
