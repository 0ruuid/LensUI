package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import java.io.File
import kotlin.test.*

class BusinessTest {
    private fun both(test: TreeState.() -> Unit) {
        for (id in listOf("hub", "folio")) {
            val model = TreeParser.parse(TreeParser.load(File("src/test/fixtures/screens/$id.json")))
            assertEquals(if (id == "hub") 0xffca61 else 0x7946bb, model.accent)
            TreeState(model).apply {
                assertEquals("home", page)
                hit("store")
                assertEquals("shop", page)
                test()
            }
        }
    }
    private fun TreeState.node(id: String) = layout.layers.single { it.node.id == id }
    private fun TreeState.hit(id: String): Effect? {
        val box = node(id).box
        pointer.absolute(((box.cx-240)/10).toFloat(), ((box.cy-135)/10).toFloat())
        assertEquals(id, focus()?.node?.id)
        return click()
    }
    private fun TreeState.cards() = layout.layers.map { it.node }.filter { it.action == "select" }
    private fun TreeState.patch(vararg pairs: Pair<String,Any>) = refresh(Dataset.read(mapOf(*pairs)))

    @Test fun categoryAndSearchCompose() = both {
        hit("next")
        hit(cards().first().id)
        assertNotNull(bindings.selectedId)
        assertEquals(Effect.Script("tools"), hit("cat-tools"))
        patch("category" to "工具") // Simulate the data patch only; Kether itself runs on Paper.
        assertNull(bindings.selectedId)
        assertEquals(5, cards().size)
        assertEquals("axe", cards().first().itemId)
        hit("search"); change("面包"); finish(true)
        assertTrue(cards().isEmpty()); assertNotNull(node("nothing"))
        hit("clear"); hit("search"); change("铁"); finish(true)
        assertEquals(listOf("axe", "pick"), cards().map { it.itemId })
        patch("category" to "")
        hit("clear"); assertEquals(6, cards().size)
        hit("shop-home"); hit("mailbox"); assertEquals("news", page)
        hit("return-news"); hit("manual"); assertEquals("guide", page)
        hit("guide-market"); assertEquals("shop", page)
    }

    @Test fun cancellingSearchCannotRestoreOldQuote() = both {
        hit(cards().first().id)
        hit("search"); change("apple")
        val old = bindings.dataset.lists.getValue("products").first()
        patch("products" to listOf(old + ("price" to "99")))
        finish(false)
        assertNull(bindings.selectedId)
        assertNull(hit("review"))
    }

    @Test fun completedWithoutStockPatchStillCannotResubmit() = both {
        hit(cards().first().id)
        patch("checkout" to true, "connected" to true, "completed" to true)
        assertNull(hit("purchase"))
    }

    @Test fun reviewAndStaleQuote() = both {
        assertNull(hit("review"))
        val first = cards().first()
        assertEquals("reset", first.behavior.hooks["select"])
        hit(first.id)
        assertEquals(Effect.Script("quote"), hit("review"))
        patch("checkout" to true)
        assertNull(hit("purchase"))
        patch("connected" to true, "balance" to 120)
        assertEquals("bread", bindings.variables(node("purchase").node, "click")["itemId"])
        assertEquals(Effect.Script("order"), hit("purchase"))
        patch("awaiting" to true)
        assertNull(hit("revise")); assertNull(hit("purchase"))
        val updated = bindings.dataset.lists.getValue("products").map {
            if (it["id"] == "bread") it + ("price" to "17") else it
        }
        patch("products" to updated, "awaiting" to false)
        assertNull(bindings.selectedId); assertNull(hit("purchase")); assertNotNull(node("stale"))
        assertEquals(Effect.Script("edit"), hit("revise"))
    }
}
