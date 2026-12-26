package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import kotlin.test.*

class ScrollStateTest {
    private fun parse(text: String) = TreeParser.parse(TreeParser.load(text))

    private fun aim(state: TreeState, id: String) {
        val box = state.layout.layers.first { it.node.id == id }.box
        state.pointer.absolute(((box.cx - 240) / 10).toFloat(), ((box.cy - 135) / 10).toFloat())
    }

    @Test fun fittedSectionsUseOneViewportAndJumpToTheirCurrentPosition() {
        val tree = parse("""
            {
              "format":"lensui/v1", "initial":"a", "data":{"key":"first","show":true,"reward":true},
              "pages":{"a":{"id":"root","type":"stack","children":[
                {"id":"page-scroll","type":"scroll","w":120,"h":70,"gap":6,"visible":"${"$"}{show}","resetOn":"${"$"}{key}","children":[
                  {"id":"paper","type":"stack","fitContent":true,"children":[
                    {"id":"paper-bg","type":"panel"},
                    {"id":"paper-flow","type":"flex","direction":"column","fitContent":true,"children":[
                      {"id":"subject","type":"text","h":14,"text":"Subject"},
                      {"id":"body","type":"scroll","fitContent":true,"rowHeight":10,"items":"lines",
                       "template":{"id":"line","type":"text","text":"${"$"}{item.id}"}}
                    ]}
                  ]},
                  {"id":"attachments","type":"panel","h":42,"visible":"${"$"}{reward}"}
                ]},
                {"id":"jump","type":"button","x":0,"y":76,"w":120,"h":18,"text":"Rewards","action":"scroll-to:page-scroll/attachments"}
              ]}}
            }
        """.trimIndent())
        val state = TreeState(tree)
        val lines = List(10_000) { mapOf("id" to "line-$it") }
        state.refresh(Dataset.read(mapOf("lines" to lines)))
        assertEquals(setOf("page-scroll"),state.layout.limits.keys)
        assertTrue(state.layout.layers.count { it.node.id.startsWith("body/") } <= 9)
        assertEquals(100_020,state.layout.childStart("page-scroll","attachments"))

        aim(state,"jump")
        assertNull(state.click())
        assertEquals(99_992,state.offset("page-scroll"))
        assertTrue(state.layout.layers.single { it.node.id == "attachments" }.whole)

        state.refresh(Dataset.read(mapOf("show" to false)))
        state.refresh(Dataset.read(mapOf("key" to "next", "show" to true, "lines" to lines.take(2))))
        assertEquals(0,state.offset("page-scroll"))
        assertEquals(40,state.layout.childStart("page-scroll","attachments"))
        assertEquals(12,state.layout.limits.getValue("page-scroll"))
        state.refresh(Dataset.read(mapOf("lines" to emptyList<Any>(),"reward" to false)))
        assertNull(state.layout.childStart("page-scroll","attachments"))
        assertEquals(0,state.layout.limits.getValue("page-scroll"))
    }

    @Test fun verticalWheelKeepsTwentyAndBubblesAtStaticEnd() {
        val tree = parse("""
            {
              "format":"lensui/v1", "initial":"a",
              "pages":{"a":{"id":"outer","type":"scroll","h":60,"children":[
                {"id":"inner","type":"scroll","h":60,"children":[
                  {"id":"one","type":"panel","h":40}, {"id":"two","type":"panel","h":40}
                ]},
                {"id":"foot","type":"panel","h":60}
              ]}}
            }
        """.trimIndent())
        val state = TreeState(tree)
        aim(state,"inner")
        state.scroll(1)
        assertEquals(20,state.offset("inner"))
        state.scroll(1)
        assertEquals(20,state.offset("inner"))
        assertEquals(20,state.offset("outer"))
    }

    @Test fun nextRelayoutsImmediatelyEvenWhenSmoothScrollIsConfigured() {
        val tree = parse("""
            {
              "format":"lensui/v1", "initial":"a", "data":{"rows":[
                {"id":"one"},{"id":"two"},{"id":"three"},{"id":"four"}
              ]},
              "pages":{"a":{"id":"root","type":"stack","children":[
                {"id":"rows","type":"scroll","items":"rows","h":40,"rowHeight":20,"smoothTicks":12,
                  "template":{"id":"row","type":"panel","h":20}},
                {"id":"next","type":"button","text":"next","action":"next:rows"}
              ]}}
            }
        """.trimIndent())
        val state = TreeState(tree)
        aim(state,"next")
        assertNull(state.click())
        assertEquals(20,state.offset("rows"))
    }

