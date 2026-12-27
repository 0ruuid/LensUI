package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import kotlin.test.*

class FieldDamageTest {
    private val model = TreeParser.parse(TreeParser.load("""
        {"format":"lensui/v1","initial":"main","data":{"hp":10,"ok":false,"show":true,
        "rows":[{"id":"a"},{"id":"b"},{"id":"c"},{"id":"d"}]},
        "pages":{"main":{"id":"root","type":"stack","children":[
          {"id":"bar","type":"slider","meter":"@{hp}","h":10},
          {"id":"label","type":"text","y":10,"text":"@{hp}","color":"@{tint}","h":10},
          {"id":"item","type":"item","src":"@{stack}","y":20,"h":20,"w":20},
          {"id":"control","type":"button","y":50,"text":"OK","action":"emit:apply","enabled":"@{ok}","h":20},
          {"id":"pane","type":"panel","visible":"@{show}","y":80,"h":10},
          {"id":"list","type":"scroll","y":100,"h":40,"w":100,"items":"rows","rowHeight":20,
           "template":{"id":"line","type":"text","text":"@{unit}:@{item.id}"}}
        ]},"other":{"id":"more","type":"stack","children":[{"id":"next","type":"text","text":"@{extra}"}]}}}
    """.replace('@','$')))

    @Test fun scalarChangesReuseGeometryAndMatchFreshLayout() {
        val s = TreeState(model)
        s.markPresented()
        val layout = s.layout
        val input = Dataset.read(mapOf("hp" to 25, "tint" to "#aa1133"))
        s.refresh(input)
        assertSame(layout, s.layout)
        assertEquals(setOf("bar","label"), layout.damage.indices.map { layout.layers[it].node.id }.toSet())
        assertEquals(0xaa1133, layout.node("label")!!.color)
        assertEquals(25, layout.node("bar")!!.value)
        assertEquals(Layout(model, "main", 0, emptyMap(), bindings=Bindings(model, data=s.bindings.dataset)).layers, layout.layers)
        s.markPresented()
        s.refresh(input)
        s.refresh(Dataset.read(mapOf("extra" to "later")))
        assertFalse(layout.damage.pending)
        assertEquals(1L, s.contentPasses)
        s.switchTo("other")
        assertEquals("later", s.layout.node("next")!!.text)
    }

    @Test fun snapshotChangesWithTheSameLabelAndStructuralFallback() {
        data class Stack(val count: Int) : Visual { override val label = "STONE" }
        val s = TreeState(model)
        val layout = s.layout
        for (count in 1..2) {
            s.refresh(Dataset.read(mapOf("stack" to Stack(count))) { it as? Visual })
            assertEquals(Stack(count), layout.node("item")!!.visual)
        }
        assertSame(layout,s.layout)
        s.refresh(Dataset.read(mapOf("show" to false, "hp" to 20)))
        assertNotSame(layout,s.layout)
        assertNull(s.layout.node("pane"))
        assertEquals("20",s.layout.node("label")!!.text)
    }

    @Test fun interactionWaitsForPresentationAndVirtualRowsUseCurrentWindow() {
        val s = TreeState(model)
        s.pointer.absolute(0f,-7.5f)
        s.markPresented()
        val layout = s.layout
        s.refresh(Dataset.read(mapOf("ok" to true)))
        assertSame(layout,s.layout)
        assertNull(s.presentedControl())
        s.markPresented()
        assertEquals("control",s.presentedControl()?.id)
        s.refresh(Dataset.read(mapOf("unit" to "u")))
        assertEquals(2,layout.damage.indices.size)
        s.scrollTo("list",40)
        assertEquals("u:d",s.layout.node("list/d/list-line")?.text)
        val count = s.layoutCount
        s.refresh(Dataset.read(mapOf("unit" to "v")))
        assertEquals(count,s.layoutCount)
        assertEquals("v:d",s.layout.node("list/d/list-line")?.text)
    }

    @Test fun repeatedPatchesTouchOnlyOneOfOneHundredLabels() {
        val children = (0..99).joinToString(",") { i ->
            """{"type":"text","id":"label$i","text":"@{val$i}","x":${i%10*44},"y":${i/10*20},"w":44,"h":20}"""
        }
        val tree = TreeParser.parse(TreeParser.load("""
            {"format":"lensui/v1","initial":"main","pages":{"main":{"type":"stack","id":"root","children":[$children]}}}
        """.replace('@','$')))
        val s = TreeState(tree)
        val other = TreeState(tree)
        s.markPresented()
        val initial = s.layoutCount
        val queue = SessionUpdates()
        repeat(500) { i ->
            queue.add(Dataset.read(mapOf("val42" to "pending")))
            queue.add(Dataset.read(mapOf("val42" to i)))
            val batch = queue.drain()!!
            s.applyUpdates(batch.patch,batch.keys,batch.edits)
            val index = s.layout.damage.indices.single()
            assertEquals("label42",s.layout.layers[index].node.id)
            assertEquals(i.toString(),s.layout.layers[index].node.text)
            s.markPresented()
        }
        assertEquals(initial,s.layoutCount)
        assertEquals(500L,s.contentPasses)
        assertEquals("",other.layout.node("label42")!!.text)
        assertEquals(Layout(tree,"main",0,emptyMap(),bindings=Bindings(tree,data=s.bindings.dataset)).layers,s.layout.layers)
    }
}
