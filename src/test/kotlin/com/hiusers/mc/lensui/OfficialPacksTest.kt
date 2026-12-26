package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.command.LensCommand
import com.hiusers.mc.lensui.assets.*
import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.official.*
import com.hiusers.mc.lensui.runtime.ComponentPainter
import com.hiusers.mc.lensui.runtime.DrawCommand
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class OfficialPacksTest {
    companion object {
        private fun archive(id: String) = File(System.getProperty("lens.$id"))
        private val official by lazy {
            compileCatalog(OfficialPacks.ids.associateWith { id ->
                UiPackages.readForTool(archive(id),null).getValue(id)
            })
        }
    }
    private fun open(id: String) = TreeState(official.trees.getValue("$id:main"),clipItems=true).apply { settle() }
    private fun TreeState.settle() { repeat(15) { if (!advance()) return }; fail("Motion didn't settle") }
    private fun TreeState.aim(x: Double,y: Double) = pointer.absolute(((x-240)/10).toFloat(),((y-135)/10).toFloat())
    private fun TreeState.press(x: Double,y: Double): Effect? {
        aim(x,y)
        markPresented()
        return clickPresented { true }
    }
    private fun TreeState.press(id: String): Effect? {
        val box = requireNotNull(layout.placed(id)) { "Missing $id" }.box
        return press(box.cx,box.cy)
    }
    private fun TreeState.patch(data: Map<String,*>) { refresh(Dataset.read(data)); settle() }

    @Test fun pixelFontIsSharedOptInAndExcludedFromTheBaseSnapshot() {
        val art = official.art
        assertEquals(setOf(PixelFont.ID),art.fonts.keys)
        assertEquals(10,art.advance(PixelFont.ID,'树'.code))
        assertEquals(5,art.advance(PixelFont.ID,'1'.code))
        val combined = Art(official.artwork)
        official.trees.values.forEach(combined::validate)
        combined.base(File("pack"))
        val files = combined.shaderContribution().files
        val ttf = files.keys.single { it.endsWith(".ttf") }
        assertContentEquals(File("src/main/resources/lensui/fonts/pixel.ttf").readBytes(), files[ttf])
        assertContains(files.getValue("assets/lensui/licenses/pixel-ofl.txt").decodeToString(),"SIL OPEN FONT LICENSE")
        assertTrue(combined.baseSnapshot().keys.none { "pixel" in it })
        assertTrue(compileCatalog(emptyMap()).art.fonts.isEmpty())
        for ((id,screen) in official.trees) {
            assertTrue(screen.nodes.filter { it.text.isNotEmpty() || it.tooltip != null }.all { it.font == PixelFont.ID },id)
            val painter = ComponentPainter(screen,"Player",art,true)
            val state = open(id.substringBefore(':'))
            val labels = state.layout.layers.flatMapIndexed { i,layer ->
                painter.draw(layer,state.layout.depths[i],false,false,false,false,state.values[layer.node.id],null)
                    .commands.filterIsInstance<DrawCommand.Text>()
            }
            assertTrue(labels.isNotEmpty())
            assertTrue(labels.all { it.font == "lensui:lensui/pixel" && '…' !in it.text },id)
            if (id=="skills:main") assertTrue(labels.any { it.text=="营火" })
        }
    }

    @Test fun guideBlocksClickThroughAndSwitchesWhenEitherDragKeyIsHeld() = with(open("skills")) {
        for (id in listOf("mouse-left","mouse-right","key-space","mouse-wheel","key-f","key-shift")) {
            val icon = assertNotNull(layout.placed(id))
            assertTrue(icon.node.src in official.art.sprites)
            aim(icon.box.cx,icon.box.cy)
            assertFalse(pan(PanSource.USE,true))
            if (id == "key-f" || id == "key-shift") assertEquals("close",focus()?.node?.action) else assertNull(focus())
        }
        for ((x,y) in listOf(50.0 to 238.0, 434.0 to 249.0)) {
            aim(x,y)
            assertNull(focus())
            assertFalse(pan(PanSource.USE,true))
        }
        for (source in PanSource.values()) {
            aim(240.0,135.0)
            assertTrue(pan(source,true))
            assertEquals("松开停止",layout.node("release-hint")?.text)
            assertNull(layout.node("pan-hint"))
            assertTrue(pan(source,false))
            assertNull(layout.node("release-hint"))
            assertEquals("按住拖动",layout.node("pan-hint")?.text)
        }
        assertTrue(layout.layers.filter { it.box.y + it.box.h < 0 }.all { it.caption() == null })
        press("fit"); settle()
        val nodes = layout.layers.filter { it.node.itemId != null && !it.passive }
        assertEquals(61,nodes.size)
        for (node in nodes) assertEquals(node.node.id,layout.hit(node.box.cx,node.box.cy)?.node?.id)
    }

    @Test fun cornerToolsAndZoomRailTrackTheCameraAcrossAllInputPaths() = with(open("skills")) {
        val view = canvases.view("tree")!!
        fun assertRail() {
            val rail = layout.placed("rail")!!.box
            val ember = layout.placed("zoom-ember")!!.box
            assertEquals(rail.x + rail.w * view.zoomFraction,ember.cx,1.0)
            assertEquals("rail",layout.hit(rail.cx,rail.cy)?.node?.id)
        }
        for (id in listOf("fit","center","minus","plus","exit")) {
            val hit = layout.placed(id)!!.box
            val icon = layout.placed("$id-glyph")!!.box
            assertTrue(icon.w < hit.w && icon.h < hit.h)
            assertEquals(id,layout.hit(hit.x+.5,hit.cy)?.node?.id)
            assertEquals(id,layout.hit(icon.cx,icon.cy)?.node?.id)
        }
        assertRail()
        assertEquals("1.00×",layout.node("scale")?.text)
        press("plus"); settle(); assertRail()
        assertEquals("1.25×",layout.node("scale")?.text)
        press("minus"); settle(); assertRail()
        assertEquals(1.0,view.camera.zoom)
        press("rail"); settle(); assertRail()
        assertEquals(1.34,view.camera.zoom,.00001)
        scroll(-1); settle(); assertRail()
        assertEquals(1.675,view.camera.zoom,.00001)
        assertEquals(0.0,view.camera.x,.00001)
        press("fit"); settle(); assertRail()
        press("actual"); settle(); assertRail()
        assertEquals(1.0,view.camera.zoom)
    }

    @Test fun onlyThreeOfficialScreensAreSeededAndRemovedPacksDoNotResurrect() {
        val root = Files.createTempDirectory("official-packs").toFile()
        try {
            fun seed() = OfficialPacks.seed(root,{true}) { archive(it.substringAfter('/').removeSuffix(".zip")).inputStream() }
            seed()
            val packs = root.resolve("packs")
            val catalog = compileCatalog(UiPackages.read(packs))
            val ids = setOf("augments:main","profile:main","skills:main")
            assertEquals(ids,catalog.trees.keys)
            assertEquals(ids.sorted(),LensCommand.complete(arrayOf("open",""),false,catalog.trees.keys,emptySet()))
            assertTrue(official.trees.values.all { it.requiresPack })
            packs.resolve("profile.zip").delete()
            seed()
            assertFalse(packs.resolve("profile.zip").exists())
            assertEquals(setOf("skills","augments"),UiPackages.read(packs).keys)
        } finally { root.deleteRecursively() }
    }

    @Test fun manualInstallAndOptOutAreRespected() {
        val root = Files.createTempDirectory("official-opt").toFile()
        try {
            root.resolve("packs/augments").mkdirs()
            val profile = root.resolve("packs/profile.zip").apply { writeText("custom") }
            OfficialPacks.seed(root,{it!="skills"}) { error("should not extract $it") }
            assertFalse(root.resolve("packs/skills.zip").exists())
            assertFalse(root.resolve("packs/augments.zip").exists())
            assertEquals("custom",profile.readText())
        } finally { root.deleteRecursively() }
    }

    @Test fun threeCardsUseStableIdsAndCannotReuseAnOldOffer() = with(open("augments")) {
        val demo = Offers(bindings.dataset)
        assertEquals("iron-legs",(press(240.0,109.0) as Effect.Emit).itemId)
        assertEquals("edge-book",(press(157.0,62.0) as Effect.Emit).itemId)
        assertEquals("roll",(press("roll") as Effect.Emit).name)
        aim(240.0,109.0)
        markPresented()
        patch(demo.reroll()!!)
        assertNull(clickPresented { true })
        assertNull(demo.find("iron-legs"))
        assertEquals("carrot",(press(240.0,109.0) as Effect.Emit).itemId)
        patch(demo.reroll()!!)
        assertNull(demo.reroll())
        assertNull(press("roll"))
        assertEquals("skip",(press("skip") as Effect.Emit).name)
        dismiss()
        assertTrue(closing)
        assertNull(press("skip"))
        repeat(4) { advance() }
        assertTrue(finished)
    }

    @Test fun profileHasNoModeLabelAndShowsOnlyPresentDamagedItems() = with(open("profile")) {
        assertNull(layout.placed("gear0-item"))
        assertTrue(layout.layers.none { "生存模式" in it.node.text || "主世界" in it.node.text })
        assertTrue(layout.node("avatar")!!.appearance!!.inherit)
        assertEquals(listOf("close"),layout.layers.mapNotNull { it.node.action })
        patch(mapOf("gear0" to "IRON_HELMET","gear0-left" to 34,"gear0-mid" to true))
        assertEquals("IRON_HELMET",layout.node("gear0-item")?.src)
        assertEquals(34,layout.node("gear0-mid")?.value)
        assertNull(layout.node("gear0-low"))
        assertNull(durability(100,0))
        assertNull(durability(0,1))
        assertEquals("low" to 1,durability(900,899))
        assertEquals("mid" to 46,durability(100,54))
        assertEquals("good" to 75,durability(400,100))
    }

    @Test fun zoomPreservesHotspotAndPanNeverClicksThroughRelease() = with(open("skills")) {
        val view = canvases.view("tree")!!
        val anchor = Point(320.0,130.0)
        aim(anchor.x,anchor.y)
        val before = view.camera.at(view.viewport,anchor)
        scroll(-1)
        assertEquals(1.25,view.camera.zoom)
        assertEquals(before,view.camera.at(view.viewport,anchor))
        press("center"); settle()
        assertEquals(Camera(),view.camera)
        assertNull(press(109.0,135.0)) // passive rail, not a node
        assertFalse(canvases.dragging)
        assertTrue(pan(PanSource.USE,true))
        repeat(80) { advance() }
        assertTrue(canvases.dragging)
        assertFalse(pan(PanSource.JUMP,false))
        aim(185.0,135.0); advance()
        assertEquals(-76.0,view.camera.x,.001)
        assertNull(press(316.0,135.0))
        assertTrue(canvases.dragging)
        assertTrue(pan(PanSource.USE,false))
        assertFalse(canvases.dragging)
        assertEquals(-207.0,view.camera.x,.001)
        aim(180.0,134.0); advance()
        assertEquals(-207.0,view.camera.x,.001)
        press("center"); settle()
        assertEquals("camp",(press(240.0,135.0) as Effect.Emit).itemId)
        aim(240.0,135.0)
        assertTrue(pan(PanSource.JUMP,true))
        assertTrue(pan(PanSource.JUMP,false))
        aim(21.0,238.0)
        assertFalse(pan(PanSource.USE,true))
        assertFalse(canvases.dragging)
        assertEquals(Camera(),open("skills").canvases.view("tree")!!.camera)
    }

    @Test fun overviewShowsEveryNodeAndInspectorBlocksInputBehindIt() = with(open("skills")) {
        val demo = SkillDemo(bindings.dataset)
        val view = canvases.view("tree")!!
        assertNotNull(layout.placed("overview")?.mapMarker)
        assertTrue(layout.layers.any { it.node.itemId != null && it.box.x < 0 })
        assertTrue(layout.layers.any { it.node.itemId != null && it.box.y > 270 })
        assertEquals(OVERSCAN,layout.placed("slate")!!.visible)
        assertEquals(1.0,bindings.screen.scale*STAGE_UNIT*1.64*135,.00001)
        assertEquals(DESIGN,view.viewport)
        press("fit"); settle()
        assertTrue(view.camera.zoom < .5)
        val nodes = layout.layers.filter { it.node.itemId != null && !it.passive }
        assertEquals(61,nodes.size)
        assertTrue(nodes.all { it.caption() == null })
        assertEquals(121,layout.layers.count { it.node.itemId != null })
        assertEquals(layout.layers.size,layout.layers.distinctBy { it.paintKey }.size)
        val wind = nodes.single { it.node.itemId == "wind" }
        val choice = press(wind.node.id) as Effect.Emit
        patch(demo.inspect(choice.itemId!!))
        assertEquals("定位前置技能",layout.node("learn")?.text)
        assertNull(layout.hit(396.0,155.0))
        aim(396.0,155.0)
        assertFalse(pan(PanSource.USE,true))
        assertNull(layout.node("overview"))
        assertEquals(1.25,view.camera.zoom)
        assertEquals(166.0,layout.layers.single { it.node.itemId=="wind" }.box.cx,1.0)
        assertEquals("apply",(press("learn") as Effect.Emit).name)
        patch(demo.apply())
        assertEquals("archer",demo.focus)
        patch(demo.apply())
        assertEquals(3,demo.points)
        assertEquals("退还 1 点",layout.node("learn")?.text)
        val reset = press("center") as Effect.Emit
        assertEquals("dismiss",reset.name)
        patch(demo.inspect(""))
        assertEquals(Camera(),view.camera)
        assertNull(layout.node("detail"))
        press(384.0,232.0); settle()
        assertTrue(view.camera.x > 100)
    }

    @Test fun skillsRequirePrerequisitesAndNeverRefundParentsOrOverspend() {
        val data = official.trees.getValue("skills:main").defaults
        val demo = SkillDemo(data) { official.art.advance(PixelFont.ID,it) }
        demo.inspect("camp")
        assertTrue(demo.apply().isEmpty())
        demo.inspect("smelt"); demo.apply()
        assertEquals(2,demo.points)
        demo.inspect("temper"); demo.apply()
        assertEquals(1,demo.points)
        assertEquals("技能点不足",demo.inspect("smith")["command"])
        assertTrue(demo.apply().isEmpty())
        assertEquals("已有后续技能",demo.inspect("smelt")["command"])
        assertTrue(demo.apply().isEmpty())
        demo.inspect("temper"); demo.apply()
        demo.inspect("smelt"); demo.apply()
        assertEquals(4,demo.points)
        assertEquals(4,SkillDemo(data).points)
        assertTrue(demo.inspect("unknown").isEmpty())
        for(row in data.lists.getValue("graph")) {
            for(key in listOf("src","lit","dim","icon","locked","available","learned")) {
                row[key]?.let { assertTrue(it in official.art.sprites,it) }
            }
            if ("name" in row) {
                val detail = demo.inspect(row.getValue("id"))
                for (i in 0..2) {
                    val line = detail.getValue("line$i").toString()
                    assertTrue(line.codePoints().toArray().sumOf { official.art.advance(PixelFont.ID,it) } <= 122,line)
                }
                fun String.clean() = replace(" ","")
                assertEquals(row.getValue("effect").clean(),(0..2).joinToString("") { detail["line$it"].toString() }.clean())
            }
        }
    }
}
