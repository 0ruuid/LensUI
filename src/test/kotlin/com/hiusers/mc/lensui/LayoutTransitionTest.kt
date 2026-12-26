package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import kotlin.test.*

class LayoutTransitionTest {
    private fun model(column: Boolean = true, ticks: Int = 4): TreeScreen {
        val axis = if (column) "column" else "row"
        val size = if (column) "h" else "w"
        val layout = if (ticks == 0) "" else """"layoutTransition":{"ticks":$ticks,"easing":"in-out"},"""
        val enter = if (column) "slide-up" else "slide-left"
        val leave = if (column) "slide-down" else "slide-right"
        val motion = if (ticks == 0) "" else """
                "enter":{"preset":"$enter","distance":48,"ticks":$ticks,"easing":"in-out"},
                "leave":{"preset":"$leave","distance":48,"ticks":$ticks,"easing":"in-out"},"""
        return TreeParser.parse(TreeParser.load("""
            {"format":"lensui/v1","initial":"home","data":{"open":false,"key":"original"},
             "pages":{"home":{"id":"window","type":"flex","w":150,"h":150,"gap":8,
              "direction":"$axis","clip":true,$layout"children":[
               {"id":"main","type":"stack","grow":1,"children":[
                {"id":"read","type":"button","w":30,"h":20,"text":"row","action":"emit:open"},
                {"id":"delete","type":"button","actionContext":"${'$'}{key}","x":40,"h":20,"w":50,"text":"del","action":"emit:delete"}
               ]},
               {"id":"tray","type":"stack","$size":40,$motion "visible":"${'$'}{open}","children":[
                {"id":"claim","type":"button","text":"${'$'}{key}","action":"emit:claim","actionContext":"${'$'}{key}"}
               ]}
             ]}}}
        """))
    }
    private fun TreeState.show(open: Boolean, key: String) =
        refresh(Dataset.read(mapOf("open" to open, "key" to key)))
    private fun TreeState.placed(id: String) = layout.layers.single { it.node.id == id }

    @Test fun bothAxesClipInsteadOfStretchAndPreserveOutgoingContents() {
        for (vertical in listOf(true, false)) {
            val state = TreeState(model(vertical))
            fun size(id: String) = state.placed(id).box.let { if (vertical) it.h else it.w }
            fun endHit() = if (vertical) state.layout.hit(4.0,148.0) else state.layout.hit(148.0,4.0)
            assertEquals(150, size("main"))
            state.show(true, "first")
            assertEquals(150, size("main"))
            repeat(2) { assertTrue(state.advance()) }
            assertEquals(126, size("main"))
            assertEquals(16, size("claim"))
            assertEquals(40.0, state.placed("claim").bounds.let { if (vertical) it.h else it.w })
            assertNull(endHit())
            assertEquals("read",state.layout.hit(10.0,10.0)?.node?.id)
            assertNull(state.layout.hit(55.0,10.0))
            repeat(2) { state.advance() }
            assertEquals(102, size("main"))
            assertEquals("claim",endHit()?.node?.id)
            state.show(false,"second")
            repeat(2) { state.advance() }
            assertEquals("first",state.placed("claim").node.text)
            assertEquals(16, size("claim"))
            assertNull(endHit())
            repeat(2) { state.advance() }
            assertNull(state.layout.node("claim"))
            assertEquals(150, size("main"))
            val settled = state.layoutCount
            repeat(10) { assertFalse(state.advance()) }
            assertEquals(settled, state.layoutCount)
        }
    }

    @Test fun rapidReversalDoesNotJumpOrReuseOldActions() {
        val s = TreeState(model())
        s.show(true,"a")
        repeat(3) { s.advance() }
        val edge = s.placed("main").box
        s.show(false,"b")
        assertEquals(edge, s.placed("main").box)
        s.advance()
        val halfway = s.placed("main").box
        s.show(true,"c")
        assertEquals(halfway,s.placed("main").box)
        s.refresh(Dataset.read(mapOf("count" to 12)))
        assertEquals(halfway,s.placed("main").box)
        repeat(2) { s.advance() }
        assertEquals("c", s.layout.hit(20.0,140.0)?.node?.actionContext)
        assertFalse(s.advance())
    }

    @Test fun instantByDefaultAndRejectInvalidDurations() {
        val s = TreeState(model(ticks=0))
        s.show(true,"instant")
        assertEquals(102,s.placed("main").box.h)
        assertFalse(s.advance())
        assertFails { model(ticks=41) }
    }
}
