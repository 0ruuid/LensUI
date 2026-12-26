package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import kotlin.test.*

class ReplayMotionTest {
    private fun screen(config: String) = TreeParser.parse(TreeParser.load("""
        {"format":"lensui/v1","initial":"a","data":{"key":"a","rows":[{"id":"a"},{"id":"b"}]},
         "pages":{"a":{"id":"root","type":"stack","children":[
           {"id":"search","type":"input","w":90,"h":18},
           {"id":"items","type":"scroll","items":"rows","rowHeight":20,"y":24,"w":90,"h":40,
            "template":{"id":"line","type":"text","text":"row","replayOn":"${'$'}{key}",$config}}
         ]}}}
    """))
    private val frames = """"keyframes":[{"tick":0,"alpha":0.6},{"tick":4,"alpha":1}]"""

    @Test fun replayOnlyOnNewKeysAndSettleAtRest() {
        val state = TreeState(screen(frames))
        fun opacity() = state.layout.layers.filter { it.node.itemId != null }.map { it.alpha }.distinct().single()
        fun update(key: String) = state.refresh(Dataset.read(mapOf("key" to key)))
        assertEquals(1.0, opacity())
        update("b")
        assertEquals(0.6, opacity())
        state.advance()
        assertEquals(0.7, opacity(), 0.001)
        update("b")
        state.refresh(Dataset.read(mapOf("count" to 12)))
        assertEquals(0.7, opacity(), 0.001)
        update("c")
        assertEquals(0.6, opacity())
        repeat(4) { assertTrue(state.advance()) }
        assertEquals(1.0, opacity())
        val idle = state.layoutCount
        repeat(8) { assertFalse(state.advance()) }
        assertEquals(idle, state.layoutCount)
        update("d")
        state.pointer.absolute(-22f,-12.5f)
        assertIs<Effect.Edit>(state.click())
        update("e")
        assertEquals(1.0, opacity())
        state.finish(true)
        assertEquals(1.0, opacity())
        update("")
        assertEquals(1.0, opacity())
    }

    @Test fun rejectUnboundedOrMissingTrack() {
        assertFails { screen(""" "loop":true,$frames """) }
        assertFails { screen(""" "size":1 """) }
    }
}
