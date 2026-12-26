package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.AuctionFixture.screen
import kotlin.test.*

class IncrementalRowsTest {
    @Test fun tenThousandLocalRowsPatchOneWithoutResortingOrRelayoutOffscreen() {
        val s=TreeState(screen())
        val rows=(0 until 10000).map { mapOf("id" to "p$it","name" to "item$it","stock" to 1,"price" to it,"icon" to "PAPER","version" to 1) }
        s.refresh(Dataset.read(mapOf("auction" to rows)))
        val store=s.bindings.store("auction")
        val layouts=s.layoutCount
        fun patch(i:Int,k:String,v:String) {
            s.applyUpdates(null,emptySet(),listOf(RowEdit("auction",RowOp.PATCH,listOf(mapOf("id" to "p$i",k to v)))))
        }
        assertEquals(10000L,store.parsed)
        patch(6000,"stock","25")
        assertEquals(layouts,s.layoutCount)
        patch(2,"stock","45")
        assertEquals(layouts,s.layoutCount)
        assertEquals(1L,store.sorts)
        assertEquals("45",s.layout.node("list/p2/list-stock")?.text)
        patch(2,"price","99999")
        assertEquals(10001L,store.parsed)
        assertEquals(2L,store.sorts)
        s.values["query"]="item"
        s.refresh(key="query")
        val scans=store.scans
        patch(4,"stock","22")
        assertEquals(scans,store.scans)
        patch(4,"name","gone")
        assertEquals(scans+1,store.scans)
    }

    @Test fun batchIsAtomicAndSortKeysPreservePrecision() {
        val store=RowStore(listOf(mapOf("id" to "a","price" to "9007199254740993"),
            mapOf("id" to "b","price" to "9007199254740992")))
        val spec=screen().nodes.single { it.id=="list" }.repeat!!
        assertEquals("b",store.view(spec,RowQuery("","",false)).first()["id"])
        fun edit(op:RowOp,id:String)=RowEdit("auction",op,listOf(mapOf("id" to id)))
        assertFails { store.plan(listOf(edit(RowOp.REMOVE,"a"),edit(RowOp.APPEND,"b"))) }
        assertNotNull(store.get("a"))
        store.plan(listOf(edit(RowOp.REMOVE,"b"),edit(RowOp.PREPEND,"c"),edit(RowOp.APPEND,"d")))()
        assertEquals(listOf("c","a","d"),store.all.map { it["id"] })
    }

    @Test fun drainDoesNotReplayEditsOnBusyOrFieldUpdates() {
        val updates=SessionUpdates()
        val edit=RowEdit("auction",RowOp.APPEND,listOf(mapOf("id" to "x")))
        updates.edit(edit)
        assertEquals(listOf(edit),updates.drain()!!.edits)
        updates.add(null)
        assertTrue(updates.drain()!!.edits.isEmpty())
        updates.edit(edit)
        updates.add(Dataset.read(mapOf("auction" to emptyList<Row>())))
        assertTrue(updates.drain()!!.edits.isEmpty())
    }

    @Test fun conflictingReplacementCannotPartiallyCommit() {
        val state=TreeState(screen())
        val patch=Dataset.read(mapOf("balance" to 99,"auction" to listOf(mapOf("id" to "a"))))
        assertFails {
            state.applyUpdates(patch,emptySet(),listOf(RowEdit("auction",RowOp.APPEND,listOf(mapOf("id" to "a")))))
        }
        assertNull(state.bindings.dataset.fields["balance"])
        assertEquals(6,state.bindings.store("auction").all.size)
    }
}
