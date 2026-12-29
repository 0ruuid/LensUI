package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.assets.Art
import com.hiusers.mc.lensui.authoring.LensPreview
import com.hiusers.mc.lensui.command.LensCommand
import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.runtime.ComponentPainter
import com.hiusers.mc.lensui.runtime.DrawCommand
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.*

class PresentationTest {
    private val source = File(".agents/skills/lensui-design/assets/journey.json").readText()
    private fun parse(json: String = source) = TreeParser.parse(TreeParser.load(json.replace('@','$')))
    private fun simple(children: String) = parse("""
        {"format":"lensui/v1","initial":"main","pages":{"main":{"type":"stack","id":"root","children":[$children]}}}
    """)
    private fun TreeState.point(id: String) {
        val box = layout.placed(id)!!.box
        pointer.absolute(((box.cx-240)/10).toFloat(),((box.cy-135)/10).toFloat())
    }

    @Test fun viewportSelectionIsOrderedAndUsesScaledGuiWidth() {
        val tree = parse()
        assertSame(tree,tree.forViewport(null))
        assertSame(tree,tree.forViewport(LensViewport(1280,720,2)))
        assertEquals("compact",tree.forViewport(LensViewport(1280,720,3)).layoutId)
        assertEquals("default",tree.forViewport(LensViewport(1441,810,3)).layoutId)
        assertEquals("wide",tree.forViewport(LensViewport(2560,1080,3)).layoutId)
        assertEquals("compact",tree.forViewport(LensViewport(1280,500,3)).layoutId)
        assertEquals("wide",tree.forViewport(null,"wide").layoutId)
        assertFails { tree.forViewport(null,"wrong") }
        assertFails { LensViewport(1024,720,0) }
        assertEquals(LensCommand.Open("journey","wide"),LensCommand.parse(arrayOf("open","journey","--layout=wide")))
        for (layout in listOf("default","compact","wide")) {
            val s = TreeState(tree.forViewport(null,layout))
            s.point("action")
            assertEquals("action",s.focus()?.node?.id)
            s.markPresented()
            s.clickPresented { true }
            assertEquals("notes",s.page)
            assertTrue(s.layout.node("summary")!!.text.endsWith(layout))
        }
    }

    @Test fun malformedVariantsNeverReachAnOpenSession() {
        for ((old,new) in listOf(
            "maxWidth\": 480" to "maxWidth\": 480, \"minWidth\": 500",
            "\"card\": {" to "\"missing\": {",
            "\"x\": 82" to "\"action\": \"close\"",
            "toggle:details" to "toggle:section",
            "\"delay\": 3" to "\"delay\": -1",
            "\"pitch\": 1.35" to "\"pitch\": 4.0",
            "\"gte\"" to "\"eval\""
        )) {
            assertContains(source,old)
            assertFails(old) { parse(source.replaceFirst(old,new)) }
        }
        assertFails { parse(source.replace("state.details","state.missing")) }
    }

    @Test fun togglesAreIsolatedAndAffectBothVisibilityAndAppearance() {
        val screen = parse()
        val s = TreeState(screen)
        val other = TreeState(screen)
        s.point("details")
        s.markPresented()
        s.clickPresented { true }
        assertNull(s.presentedControl())
        assertNotNull(s.layout.node("foot"))
        assertEquals("收起提示",s.layout.node("details")!!.text)
        assertEquals(0xffca82,s.layout.node("details")!!.background)
        assertNull(other.layout.node("foot"))
        assertFalse(s.changeState("details","not-a-bool"))
        s.refresh(Dataset.read(mapOf("distance" to 1)))
        assertFalse(s.layout.node("action")!!.enabled)
        s.refresh(Dataset.read(mapOf("distance" to 11)))
        assertTrue(s.layout.node("action")!!.enabled)
        assertTrue(s.changeState("section","camp"))
        assertFalse(s.layout.node("action")!!.enabled)
        assertTrue(s.changeState("details","false"))
        assertNull(s.layout.node("foot"))
    }

