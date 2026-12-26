package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import kotlin.test.*

class CanvasTest {
    private fun parse(row: String, extra: String = "") = TreeParser.parse(TreeParser.load("""
        {"format":"lensui/v1","initial":"home","data":{"cells":[$row]},
         "pages":{"home":{"type":"stack","id":"root","children":[
          {"id":"a","type":"canvas","w":200,"h":200,"items":"cells",$extra
           "template":{"id":"tile","type":"panel","action":"select"}},
          {"id":"b","type":"canvas","x":240,"w":200,"h":200,"items":"cells",
           "template":{"id":"tile","type":"panel","action":"select"}}
         ]}}}
    """))
    private val row = """{"id":"center","x":0,"y":0,"w":32,"h":32}"""

    @Test fun camerasAndSelectionAreLocal() {
        val screen = parse(row)
        val first = TreeState(screen)
        val second = TreeState(screen)
        first.pointer.absolute(-14f,-3.5f)
        first.scroll(-1)
        first.click()
        assertEquals("center",first.bindings.selectedId)
        assertNull(second.bindings.selectedId)
        assertEquals(1.25,first.canvases.view("a")!!.camera.zoom)
        assertEquals(Camera(),first.canvases.view("b")!!.camera)
        assertEquals(Camera(),second.canvases.view("a")!!.camera)
        repeat(30) { first.scroll(1) }
        assertEquals(.28,first.canvases.view("a")!!.camera.zoom)
        repeat(40) { first.scroll(-1) }
        assertEquals(2.4,first.canvases.view("a")!!.camera.zoom)
    }

    @Test fun rejectsBrokenCoordinatesAndUnsafeTemplateBudgets() {
        for (value in listOf("NaN","1e900","10000001","oops")) {
            assertFails { parse(row.replace("\"x\":0","\"x\":\"$value\"")) }
        }
        assertFails { parse(row,"\"capacity\":161,") }
        assertFails { parse(row,"\"maxZoom\":5,") }
        assertFails { parse(row,"\"focusOn\":\"literal\",") }
        assertFails { parse(row,"\"onReset\":\"close\",") }
    }

    @Test fun emptyAndOffscreenRowsDoNotCreateActors() {
        val state = TreeState(parse(""))
        assertEquals(3,state.layout.layers.size)
        val data = List(10_000) { mapOf("id" to "item$it","x" to it*100,"y" to 0,"w" to 12,"h" to 12) }
        state.refresh(Dataset.read(mapOf("cells" to data)))
        assertEquals(4,state.layout.layers.count { it.node.itemId != null })
        assertEquals(6,state.layout.layers.first { it.node.itemId == "item1" }.box.w)
        state.refresh(Dataset.read(mapOf("cells" to emptyList<Row>())))
        assertEquals(3,state.layout.layers.size)
    }
}
