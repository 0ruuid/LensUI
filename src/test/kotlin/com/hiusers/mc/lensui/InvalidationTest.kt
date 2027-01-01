package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import kotlin.test.*

class InvalidationTest {
    private fun tree(body: String) = TreeParser.parse(TreeParser.load("""
        {"format":"lensui/v1","initial":"a","pages":{"a":{"id":"root","type":"stack","children":[$body]}}}
    """.replace('@','$')))

    private fun assertReference(def: TreeScreen, state: TreeState) {
        val fresh = Layout(def,"a", state.frame, emptyMap(), bindings=Bindings(def,data=state.bindings.dataset))
        assertEquals(fresh.layers,state.layout.layers)
        assertContentEquals(fresh.depths,state.layout.depths)
        for (x in 0..300 step 13) {
            assertEquals(fresh.hit(x.toDouble(),22.0)?.node?.id, state.layout.hit(x.toDouble(),22.0)?.node?.id)
        }
    }

    @Test fun nestedTransformFramesMatchLayoutWithoutResolvingFlexOrGrid() {
        val def = tree("""
            {"id":"panel","type":"flex","x":5,"w":210,"h":60,"clip":true,"pivot":[0.5,0.5],
             "keyframes":[{"tick":0,"x":105,"y":30},{"tick":20,"scale":1.3,"x":180,"alpha":0.42}],
             "children":[{"id":"left","type":"grid","grow":1,"columns":2,"children":[
                 {"id":"caption","type":"text","text":"@{label}"},
                 {"id":"icon","type":"button","action":"close","text":"OK"}]},
                 {"id":"last","w":52,"type":"panel"}]}
        """)
        val state = TreeState(def)
        val initialSolves = state.flowSolves
        repeat(20) { tick ->
            if (tick == 6) state.refresh(Dataset.read(mapOf("label" to "change")))
            assertTrue(state.advance())
            assertReference(def,state)
        }
        assertEquals(1L,state.layoutCount)
        assertEquals(initialSolves,state.flowSolves)
        assertEquals(20L,state.transformPasses)
        assertFalse(state.advance())
    }

    @Test fun localVisibilityReflowsOnlyItsParentAndKeepsOldClickFrame() {
        val def = tree("""
            {"id":"panel","type":"flex","x":12,"w":190,"h":60,"gap":2,"children":[
              {"id":"first","type":"button","w":70,"visible":"@{extra}","text":"A","action":"emit:a"},
              {"id":"other","type":"button","grow":1,"text":"B","action":"emit:b"}]},
            {"id":"fixed","type":"text","text":"constant","x":300,"w":120}
        """)
        val state = TreeState(def)
        val unrelated = state.layout.placed("fixed")
        state.pointer.absolute(-20f,-11f)
        repeat(12) { i ->
            state.markPresented()
            assertNotNull(state.presentedControl())
            state.refresh(Dataset.read(mapOf("extra" to (i%2 == 0))))
            assertNull(state.presentedControl())
            assertSame(unrelated,state.layout.placed("fixed"))
            assertEquals(1,state.layout.solvedFlows)
            assertReference(def,state)
        }
        assertEquals(12L,state.localLayouts)
        assertEquals(1L,state.layoutCount)
        assertEquals(13L,state.renderRevision)
    }

    @Test fun sharedVisibilityAndExternalConsumersFallBackToOneFullLayout() {
        val def = tree("""
            {"id":"left","type":"panel","children":[{"id":"a","type":"panel","visible":"@{toggle}"}]},
            {"id":"right","type":"stack","children":[{"id":"b","type":"panel","visible":"@{toggle}"}]},
            {"id":"caption","type":"text","text":"@{toggle}"}
        """)
        val state = TreeState(def)
        state.refresh(Dataset.read(mapOf("toggle" to true)))
        assertEquals(2L,state.layoutCount)
        assertEquals(0L,state.localLayouts)
        assertReference(def,state)
    }

    @Test fun layoutTransitionUsesSolvedTargetsAndRetiresOldLayers() {
        val def = tree("""
            {"id":"pane","type":"flex","w":150,"h":50,"layoutTransition":{"ticks":5},"children":[
              {"id":"extra","type":"panel","w":70,"visible":"@{extra}","leave":{"ticks":5}},
              {"id":"rest","type":"button","text":"Go","action":"close","grow":1}]}
        """)
        val state = TreeState(def)
        for (show in listOf(true,false)) {
            state.refresh(Dataset.read(mapOf("extra" to show)))
            val count = state.layoutCount
            repeat(5) {
                assertTrue(state.advance())
                assertEquals(0,state.layout.solvedFlows)
            }
            assertEquals(count,state.layoutCount)
            assertReference(def,state)
        }
        assertEquals(10L,state.transformPasses)
    }
}