    @Test fun rowPredicatesAndStyledTextFollowPatches() {
        val tree = simple("""
            {"id":"rows","type":"scroll","items":"rows","rowHeight":24,"h":48,"w":150,
             "template":{"id":"card","type":"text","runs":[{"text":"@{item.label}","color":"#ffc055"},{"text":" km","bold":true}],
             "visibleIf":{"not":{"lt":["@{item.count}",1]}}}}
        """)
        val s = TreeState(tree)
        s.refresh(Dataset.read(mapOf("rows" to listOf(mapOf("id" to "abc","count" to 2,"label" to "12")))))
        fun patch(key: String, value: String) {
            s.applyUpdates(null,emptySet(),listOf(RowEdit("rows",RowOp.PATCH,listOf(mapOf("id" to "abc",key to value)))))
        }
        patch("label","16")
        val row = s.layout.layers.single { it.node.itemId != null }
        val painted = ComponentPainter(tree,"Player",Art(emptyMap()),true)
            .draw(row,4.0,false,false,false,false,null,null)
        val runs = (painted.commands.single() as DrawCommand.Text).runs
        assertEquals("16",runs.first().text)
        assertEquals(0xffc055,runs.first().color)
        assertTrue(runs.last().bold!!)
        patch("count","0")
        assertTrue(s.layout.layers.none { it.node.itemId != null })
    }

    @Test fun textWrapSupportsGraphemesAlignmentAndEllipsis() {
        val text = simple("""{"type":"text","id":"t","text":"甲乙丙丁戊己庚辛","wrap":true,"maxLines":2,
            "lineHeight":11,"align":"right","valign":"bottom","w":34,"h":32}""").nodes.last()
        val b = Rect(0.0,0.0,34.0,32.0)
        val lines = Typesetter.layout(text,b,1.0,"P") { 10 }
        assertTrue(lines.clipped)
        assertEquals(listOf("甲乙丙","丁戊…"),lines.lines.map { it.text })
        assertEquals(17.0,lines.lines.first().x)
        assertEquals(27.5,lines.lines.last().y)
        val labelled = text.copy(text="A\u0301\n😀")
        assertEquals(listOf("A\u0301","😀"),Typesetter.layout(labelled,b,1.0,"P") { 10 }.lines.map { it.text })
        assertTrue(Typesetter.layout(text,b.copy(w=3.0),1.0,"P") { 10 }.clipped)
        assertTrue(Typesetter.layout(text,b,1.0,"P",b.copy(h=10.0)) { 10 }.lines.isEmpty())
    }

    @Test fun compareCardsStayInsideViewportAndDelaysAreConfigurable() {
        val pointer = Pointer(5.0,10)
        for (yaw in listOf(-24f,24f)) for (pitch in listOf(-13.5f,13.5f)) {
            pointer.absolute(yaw,pitch)
            val boxes = hintBoxes(pointer,listOf(300 to 247,255 to 120))
            assertFalse(boxes.first().overlaps(boxes.last()))
            assertTrue(boxes.all { it.x >= 2 && it.x + it.w <= 478 && it.y >= 2 && it.y+it.h <= 268 })
        }
        val tip = TooltipState()
        tip.focus("first",true,0)
        assertTrue(tip.visible)
        tip.focus("second",true,2)
        assertFalse(tip.due())
        assertTrue(tip.due())
        tip.focus(null,false)
        assertFalse(tip.visible)
    }

    @Test fun soundGatesArePerViewerAndPerEvent() {
        val hover = parse().sounds.getValue("hover")
        val gate = SoundGate()
        assertTrue(gate.accept("hover",hover,10))
        assertFalse(gate.accept("hover",hover,13))
        assertTrue(gate.accept("click",hover,13))
        assertTrue(gate.accept("hover",hover,14))
        assertTrue(SoundGate().accept("hover",hover,13))
        assertFalse(gate.accept("hover",hover.copy(volume=0f),20))
    }

