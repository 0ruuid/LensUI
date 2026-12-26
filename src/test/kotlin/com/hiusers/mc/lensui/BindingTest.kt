package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.assets.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class BindingTest {
    private fun model() = TreeParser.parse(TreeParser.load(File("src/test/fixtures/screens/catalog.json")))
    private fun TreeState.hit(id:String): Effect? {
        val b=layout.layers.first { it.node.id==id }.box
        pointer.absolute(((b.cx-240)/10).toFloat(), ((b.cy-135)/10).toFloat())
        assertEquals(id, focus()?.node?.id)
        return click()
    }
    @Test fun galleryNoSpecialCode() {
        val s=TreeState(model()); repeat(8){s.advance()}
        fun preview() = s.layout.layers.single { it.node.id=="preview-item" }.node.src
        assertEquals("IRON_SWORD", preview())
        assertNull(s.hit("confirm")); s.hit("next")
        assertEquals("CROSSBOW",preview())
        val card=s.layout.layers.first { it.node.action=="select" }.node
        assertEquals("crossbow",card.itemId)
        s.hit(card.id); assertEquals("crossbow",s.bindings.selectedId)
        s.hit("search"); s.change("钻石")
        assertEquals(3,s.layout.layers.count { it.node.type==Kind.ITEM && it.node.itemId!=null })
        s.finish(false); assertEquals("crossbow",s.bindings.selectedId)
        assertEquals("crossbow",assertIs<Effect.Emit>(s.hit("confirm")).itemId)
        s.hit("search"); s.change("diamond"); s.finish(true)
        assertNull(s.bindings.selectedId); assertNull(s.hit("confirm")); s.hit("clear")
        assertEquals(5,s.layout.layers.count { it.node.type==Kind.ITEM && it.node.itemId!=null })
        assertNull(s.hit("leave")); repeat(4) {s.advance()}; assertTrue(s.finished)
    }
    @Test fun virtualizedTenThousandAndLiveUpdates() {
        val screen=TreeParser.parse(TreeParser.load("""
{
  "format": "lensui/v1",
  "initial": "a",
  "pages": {
    "a": {
      "id": "root",
      "type": "stack",
      "children": [
        {
          "id": "balance",
          "type": "text",
          "w": "50%",
          "h": 30,
          "text": "${'$'}{coins}"
        },
        {
          "id": "rows",
          "type": "scroll",
          "items": "products",
          "y": 30,
          "h": 100,
          "rowHeight": 20,
          "sort": "price",
          "descending": true,
          "template": {
            "id": "row",
            "type": "button",
            "text": "${'$'}{item.name}",
            "action": "emit:buy"
          }
        }
      ]
    }
  }
}
"""))
        val rows=List(10000) { mapOf("id" to "k$it", "price" to it, "name" to "name$it") }
        val s=TreeState(screen); s.refresh(Dataset.read(mapOf("products" to rows, "coins" to 25)))
        val first=s.layout.layers.filter { it.node.itemId!=null }
        assertEquals(5,first.size); assertEquals("name9999",first[0].node.text)
        assertEquals("k9999",assertIs<Effect.Emit>(s.hit(first[0].node.id)).itemId)
        s.scroll(1); assertEquals(20,s.offset("rows")); assertEquals(5,s.layout.layers.count { it.node.itemId!=null })
        s.refresh(Dataset.read(mapOf("coins" to 999)))
        val balance=s.layout.layers.first { it.node.id=="balance" }
        assertEquals(240,balance.box.w); assertEquals("999",balance.node.text); assertEquals(20,s.offset("rows"))
        s.refresh(Dataset.read(mapOf("products" to rows.take(2))))
        assertNull(s.selected); assertEquals(0,s.offset("rows"));assertEquals(2,s.layout.layers.count { it.node.itemId!=null })
    }
    @Test fun invalidOrRecursiveBindings() {
        val input=File("src/test/fixtures/screens/catalog.json").readText()
        for ((a,b) in listOf(
            "\"id\": \"bow\"" to "\"id\": \"shield\"",
            "\"use\": \"card\"" to "\"use\": \"missing\"",
            "\"@tile\"" to "\"@absent\"",
            "\"filter\": \"search\"" to "\"filter\": \"missing\"",
            "\"rows\": 5" to "\"rows\": 33")) {
            assertContains(input,a)
            assertFails { TreeParser.parse(TreeParser.load(input.replace(a,b))) }
        }
        assertFails { Dataset.read(mapOf("items" to listOf(mapOf("name" to "missing")))) }
        assertFails { Dataset.read(mapOf("x" to "bad\nline")) }
    }
    @Test fun dataAndPlaceholdersAreNotCode() {
        var calls=0
        val screen=model()
        val b=Bindings(screen,"Alex",Dataset.read(mapOf("x" to "\${papi.evil}"))) { calls++; "42" }
        assertEquals("\${papi.evil}",b.expand("\${x}")); assertEquals(0,calls)
        repeat(3){ assertEquals("Alex / 42",b.expand("\${player} / \${papi.score}")) }
        assertEquals(1,calls); b.refresh(); b.expand("\${papi.score}");assertEquals(2,calls)
        assertEquals("iii",fitLabel("iii",6)); assertEquals("",fitLabel("WWW",6))
    }
    @Test fun isolatedFontsAndCachedTiles() {
        val dir=Files.createTempDirectory("lens-art").toFile()
        try {
            val cache=ArtCache()
            val png=File("src/test/fixtures/art/compass.png")
            png.copyTo(dir.resolve("shop.hero.png"))
            val a=Art(dir,cache); val glyph=a.sprites.getValue("shop:hero").pieces.single()
            assertEquals("lensui:ui/shop/hero",glyph.font)
            assertEquals(0,Art(dir,cache).compiled)
            png.copyTo(dir.resolve("aaa.png"))
            val b=Art(dir,cache);assertEquals(1,b.compiled);assertEquals(glyph,b.sprites.getValue("shop:hero").pieces.single())
            val im=java.awt.image.BufferedImage(481,270,2)
            javax.imageio.ImageIO.write(im,"png",dir.resolve("big.png"))
            val slices=Art(dir,cache).sprites.getValue("big").slices(Rect(0.0,0.0,480.0,270.0),1.0)
            assertEquals(6,slices.size);assertEquals(129600.0,slices.sumOf { it.first.w*it.first.h },0.001)
        } finally { dir.deleteRecursively() }
    }

    @Test fun skillPresetsAndDynamicProgress() {
        val screen=TreeParser.parse(TreeParser.load(File(".agents/skills/lensui-design/assets/patterns.json")))
        val state=TreeState(screen)
        fun node(id:String)=state.layout.layers.first { it.node.id==id }.node
        assertEquals(65,node("meter").value)
        assertFalse(node("go").enabled)
        assertEquals(0xffe4a1,node("go").styles["hover"])
        assertEquals(3,state.layout.layers.count { it.node.type==Kind.ITEM })
        state.refresh(Dataset.read(mapOf("progress" to 135)))
        assertEquals(100,node("meter").value)
        state.hit(state.layout.layers.first { it.node.action=="select" }.node.id)
        assertTrue(node("go").enabled)
        assertEquals("beach",assertIs<Effect.Emit>(state.hit("go")).itemId)
        state.hit("tabs-list"); assertEquals("history",state.page)
        state.hit("tabtwo-grid"); assertEquals("explore",state.page)
    }

    @Test fun oneHundredIndependentModelsSettleWithoutIdleLayoutWork() {
        val tree=model()
        val sessions=List(100) { index -> TreeState(tree,Bindings(tree,"P$index")) }
        for ((index,state) in sessions.withIndex()) {
            repeat(10) { state.advance() }
            if(index%2==0) state.hit("next")
            repeat(8) { state.advance() }
            val count=state.layoutCount
            repeat(200) { assertFalse(state.advance()) }
            assertEquals(count,state.layoutCount)
        }
        for ((index,state) in sessions.withIndex()) {
            fun caption(id:String)=state.layout.layers.first { it.node.id==id }.node.text
            assertEquals("P$index",caption("user"))
            assertEquals(if(index%2==0) "2/4" else "1/4",caption("page"))
        }
    }

    @Test fun animatedOpacityAndLoop() {
        val screen=TreeParser.parse(TreeParser.load("""
{
  "format": "lensui/v1",
  "initial": "a",
  "pages": {
    "a": {
      "id": "root",
      "type": "stack",
      "children": [
        {
          "id": "beacon",
          "type": "panel",
          "loop": true,
          "keyframes": [
            {
              "tick": 0,
              "alpha": 0.2
            },
            {
              "tick": 4,
              "alpha": 1
            }
          ]
        }
      ]
    }
  }
}
"""))
        val s=TreeState(screen)
        repeat(2) { s.advance() }
        assertEquals(0.6,s.layout.layers.last().alpha,0.00001)
        repeat(2) { s.advance() }
        assertEquals(0.2,s.layout.layers.last().alpha,0.00001)
    }
}
