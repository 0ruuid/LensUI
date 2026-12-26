package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.assets.*
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlin.test.*

class TreeTest {
    private val studio = File("src/test/fixtures/screens/studio.json")
    private val art = File("src/test/fixtures/art")
    private fun load(file: File=studio) = TreeParser.parse(TreeParser.load(file))
    private fun parse(text:String): TreeScreen {
        val file = Files.createTempFile("tree", ".json").toFile()
        try { file.writeText(text); return load(file) } finally { file.delete() }
    }
    private fun TreeState.aim(x: Int,y: Int) = pointer.absolute((x-240)/10f,(y-135)/10f)
    private fun TreeState.aim(id: String) {
        val b=layout.layers.single { it.node.id==id }.box
        aim(b.cx.toInt(),b.cy.toInt())
        assertEquals(id, focus()?.node?.id)
    }
    private fun TreeState.settle() { repeat(12) { advance() } }

    @Test fun independentFormAndRoute() {
        val screen=load(); val s=TreeState(screen); s.settle()
        s.aim("team"); assertEquals(Effect.Edit(""),s.click())
        s.change("北岸"); s.finish(false); assertEquals("",s.values["team"])
        s.click(); s.change("星光小队"); s.finish(true)
        s.aim("compass"); s.click(); assertEquals("true",s.values["compass"])
        s.aim("supplies"); s.click(); assertEquals("32",s.values["supplies"])
        repeat(30) { s.scroll(1) }; assertEquals("64",s.values["supplies"])
        repeat(30) { s.scroll(-1) }; assertEquals("0",s.values["supplies"])
        s.aim("pine"); val event=assertIs<Effect.Emit>(s.click())
        assertEquals("pine",event.name); assertEquals("星光小队",event.values["team"])
        s.aim("next"); s.click(); assertEquals("kit",s.page); s.settle()
        assertNotNull(s.layout.layers.find { it.node.id=="dest-pine" })
        assertNotNull(s.layout.layers.find { it.node.id=="kit-yes" })
        s.aim("clock"); assertEquals("clock",assertIs<Effect.Emit>(s.click()).source)
        s.aim("back"); s.click(); s.settle(); assertEquals("camp",s.page); assertEquals("pine",s.selected)
        assertEquals("星光小队",s.values["team"]); assertEquals("",TreeState(screen).values["team"])
        s.aim("exit"); assertEquals(Effect.Close,s.click())
    }

    @Test fun flexScrollViewportAndGrid() {
        val s=TreeState(load()); s.settle()
        assertEquals(Box(188,82,122,128),s.layout.layers.single { it.node.id=="routes" }.box)
        assertNull(s.layout.layers.find { it.node.id=="ender" })
        s.aim("pine"); s.scroll(1); assertEquals("shore",s.focus()?.node?.id)
        repeat(20){ s.scroll(1) }; assertEquals(51,s.offset("routes"))
        s.aim("ender"); assertEquals("ender",assertIs<Effect.Emit>(s.click()).name)
        assertNotNull(s.layout.layers.find { it.node.id=="current-ender" })
        s.scroll(-1); assertEquals(31,s.offset("routes"))
        s.scroll(1); assertEquals(51,s.offset("routes"))
        s.aim(318,193);assertNull(s.focus())
        s.aim("next");s.click();s.settle()
        assertEquals(Box(188,114,122,30),s.layout.layers.single { it.node.id=="clock" }.box)
    }

    @Test fun splitPanelsShareEdgesAndHaveRealGutters() {
        val tree=load()
        for ((page, names) in mapOf("camp" to listOf("c-portrait","list-pane","settings"),
            "kit" to listOf("k-portrait","tool-pane","checklist"))) {
            val layout=Layout(tree,page,20,emptyMap())
            val boxes=names.map { id -> layout.layers.single { it.node.id==id }.box }
            assertTrue(boxes.all { it.y==57 })
            assertEquals(5,boxes[1].x-boxes[0].x-boxes[0].w)
            assertEquals(5,boxes[2].x-boxes[1].x-boxes[1].w)
            val cta=layout.layers.single { it.node.id==if(page=="camp") "next" else "done" }.box
            assertEquals(boxes[2].w,cta.w);assertEquals(boxes[2].x,cta.x)
            assertEquals(boxes[0].y+boxes[0].h,cta.y+cta.h)
            assertNull(layout.hit(179.0,100.0))
        }
    }

