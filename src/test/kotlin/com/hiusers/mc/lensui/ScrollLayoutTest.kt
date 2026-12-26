package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import kotlin.test.*

class ScrollLayoutTest {
    private fun parse(text: String): TreeScreen = TreeParser.parse(TreeParser.load(text))

    @Test fun clippedItemUsesTheViewportForDrawingAndHitTesting() {
        val screen = parse("""
            {"format":"lensui/v1","initial":"a","pages":{"a":{
              "id":"root","type":"scroll","x":100,"y":100,"w":40,"h":20,"children":[
                {"id":"model","type":"item","x":5,"w":24,"h":24,"src":"DIAMOND","tooltip":"Diamond"}
              ]
            }}}
        """.trimIndent())
        val layout = Layout(screen, "a", 0, emptyMap())
        val item = layout.layers.single { it.node.id == "model" }
        assertEquals(Rect(105.0, 100.0, 24.0, 24.0), item.bounds)
        assertEquals(Box(105, 100, 24, 20), item.box)
        assertEquals(StageClip(121 * 32, 4096, -8), item.itemClip(screen.scale, 5.0))
        assertEquals("root", layout.hit(115.0, 115.0)?.node?.id)
        assertEquals("model", layout.hit(115.0, 115.0, clipItems = true)?.node?.id)
        assertNull(layout.hit(115.0, 120.0, clipItems = true))
    }

    @Test fun viewportTranslationCarriesAllFourEdges() {
        val clip = assertNotNull(StageClip.forBox(Rect(96.0, 92.0, 40.0, 40.0), Box(104, 100, 24, 20), 0.02))
        val lower = (clip.x / 32) or (((clip.y - 4096) / 32) shl 12)
        val upper = -clip.z / 8 - 1
        val left = ((lower shr 18) or (upper shl 6)) and 511
        val right = (upper shr 3) and 511
        val bottom = lower and 511
        val top = (lower shr 9) and 511
        assertEquals(listOf(105, 129, 121, 101), listOf(left, right, bottom, top))
    }

    private fun dynamic(direction: String, axisField: String? = null, rowCount: Int = 4): String {
        val rows = (0 until rowCount).joinToString(",") { "{\"id\":\"row-${it.toString().padStart(5, '0')}\"}" }
        return """
        {
          "format":"lensui/v1",
          "initial":"a",
          "theme":{"accent":"#123456","barTrack":"#101112"},
          "data":{"rows":[$rows]},
          "pages":{"a":{
            "id":"root","type":"scroll","w":60,"h":20,"direction":"$direction","gap":2,
            "items":"rows"${axisField?.let { ",\"$it\":20" }.orEmpty()},
            "smoothTicks":4,"snapToItems":true,"onEnd":"emit:edge",
            "scrollbar":{"width":3,"track":"@barTrack","autoHideTicks":8},
            "template":{"id":"cell","type":"panel","action":"emit:pick"}
          }}
        }
    """.trimIndent()
    }

    @Test fun dynamicScrollSpecAndHorizontalVirtualization() {
        val screen = parse(dynamic("row"))
        val root = screen.pages.getValue("a")
        assertFalse(root.column)
        assertEquals(20, root.repeat!!.rowHeight)
        assertEquals(4, root.scrollSpec.smoothTicks)
        assertTrue(root.scrollSpec.snapToItems)
        assertEquals("emit:edge", root.scrollSpec.onEnd)
        assertEquals(0x123456, root.scrollSpec.scrollbar.thumb)
        assertEquals(0x101112, root.scrollSpec.scrollbar.track)

        val layout = Layout(screen, "a", 0, emptyMap())
        assertEquals(26, layout.limits.getValue("root"))
        assertTrue(layout.stops["root"].isNullOrEmpty())
        val items = layout.layers.filter { "root" in it.parents }
        assertEquals(listOf(0, 22, 44), items.map { it.box.x })
        assertEquals(Box(0, 17, 60, 3), layout.scrollbars.getValue("root").track)
        assertTrue(layout.scrollbars.getValue("root").box.w >= 4)
    }

    @Test fun staticScrollExposesClampedItemStopsAndTrackWidth() {
        val screen = parse("""
            {
              "format":"lensui/v1","initial":"a",
              "pages":{"a":{
                "id":"root","type":"scroll","w":40,"h":30,"gap":2,
                "scrollbar":{"width":4,"thumb":"#abcdef","track":"#111111"},
                "children":[
                  {"id":"one","type":"panel","h":20},
                  {"id":"two","type":"panel","h":20},
                  {"id":"three","type":"panel","h":20}
                ]
              }}
            }
        """.trimIndent())
        val layout = Layout(screen, "a", 0, emptyMap())
        assertEquals(34, layout.limits.getValue("root"))
        assertEquals(listOf(0, 22, 34), layout.stops.getValue("root"))
        assertEquals(Box(36, 0, 4, 30), layout.scrollbars.getValue("root").track)
    }

    @Test fun horizontalTailVirtualizesTenThousandRowsAtNonZeroOffset() {
        val screen = parse(dynamic("row", rowCount = 10_000))
        val initial = Layout(screen, "a", 0, emptyMap())
        val limit = initial.limits.getValue("root")
        assertTrue(limit > 0)

        val layout = Layout(screen, "a", 0, mapOf("root" to limit))
        val tail = layout.layers.single { it.node.itemId == "row-09999" }
        assertEquals("row-09999", tail.node.itemId)
        assertEquals(40, tail.box.x)
        assertEquals("row-09999", layout.hit(tail.box.cx, tail.box.cy)?.node?.itemId)
    }

    @Test fun tinyOverflowTrackHidesAndTwoPixelTrackLeavesTravel() {
        val tiny = parse(dynamic("row", rowCount = 2).replace("\"w\":60", "\"w\":1"))
        assertNull(Layout(tiny, "a", 0, emptyMap()).scrollbars["root"])

        val screen = parse("""
            {
              "format":"lensui/v1","initial":"a",
              "pages":{"a":{"id":"root","type":"scroll","w":40,"h":2,
                "children":[{"id":"item","type":"panel","h":20}]}}
            }
        """.trimIndent())
        val bar = Layout(screen, "a", 0, emptyMap()).scrollbars.getValue("root")
        assertEquals(1, bar.track.h - bar.box.h)
    }

    @Test fun axisSpecificFieldsAndStaticOnEndAreRejected() {
        assertFails { parse(dynamic("column", "itemWidth")) }
        assertFails { parse(dynamic("row", "rowHeight")) }
        assertFails {
            parse("""
                {
                  "format":"lensui/v1","initial":"a",
                  "pages":{"a":{"id":"root","type":"scroll","onEnd":"emit:end","children":[]}}
                }
            """.trimIndent())
        }
    }
}