    @Test fun visualAuditCatchesHiddenOutsideAndTruncatedTargets(@TempDir folder: File) {
        val tree = simple("""
            {"id":"button","type":"button","text":"ok","w":60,"h":20,"action":"close"},
            {"id":"block","type":"panel","blockInput":true,"w":60,"h":20},
            {"id":"gone","type":"text","text":"gone","x":700,"w":60,"h":20},
            {"id":"bad","type":"text","text":"abcdef","wrap":true,"maxLines":1,"w":12,"h":15}
        """)
        val preview = LensPreview(Art(emptyMap())) { error("unexpected bitmap") }
        assertTrue(preview.write(tree,folder.resolve("bad.html")) >= 3)
        val audit = folder.resolve("bad.audit.json").readText()
        for (code in listOf("occluded","outside","truncated")) assertContains(audit,code)
        assertEquals(0,preview.write(parse(),folder.resolve("journey.html")))
        val report = folder.resolve("journey.audit.json").readText()
        assertContains(report,"state.details")
        assertContains(report,"compact")
        assertContains(report,"wide")
    }

    @Test fun switchesRetainStateOnBackButNotOnOtherScreens() {
        val screen = parse(source.replace("toggle:details","set:section:camp"))
        val s = TreeState(screen)
        s.point("details")
        s.markPresented()
        s.clickPresented { true }
        assertEquals("camp",s.bindings.state["section"])
        assertFalse(s.layout.node("action")!!.enabled)
        s.switchTo("notes")
        assertTrue(s.canGoBack)
        s.navigate("back")
        assertEquals("camp",s.bindings.state["section"])
        assertEquals("trail",TreeState(screen).bindings.state["section"])
    }

    @Test fun auditFindsObstructionInsideModal(@TempDir dir: File) {
        val tree = parse("""
            {"format":"lensui/v1","initial":"home","modals":{"check":{"content":{
                "type":"stack","id":"dialogbox","w":130,"h":60,"children":[
                {"type":"button","id":"yes","text":"OK","action":"dismiss","w":60,"h":24},
                {"type":"panel","id":"over","w":60,"h":24}
            ]}}},"pages":{"home":{"id":"top","type":"stack","children":[
              {"type":"button","id":"go","text":"Open","action":"modal:check","w":80,"h":30}
            ]}}}
        """)
        val preview = LensPreview(Art(emptyMap())) { error("unexpected bitmap") }
        assertEquals(1,preview.write(tree,dir.resolve("modal.html")))
        val json = dir.resolve("modal.audit.json").readText()
        assertContains(json,"home / check")
        assertContains(json,"covered")
        assertContains(json,"yes")
    }

    @Test fun repeatedHintTracksBothItemSnapshotsWithoutLayout() {
        data class Stack(override val label: String,val serial: Int): Visual
        val s = TreeState(parse())
        val layout = s.layout
        repeat(2) { i ->
            val held = Stack("IRON_SWORD",i)
            val next = Stack("DIAMOND_SWORD",7)
            s.refresh(Dataset.read(mapOf("held" to held,"reward" to next)) { it as? Stack })
            assertSame(layout,s.layout)
            val node = s.layout.node("reward")!!
            assertEquals(next,node.tooltipStack)
            assertEquals(held,node.hint!!.comparison)
            assertEquals("IRON_SWORD",node.hint!!.compareMaterial)
        }
    }

    @Test fun inlineComponentPropsSupportRichTextAndPredicates() {
        val tree = parse("""
          {"format":"lensui/v1","initial":"main","components":{"badge":{
              "props":{"n":{"type":"number","default":0}},
              "root":{"type":"text","runs":[{"text":"XP: @{props.n}"}],
                "visibleIf":{"gte":["@{props.n}",1]}}}},
           "pages":{"main":{"id":"root","type":"stack","children":[
             {"id":"demo","use":"badge","props":{"n":"@{xp}"}}
           ]}}}
        """)
        val state = TreeState(tree)
        assertNull(state.layout.node("demo"))
        state.refresh(Dataset.read(mapOf("xp" to 4)))
        assertEquals("XP: 4",state.layout.node("demo")!!.flow!!.runs.single().text)
        state.refresh(Dataset.read(mapOf("xp" to "bad")))
        assertNull(state.layout.node("demo"))
    }
}