    @Test fun clippingAndOrder() {
        val tree=parse("""
{
  "format": "lensui/v1",
  "initial": "a",
  "pages": {
    "a": {
      "id": "root",
      "type": "stack",
      "clip": true,
      "w": 100,
      "h": 50,
      "children": [
        {
          "id": "front",
          "type": "button",
          "text": "X",
          "action": "close",
          "x": -10,
          "w": 40,
          "z": 1
        },
        {
          "id": "under",
          "type": "button",
          "text": "Y",
          "action": "close",
          "w": 130
        }
      ]
    }
  }
}
""")
        val l=Layout(tree,"a",0,emptyMap())
        assertEquals(Box(0,0,30,50),l.hit(29.9,20.0)?.box)
        assertEquals("under",l.hit(30.0,20.0)?.node?.id)
        assertNull(l.hit(100.0,20.0)); assertNull(l.hit(10.0,50.0))
    }

    @Test fun motionInterpolatesAndStops() {
        val a=Motion(listOf(Frame(0,0.0,4.0,0.5,"linear"),Frame(10,20.0,0.0,1.0,"out")))
        assertEquals(15.0,a.at(5).x); assertEquals(0.875,a.at(5).scale); assertEquals(a.at(10),a.at(14))
        val s=TreeState(load()); val start=s.layout.layers.single { it.node.id=="next" }.box
        assertTrue(s.advance()); s.settle(); assertFalse(s.advance())
        assertTrue(s.layout.layers.single { it.node.id=="next" }.box.w>start.w)
    }

    @Test fun invalidInputRejected() {
        val doc=studio.readText()
        for ((before,after) in listOf(
            "\"initial\": \"camp\"" to "\"initial\": \"camp\", \"initial\":\"kit\"",
            "\"id\": \"clock\"" to "\"id\": \"pine\"",
            "\"page:kit\"" to "\"page:missing\"",
            "\"step\": 4" to "\"step\": 0",
            "\"target\": \"supplies\"" to "\"target\": \"light\"",
            "\"tick\": 9" to "\"tick\": 0",
            "\"type\": \"slider\"" to "\"type\": \"slider\", \"bad\":2",
            "\"type\": \"grid\"" to "\"type\": \"table\"",
            "\"action\": \"close\"" to "\"action\": \"cmd:op\"",
            "\"surface\": \"flat\"" to "\"surface\": \"unknown\"",
            "\"align\": \"left\"" to "\"align\": \"top\"",
            "\"bold\": true" to "\"bold\": 1",
            "\"src\": \"compass\"" to "\"src\": \"absent\"",
            "\"src\": \"compass\"" to "\"src\": \"frame\"",
            "\"text\": \"远行手册\"" to "\"text\":\"远行手册\", \"font\":\"absent\"")) {
            assertContains(doc,before)
            assertFails("allowed: $after") { Art(art).validate(parse(doc.replaceFirst(before,after))) }
        }
    }

    @Test fun strictJsonRejectsAliasesAndAmbiguousInput() {
        for (text in listOf("{a:1}", "{'a':1}", "{\"n\":null}", "{} {}", "{\"x\":1,}", "/* test */{}", "{\"k\":1,\"k\":2}")) {
            assertFails(text) { TreeParser.load(text) }
        }
        assertEquals(1,TreeParser.load("{\"v\":1}")["v"])
    }

