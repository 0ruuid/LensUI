package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.assets.Art
import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.runtime.ComponentPainter
import com.hiusers.mc.lensui.runtime.DrawCommand
import com.hiusers.mc.lensui.runtime.LocalHover
import java.io.File
import kotlin.test.*

class PresentedFrameTest {
    private fun tree(body: String, data: String = "{}") = TreeParser.parse(TreeParser.load("""
        {"format":"lensui/v1","initial":"home","data":$data,
        "pages":{"home":{"id":"root","type":"stack","children":[$body]}}}
    """))
    private fun focus(state: TreeState, x: Int, y: Int) =
        state.pointer.absolute((x - 240) / 10f, (y - 135) / 10f)

    @Test fun focusRevealsAndEditsTargetWhileKeepingCategoryAndSelection() {
        val model = tree("""
            {"id":"find","type":"button","text":"Find","action":"focus:query","w":60,"h":18,
             "visible":"!${'$'}{input.query.active}"},
            {"id":"clear","type":"button","text":"Clear","action":"clear:query","w":60,"h":18,
             "visible":"${'$'}{input.query.active}"},
            {"id":"query","type":"input","x":70,"w":120,"h":18,"visible":"${'$'}{input.query.active}"},
            {"id":"category","type":"button","text":"Unread","action":"emit:unread","y":20,"w":90,"h":18},
            {"id":"choice","type":"button","text":"Pick","action":"emit:pick","selectOnEmit":true,"y":40,"w":90,"h":18}
        """)
        val s = TreeState(model)
        focus(s,20,50)
        s.click()
        assertEquals("choice",s.selected)
        focus(s,20,27)
        assertIs<Effect.Emit>(s.click())
        assertEquals("choice",s.selected)
        focus(s,20,9)
        s.markPresented()
        assertNull(s.clickPresented { it.id != "query" })
        assertNull(s.field)
        assertNull(s.layout.node("query"))
        val guards = mutableListOf<String>()
        assertIs<Effect.Edit>(s.clickPresented { guards.add(it.id) })
        assertEquals(listOf("find","query"), guards)
        assertEquals("query",s.field)
        assertNotNull(s.layout.node("query"))
        assertNotNull(s.layout.node("category"))
        s.change("临时")
        s.finish(false)
        assertNull(s.layout.node("query"))
        s.markPresented()
        assertIs<Effect.Edit>(s.clickPresented { true })
        s.change("0")
        s.finish(true)
        assertNotNull(s.layout.node("query"))
        s.markPresented()
        s.clickPresented { true }
        assertEquals("",s.values["query"])
        assertNull(s.layout.node("query"))
        assertEquals("choice",s.selected)
        assertFails { tree("""{"id":"a","type":"button","text":"bad","action":"focus:a"}""") }
        assertFails { tree("""{"id":"a","type":"button","text":"bad","action":"close","selectOnEmit":true}""") }
    }

    @Test fun renderSlotsOutliveRowsButInputStillUsesRowIdentity() {
        val model = tree("""
           {"id":"tray","type":"scroll","w":60,"h":30,"direction":"row","itemWidth":30,
            "items":"items","template":{"id":"slot","type":"panel","action":"emit:inspect","selectOnEmit":false,
            "children":[{"id":"model","type":"item","src":"STONE"}]}}
        """, """{"items":[{"id":"a"},{"id":"b"}]}""")
        val state = TreeState(model)
        val painter = ComponentPainter(model,"Player",Art(emptyMap()),true)
        fun keys() = state.layout.layers.filter { it.node.type == Kind.ITEM }.map {
            val command = painter.draw(it,4.0,false,false,false,false,null,null).commands.single()
            assertIs<DrawCommand.Item>(command).key
        }
        val before = keys()
        assertEquals(2,before.distinct().size)
        focus(state,10,10)
        state.markPresented()
        state.refresh(Dataset.read(mapOf("items" to listOf(mapOf("id" to "c"),mapOf("id" to "d")))))
        assertEquals(before,keys())
        assertNull(state.clickPresented { fail("reused display must not redirect an old click") })
        state.markPresented()
        assertEquals("c",assertIs<Effect.Emit>(state.clickPresented { true }).itemId)
        assertNull(state.selected)
    }

