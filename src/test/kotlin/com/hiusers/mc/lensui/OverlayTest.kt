package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import java.io.File
import kotlin.test.*

class OverlayTest {
    @Test fun playerStandsDirectlyOnTheColumnWithoutDecorativeLayers() {
        for (file in listOf("screens/catalog.json", "screens/studio.json")) {
            val screen = TreeParser.parse(TreeParser.load(File("src/test/fixtures/$file")))
            for (page in screen.pages.keys) {
                val layers = Layout(screen, page, 20, emptyMap()).layers
                val actor = layers.single { it.node.type == Kind.PLAYER }
                val behind = layers.takeWhile { it !== actor }.filter { it.box.overlaps(actor.box) }
                assertEquals(listOf(Kind.PANEL), behind.filter { it.node.type != Kind.STACK }.map { it.node.type })
            }
        }
    }

    @Test fun briefHoverDoesNotDisplayOrRestartDelay() {
        val tip = TooltipState()
        assertTrue(tip.focus("foo", true))
        repeat(4) {
            assertFalse(tip.due())
            assertFalse(tip.focus("foo", true))
        }
        assertTrue(tip.due())
        assertTrue(tip.visible)
        assertFalse(tip.due())
        assertTrue(tip.focus("bar", true))
        assertFalse(tip.visible)
        assertTrue(tip.focus(null, false))
        repeat(6) { assertFalse(tip.due()) }
    }

    @Test fun tooltipAvoidsControlsAtEdges() {
        for (x in listOf(0,440)) for (y in listOf(0,240)) {
            val button = Box(x,y,40,30)
            val tooltip = tooltipBox(button,"很长的提示文字".repeat(12),1.5)
            assertFalse(tooltip.overlaps(button))
            assertTrue(tooltip.x >= 2 && tooltip.y >= 2 && tooltip.x+tooltip.w <= 478 && tooltip.y+tooltip.h <= 268)
        }
    }

    @Test fun tooltipAppearsWhenHoveredRowReceivesItsPreview() {
        val tooltip = TooltipState()
        assertFalse(tooltip.focus("reward", false))
        assertTrue(tooltip.focus("reward", true))
        repeat(4) { assertFalse(tooltip.due()) }
        assertTrue(tooltip.due())
        assertTrue(tooltip.focus("reward", false))
        assertFalse(tooltip.visible)
    }

    @Test fun richTooltipStaysNearThePointerAndFlipsAtTheBottom() {
        val pointer = Pointer(5.0, 8)
        pointer.absolute(5f, 0f)
        val below = pointerTooltipBox(pointer, 100, 46)
        assertEquals(Box(235, 148, 100, 46), below)
        pointer.absolute(8f, 0f)
        assertEquals(24, pointerTooltipBox(pointer, 100, 46).x - below.x)
        pointer.absolute(29f, 15f)
        val above = pointerTooltipBox(pointer, 100, 46)
        assertEquals(478, above.x + above.w)
        assertEquals(249, above.y + above.h)
    }

    @Test fun tallTooltipStaysOnCanvas() {
        val height = 251
        val top = tooltipBox(Box(8, 10, 30, 16), 320, height)
        val bottom = tooltipBox(Box(440, 220, 32, 16), 320, height)
        assertEquals(268 - height, top.y)
        assertEquals(2, bottom.y)
        assertEquals(2, top.x)
        assertEquals(478, bottom.x + bottom.w)
    }

    @Test fun scrollbarInFrontOfRowsButBehindNextSibling() {
        val tree = TreeParser.parse(TreeParser.load(File("src/test/fixtures/screens/studio.json")))
        for (offset in listOf(0,20,51)) {
            val layout = Layout(tree,"camp",20,mapOf("routes" to offset))
            val bar = layout.scrollbars.getValue("routes")
            val rows = layout.layers.indices.filter { "routes" in layout.layers[it].parents }
            assertTrue(rows.isNotEmpty() && rows.all { bar.depth < layout.depths[it] })
            assertTrue(bar.depth > layout.depths[layout.layers.indexOfFirst { it.node.id == "next" }])
            if (offset == 0) assertEquals(82, bar.box.y)
            if (offset == 51) assertEquals(210, bar.box.y+bar.box.h)
        }
    }

    @Test fun shortPageAndEmptySearchDoNotMoveUnrelatedLayers() {
        val tree = TreeParser.parse(TreeParser.load(File("src/test/fixtures/screens/catalog.json")))
        val binding = Bindings(tree)
        fun snapshot(): Map<String,Pair<Box,Double>> {
            val layout = Layout(tree,"gallery",20,emptyMap(),bindings=binding)
            assertTrue(layout.depths.toList().zipWithNext().all { (a,b) -> a>b })
            return layout.layers.mapIndexedNotNull { i,p ->
                if (p.node.id in setOf("portrait", "actor", "catalog", "info", "prev", "next", "confirm", "search"))
                    p.node.id to (p.box to layout.depths[i]) else null
            }.toMap()
        }
        val first = snapshot()
        assertEquals(8,first.size)
        binding.pages["products"]=3
        assertEquals(first,snapshot())
        binding.values["search"]="no match"
        assertEquals(first,snapshot())
        binding.values["search"]=""
        assertEquals(first,snapshot())
    }
}