    @Test fun compiledPackRoundTripAndSlices() {
        val a=Art(art); a.validate(load())
        val rect=Rect(0.0,0.0,137.0,83.0)
        val pieces=a.sprites.getValue("frame").slices(rect,1.0)
        assertEquals(9,pieces.size);assertEquals(137.0*83,pieces.sumOf { it.first.w*it.first.h })
        assertEquals(8.0,pieces[0].first.w); assertEquals(121.0,pieces[1].first.w)
        assertEquals(248,crop(rect,rect.copy(y=10.0,h=73.0)).first)
        assertEquals(247,crop(rect,rect.copy(w=42.0)).first)
        assertEquals(249,crop(rect,rect.copy(w=42.0,h=41.0)).first)
        assertEquals(255,crop(rect,rect).first)
        val zip=Files.createTempFile("pack", ".zip").toFile()
        try {
            a.base(File("pack")); assertTrue(a.publish(zip))
            val b=Art(art); b.base(zip.inputStream()); assertFalse(b.publish(zip))
            ZipFile(zip).use { z->
                assertNotNull(z.getEntry("assets/lensui/font/ui/compass.json"))
                assertNotNull(z.getEntry("assets/minecraft/shaders/core/text.fsh"))
                assertEquals(9,z.entries().asSequence().count { it.name.contains("generated/frame/") })
            }
        } finally { zip.delete() }
    }

    @Test fun invalidArtNeverPublished() {
        val dir=Files.createTempDirectory("art").toFile()
        try {
            val f=dir.resolve("bad.png"); f.writeText("not a PNG"); assertFails { Art(dir) }; f.delete()
            dir.resolve("bad.ttf").writeText("not a font"); assertFails { Art(dir) }; dir.resolve("bad.ttf").delete()
            art.resolve("frame.8.png").copyTo(dir.resolve("bad.12.png")); assertFails { Art(dir) }
        } finally { dir.deleteRecursively() }
    }

    @Test fun nestedScrollingBubblesOnlyAtEnds() {
        val tree=parse("""
{
  "format": "lensui/v1",
  "initial": "a",
  "pages": {
    "a": {
      "id": "outside",
      "type": "scroll",
      "h": 60,
      "children": [
        {
          "id": "inner",
          "type": "scroll",
          "h": 60,
          "children": [
            {
              "id": "one",
              "type": "panel",
              "h": 40
            },
            {
              "id": "two",
              "type": "panel",
              "h": 40
            }
          ]
        },
        {
          "id": "foot",
          "type": "panel",
          "h": 60
        }
      ]
    }
  }
}
""")
        val s=TreeState(tree); s.aim(40,10)
        s.scroll(1); assertEquals(20,s.offset("inner")); assertEquals(0,s.offset("outside"))
        s.scroll(1); assertEquals(20,s.offset("inner")); assertEquals(20,s.offset("outside"))
    }

    @Test fun hoverDuringTransitionFollowsMovingTarget() {
        val s=TreeState(load()); s.aim(350,83)
        assertNull(s.focus()); s.settle(); assertEquals("team",s.focus()?.node?.id)
        s.aim("next"); s.click(); s.aim(215,45)
        assertNull(s.focus()); assertNull(s.click())
    }

    @Test fun fontRoundTripWhenSystemFixtureAvailable() {
        // Use local input only. No proprietary font is part of the project or published ZIP.
        val ttf=listOf("/System/Library/Fonts/Supplemental/Arial.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")
            .map(::File).firstOrNull { it.isFile } ?: return
        val dir=Files.createTempDirectory("font").toFile()
        try {
            ttf.copyTo(dir.resolve("test.ttf"))
            val a=Art(dir)
            a.validate(parse("""
{
  "format": "lensui/v1",
  "initial": "a",
  "pages": {
    "a": {
      "id": "root",
      "type": "stack",
      "children": [
        {
          "id": "title",
          "type": "text",
          "font": "test",
          "text": "LensUI"
        }
      ]
    }
  }
}
"""))
            a.base(File("pack")); val zip=dir.resolve("sample.zip"); a.publish(zip)
            ZipFile(zip).use { z ->
                assertEquals(ttf.length(),z.getEntry("assets/lensui/font/test.ttf").size)
                val json=z.getInputStream(z.getEntry("assets/lensui/font/test.json")).bufferedReader().use { it.readText() }
                assertContains(json,"lensui:test.ttf"); assertContains(json,"minecraft:default")
            }
        } finally { dir.deleteRecursively() }
    }
}