    @Test fun liveInputCoalescesEditsAndCancelDiscardsPendingText() {
        val model = tree("""
            {"id":"query","type":"input","onInput":"emit:find","debounceTicks":3,"w":140,"h":24}
        """)
        val s = TreeState(model)
        focus(s,12,10)
        assertIs<Effect.Edit>(s.click())
        s.change("邮")
        repeat(2) { s.advance() }
        s.change("邮件")
        repeat(2) { s.advance() }
        assertNull(s.takePendingEffect())
        s.advance()
        val event = assertIs<Effect.Emit>(s.takePendingEffect())
        assertEquals("find",event.name)
        assertEquals("邮件",event.values["query"])
        assertNull(event.itemId)
        assertEquals("query",s.field)
        s.change("撤销")
        s.finish(false)
        repeat(5) { s.advance() }
        assertNull(s.takePendingEffect())
        assertEquals("",s.values["query"])
        assertFails { tree("""{"id":"query","type":"input","onInput":"close"}""") }
        assertFails { tree("""{"id":"query","type":"input","debounceTicks":1}""") }
    }

    @Test fun refreshedRowsDoNotRedirectQueuedClicks() {
        val model = tree("""
            {"id":"mail","type":"scroll","w":100,"h":20,"scrollbar":{"width":0},
             "items":"mails","rowHeight":20,"template":{"id":"row","type":"button","text":"Mail","action":"emit:read"}}
        """, """{"mails":[{"id":"first"},{"id":"second"}]}""")
        val state = TreeState(model)
        focus(state, 20, 10)
        state.markPresented()
        state.refresh(Dataset.read(mapOf("mails" to listOf(mapOf("id" to "second")))))
        assertNull(state.clickPresented { fail("A different row has not been presented") })
        state.markPresented()
        assertEquals("second", assertIs<Effect.Emit>(state.clickPresented { true }).itemId)
    }

    @Test fun unchangedButtonCannotActOnUnpresentedMailContext() {
        val model = tree("""
            {"id":"claim","type":"button","text":"Claim","w":100,"h":20,
             "action":"emit:claim","actionContext":"${'$'}{mailKey}"}
        """, """{"mailKey":"old"}""")
        val state = TreeState(model)
        focus(state, 20, 10)
        state.markPresented()
        state.refresh(Dataset.read(mapOf("mailKey" to "new")))
        assertNull(state.clickPresented { fail("The state has switched to another mail") })
        state.markPresented()
        assertEquals("claim", assertIs<Effect.Emit>(state.clickPresented { true }).name)
        state.refresh(Dataset.read(mapOf("mailKey" to "")))
        state.markPresented()
        assertNull(state.clickPresented { fail("Missing action context") })
    }

    @Test fun patchesMergeBeforeOneLayoutAndExplicitRefreshWins() {
        val model = tree("""{"id":"text","type":"text","text":"${'$'}{status}","w":100,"h":20}""")
        val state = TreeState(model)
        val pending = SessionUpdates()
        pending.add(Dataset.read(mapOf("status" to "loading", "count" to 1)))
        pending.add(Dataset.read(mapOf("status" to "ready")))
        pending.invalidate("rank")
        pending.invalidate(null)
        pending.invalidate("coins")
        val update = assertNotNull(pending.drain())
        val before = state.layoutCount
        state.applyUpdates(update.patch, update.keys)
        assertEquals(setOf<String?>(null), update.keys)
        assertEquals(before + 1, state.layoutCount)
        assertEquals("ready", state.layout.node("text")?.text)
        assertEquals("1", state.bindings.dataset.fields["count"])
        assertNull(pending.drain())
    }