    @Test fun smoothScrollFinishesOnTheThirdTickAndEmitsEndOnce() {
        val tree = parse("""
            {
              "format":"lensui/v1", "initial":"a", "data":{"rows":[
                {"id":"one"},{"id":"two"},{"id":"three"}
              ]},
              "pages":{"a":{"id":"root","type":"stack","children":[
                {"id":"rows","type":"scroll","items":"rows","h":40,"rowHeight":20,
                  "smoothTicks":3,"onEnd":"emit:bottom","template":{"id":"row","type":"panel","h":20}}
              ]}}
            }
        """.trimIndent())
        val state = TreeState(tree)
        aim(state,"rows")
        state.scroll(1)
        assertEquals(0,state.offset("rows"))
        repeat(2) {
            state.advance()
            assertTrue(state.offset("rows") < 20)
        }
        state.advance()
        assertEquals(20,state.offset("rows"))
        assertEquals("bottom",assertIs<Effect.Emit>(state.takePendingEffect()).name)
        repeat(3) { state.advance() }
        assertNull(state.takePendingEffect())
        state.scroll(1)
        assertNull(state.takePendingEffect())
    }

    @Test fun draggingConsumesReleaseClickAndAutoHidesAfterIdle() {
        val tree = parse("""
            {
              "format":"lensui/v1", "initial":"a", "data":{"rows":[
                {"id":"one"},{"id":"two"},{"id":"three"},{"id":"four"},
                {"id":"five"},{"id":"six"},{"id":"seven"},{"id":"eight"}
              ]},
              "pages":{"a":{"id":"root","type":"stack","children":[
                {"id":"rows","type":"scroll","items":"rows","w":120,"h":60,
                  "rowHeight":20,"scrollbar":{"autoHideTicks":2},
                  "template":{"id":"row","type":"panel","h":20}},
                {"id":"button","type":"button","x":0,"y":100,"w":80,"h":20,
                  "text":"button","action":"emit:clicked"}
              ]}}
            }
        """.trimIndent())
        val state = TreeState(tree)
        val bar = state.layout.scrollbars.getValue("rows")
        state.pointer.absolute(((bar.box.cx-240)/10).toFloat(),((bar.box.cy-135)/10).toFloat())
        assertNull(state.click())
        assertTrue(state.draggingScrollbar)
        state.pointer.absolute(((bar.track.cx-240)/10).toFloat(),((bar.track.y+bar.track.h-1-135)/10).toFloat())
        state.advance()
        assertTrue(state.draggingScrollbar)
        aim(state,"button")
        assertNull(state.click())
        assertFalse(state.draggingScrollbar)
        repeat(2) { state.advance() }
        val scrollNode = state.layout.layers.first { it.node.id == "rows" }.node
        assertFalse(state.scrollbarVisible(scrollNode))
    }

    @Test fun dynamicAnchorFollowsIdAndACompletelyNewListResets() {
        val tree = parse("""
            {
              "format":"lensui/v1", "initial":"a", "data":{"rows":[
                {"id":"one"},{"id":"two"},{"id":"three"},{"id":"four"}
              ]},
              "pages":{"a":{"id":"root","type":"stack","children":[
                {"id":"rows","type":"scroll","items":"rows","h":40,"rowHeight":20,
                  "template":{"id":"row","type":"panel","h":20}}
              ]}}
            }
        """.trimIndent())
        val state = TreeState(tree)
        aim(state,"rows"); state.scroll(1)
        assertEquals(20,state.offset("rows"))
        state.refresh(Dataset.read(mapOf("rows" to listOf(
            mapOf("id" to "one"), mapOf("id" to "two"), mapOf("id" to "three"),
            mapOf("id" to "four"), mapOf("id" to "five")
        ))))
        assertEquals(20,state.offset("rows"))
        state.refresh(Dataset.read(mapOf("rows" to listOf(
            mapOf("id" to "new-one"), mapOf("id" to "new-two"), mapOf("id" to "new-three")
        ))))
        assertEquals(0,state.offset("rows"))
    }

    @Test fun endEventsAreDeduplicatedAndQueuedPerRegion() {
        val tree = parse("""
            {
              "format":"lensui/v1", "initial":"a", "data":{"rows":[{"id":"one"}]},
              "pages":{"a":{"id":"root","type":"stack","children":[
                {"id":"left","type":"scroll","h":40,"items":"rows","onEnd":"emit:left",
                  "template":{"id":"left-row","type":"panel","h":20}},
                {"id":"right","type":"scroll","y":50,"h":40,"items":"rows","onEnd":"emit:right",
                  "template":{"id":"right-row","type":"panel","h":20}}
              ]}}
            }
        """.trimIndent())
        val state = TreeState(tree)
        aim(state,"left"); state.scroll(1)
        aim(state,"right"); state.scroll(1)
        assertEquals("left",assertIs<Effect.Emit>(state.takePendingEffect()).name)
        assertEquals("right",assertIs<Effect.Emit>(state.takePendingEffect()).name)
        assertNull(state.takePendingEffect())
        state.scroll(1)
        assertNull(state.takePendingEffect())
    }

    @Test fun replaceDoesNotCreateAHistoryEntry() {
        val tree = parse("""
            {"format":"lensui/v1","initial":"a",
             "pages":{"a":{"id":"a","type":"stack"},"b":{"id":"b","type":"stack"},"c":{"id":"c","type":"stack"}}}
        """.trimIndent())
        val state = TreeState(tree)
        assertTrue(state.navigate("page","b"))
        assertTrue(state.navigate("replace","c"))
        assertEquals(listOf("a"),state.history)
        assertTrue(state.navigate("back"))
        assertEquals("a",state.page)
    }
}