    @Test fun immediateHoverRespectsLayersAndAuthoredColors() {
        val model = tree("""
            {"id":"styled","type":"button","w":64,"h":24,"text":"A","action":"close",
             "stateTransition":{"ticks":2},"states":{"hover":"#778899"}},
            {"id":"check","type":"checkbox","x":70,"w":64,"h":24,"text":"B"},
            {"id":"blocked","type":"button","x":140,"w":64,"h":24,"text":"C","action":"close"},
            {"id":"front","type":"panel","x":150,"w":40,"h":22,"action":"select"},
            {"id":"locked","type":"button","enabled":false,"x":210,"w":64,"h":24,"text":"D","action":"close"}
        """)
        val layout = TreeState(model).layout
        val painter = ComponentPainter(model,"Player",Art(emptyMap()),true)
        fun panel(id: String, over: Boolean = false, pressed: Boolean = false): DrawCommand.Panel {
            val i = layout.layers.indexOfFirst { it.node.id == id }
            val draw = painter.draw(layout.layers[i], layout.depths[i], over, false, false, pressed,
                "false",null,layout.allowLocalHover(i))
            return assertIs<DrawCommand.Panel>(draw.commands.first())
        }
        assertEquals(LocalHover.OUTLINE,panel("styled").feedback)
        val first = panel("styled",true)
        assertNotEquals(0x778899,first.rgb)
        painter.colors.tick()
        assertEquals(0x778899,panel("styled",true).rgb)
        assertEquals(LocalHover.FACE,panel("check").feedback)
        assertEquals(LocalHover.NONE,panel("blocked").feedback)
        assertEquals(LocalHover.NONE,panel("locked").feedback)
        assertEquals(LocalHover.NONE,panel("front",pressed=true).feedback)
    }

    @Test fun itemDrawUsesSameClippedGeometryAsHitTest() {
        val model = tree("""
            {"id":"rewards","type":"scroll","direction":"row","w":21,"h":24,"items":"items","itemWidth":20,
             "template":{"id":"prize","type":"item","src":"STONE","action":"emit:pick"}}
        """, """{"items":[{"id":"first"},{"id":"second"}]}""")
        val layout = Layout(model,"home",0,mapOf("rewards" to 9))
        val placed = layout.layers.single { it.node.itemId == "second" }
        val z = layout.depths[layout.layers.indexOf(placed)]
        val painter = ComponentPainter(model,"Player",Art(emptyMap()),true)
        val draw = painter.draw(placed,z,false,false,false,false,null,null)
        val item = assertIs<DrawCommand.Item>(draw.commands.single())
        assertNotNull(item.clip)
        assertEquals(placed.itemClip(model.scale,z - 0.009),item.clip)
        assertEquals(placed.node.id, layout.hit(placed.box.cx,placed.box.cy,clipItems=true)?.node?.id)
        assertNotEquals(placed.node.id, layout.hit(placed.box.cx,placed.box.cy,clipItems=false)?.node?.id)
    }

    @Test fun wireConstantsMatchTheShaderAndDecodeAllFourEdges() {
        val shader = File("pack/assets/lensui/shaders/include/clip.glsl").readText()
        fun value(symbol: String) = Regex("\\b$symbol = ([0-9.]+);").find(shader)!!.groupValues[1].toDouble()
        assertEquals(STAGE_UNIT, value("LENS_STAGE_UNIT"))
        assertEquals(CLIP_XY_TILE.toDouble(), value("LENS_CLIP_XY_TILE"))
        assertEquals(CLIP_Y_ORIGIN.toDouble(), value("LENS_CLIP_Y_ORIGIN"))
        assertEquals(CLIP_Z_TILE.toDouble(), value("LENS_CLIP_Z_TILE"))
        assertEquals(CLIP_EDGE_MASK.toDouble(), value("LENS_CLIP_EDGE_MASK"))
        val stamp = assertNotNull(StageClip.forBox(Rect(0.0,0.0,480.0,270.0),Box(20,35,350,180),STAGE_UNIT))
        val lower = (stamp.x / CLIP_XY_TILE) or (((stamp.y - CLIP_Y_ORIGIN) / CLIP_XY_TILE) shl 12)
        val upper = -stamp.z / CLIP_Z_TILE - 1
        assertEquals(listOf(21,216,371,36), listOf((lower shr 18) or (upper shl 6), lower, upper shr 3, lower shr 9)
            .map { it and CLIP_EDGE_MASK })
    }

    @Test fun activityExtendsIdleButNotAbsoluteLimit() {
        val timeout = SessionTimeout(idleSeconds=3,maxSeconds=15)
        assertTrue(timeout.expired(60,0))
        assertFalse(timeout.expired(60,59))
        assertTrue(timeout.expired(300,299))
        assertFalse(SessionTimeout(idleSeconds=0,maxSeconds=15).expired(299,0))
    }
}
