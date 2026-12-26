package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import kotlin.test.*

class AnimationEngineTest {
    private fun screen(body: String) = TreeParser.parse(TreeParser.load("""
        {"format":"lensui/v1","initial":"a","pages":{"a":$body}}
    """))
    private fun TreeState.patch(vararg values: Pair<String,Any>) = refresh(Dataset.read(mapOf(*values)))
    private fun TreeState.layer(id: String) = layout.layers.single { it.node.id==id }

    @Test fun nestedFlexReflowsByIdWithoutDoubleTranslationOrRestart() {
        val s = TreeState(screen("""
            {"id":"outer","type":"flex","layoutTransition":{"ticks":4,"easing":"linear"},"children":[
             {"id":"extra","type":"panel","w":80,"visible":"${'$'}{open}"},
             {"id":"inner","type":"stack","grow":1,"children":[
              {"id":"icon","type":"item","src":"STONE","w":20,"h":20,"x":12},
              {"id":"btn","type":"button","action":"emit:buy","text":"click","y":25,"w":60,"h":20}]},
             {"id":"last","type":"panel","w":30}]}
        """))
        s.patch("open" to true)
        repeat(2) { s.advance() }
        assertEquals(40, s.layer("inner").box.x)
        assertEquals(52, s.layer("icon").box.x)
        assertEquals(20, s.layer("icon").box.w)
        assertNull(s.layout.hit(49.0,30.0))
        s.patch("counter" to 3)
        s.advance()
        assertEquals(72,s.layer("icon").box.x)
        s.advance()
        assertEquals("btn",s.layout.hit(100.0,30.0)?.node?.id)
        assertFalse(s.advance())
    }

    @Test fun reordersAndRetiresOnlyVisibleRows() {
        val s=TreeState(screen("""
            {"id":"list","type":"scroll","items":"rows","rowHeight":20,"w":90,"h":80,
             "layoutTransition":{"ticks":4,"easing":"linear"},
             "template":{"id":"row","type":"button","text":"${'$'}{item.id}","action":"emit:pick",
                 "leave":{"ticks":3,"preset":"slide-left"}}}
        """))
        val data=List(10000) { mapOf("id" to "row$it") }
        s.patch("rows" to data)
        val keys=s.layout.layers.map { it.node }
        val first=keys.first { it.itemId=="row0" }.id
        val second=keys.first { it.itemId=="row1" }.id
        s.patch("rows" to data.drop(1))
        assertNull(s.layout.node(first))
        assertTrue(s.layer(first).retired)
        assertEquals(20,s.layer(second).box.y)
        s.advance()
        assertEquals(15,s.layer(second).box.y)
        assertEquals("list",s.layout.hit(15.0,5.0)?.node?.id) // viewport only, no row action
        repeat(3) {s.advance()}
        assertEquals("row1",s.layout.hit(15.0,5.0)?.node?.itemId)
        assertTrue(s.layout.layers.size<=5)
        s.pointer.absolute(-21f,-11f)
        s.scroll(1)
        assertEquals(20,s.offset("list"))
        assertFalse(s.advance())
    }

    @Test fun sharedElementsAndContentHaveIndependentTracks() {
        val s=TreeState(screen("""
            {"id":"root","type":"stack","layoutTransition":{"ticks":4,"easing":"linear"},
            "children":[
             {"id":"tab1","type":"panel","sharedKey":"underline","w":30,"h":4,"visible":"!${'$'}{right}"},
             {"id":"tab2","type":"panel","sharedKey":"underline","w":30,"h":4,"x":100,"visible":"${'$'}{right}"},
             {"id":"text","type":"text","text":"${'$'}{caption}","contentTransition":{"ticks":2,"fromAlpha":0.6}},
             {"id":"fixed","type":"item","src":"${'$'}{material}","w":20,"h":20,"contentTransition":{"ticks":2,"preset":"scale"}}]}
        """))
        s.patch("caption" to "A","material" to "PAPER")
        repeat(4) { s.advance() }
        val paint=s.layer("tab1").paintKey
        s.patch("right" to true,"caption" to "B","material" to "DIAMOND")
        assertEquals(paint,s.layer("tab2").paintKey)
        assertEquals(0,s.layer("tab2").box.x)
        assertEquals("B",s.layer("text").node.text)
        assertEquals(.6,s.layer("text").alpha)
        assertTrue(s.layer("fixed").bounds.w<20)
        repeat(2) { s.advance() }
        assertEquals(50,s.layer("tab2").box.x)
        assertEquals(1.0,s.layer("text").alpha)
        s.patch("caption" to "B","material" to "DIAMOND")
        repeat(2) { s.advance() }
        assertEquals(100,s.layer("tab2").box.x)
        assertFalse(s.advance())
    }

    @Test fun stateAndTooltipReturnToIdle() {
        val colors=StateColors()
        val spec=Transition(2,"linear")
        assertEquals(0,colors.sample("b",0,spec))
        assertEquals(0x808080,colors.sample("b",0xffffff,spec))
        assertTrue(colors.tick())
        assertEquals(0x404040,colors.sample("b",0,spec))
        assertTrue(colors.tick())
        assertEquals(0,colors.sample("b",0,spec))
        assertFalse(colors.tick())
        val fade=TooltipFade()
        fade.target(true,spec)
        assertEquals(.5,fade.alpha)
        fade.advance()
        assertEquals(1.0,fade.alpha)
        fade.target(false,spec)
        assertEquals(.5,fade.alpha)
        fade.advance()
        assertEquals(0.0,fade.alpha)
        assertFalse(fade.advance())
    }

    @Test fun changingGridOrderReusesIdentitiesWhileChildCanOptOut() {
        val s=TreeState(screen("""
          {"id":"grid","type":"grid","columns":2,"rows":2,"w":100,"h":80,"items":"rows",
           "layoutTransition":{"ticks":4,"easing":"linear"},"template":{"id":"tile","type":"panel",
           "action":"emit:buy","children":[{"id":"name","type":"text","text":"${'$'}{item.id}"}]}}
        """))
        fun rows(vararg ids:String) = ids.map { mapOf("id" to it) }
        s.patch("rows" to rows("a","b","c","d"))
        s.patch("rows" to rows("d","b","c","a"))
        repeat(2) {s.advance()}
        val name = s.layout.layers.first { it.node.itemId=="a" && it.node.type==Kind.TEXT }
        assertEquals(25,name.box.x)
        assertEquals(20,name.box.y)
        assertNull(s.layout.hit(32.0,25.0)?.node?.action)
        repeat(2) {s.advance()}
        assertEquals("d",s.layout.hit(20.0,10.0)?.node?.itemId)
        val override=TreeState(screen("""
          {"id":"root","type":"flex","layoutTransition":{"ticks":4},"children":[
           {"id":"space","type":"stack","w":40,"visible":"${'$'}{open}"},
           {"id":"now","type":"panel","layoutTransition":false,"w":60}]}
        """))
        override.patch("open" to true)
        assertEquals(40,override.layer("now").box.x)
        assertFalse(override.advance())
    }

    @Test fun revealUsesClipAndStopsOnNavigation() {
        val s=TreeState(TreeParser.parse(TreeParser.load("""
         {"format":"lensui/v1","initial":"one","pages":{
          "one":{"id":"root","type":"stack","children":[
            {"id":"slot","type":"panel","w":100,"h":60,"visible":"${'$'}{open}",
             "enter":{"preset":"expand","ticks":4,"easing":"linear"},
             "leave":{"preset":"collapse","ticks":4,"easing":"linear"},
             "children":[{"id":"model","type":"item","src":"STONE","w":60,"h":60}]}]},
          "two":{"id":"other","type":"stack"}}}
        """)))
        s.patch("open" to true)
        repeat(2){ s.advance() }
        assertEquals(30,s.layer("model").box.h)
        assertEquals(60.0,s.layer("model").bounds.h)
        s.patch("open" to false)
        s.advance()
        assertEquals(15,s.layer("model").box.h)
        assertNull(s.layout.node("model"))
        assertTrue(s.navigate("page","two"))
        assertEquals(listOf("other"),s.layout.layers.map { it.node.id })
        assertFalse(s.advance())
    }

    @Test fun invalidSettingsAreRejected() {
        for (field in listOf(""""drawerTicks":4""",""""layoutTransition":{"ticks":0}""",
            """"leave":{"preset":"unknown"}""",""""enter":{"distance":-1}""",
            """"contentTransition":{"fromAlpha":2}""",""""stateTransition":{"easing":"spring"}""")) {
            assertFails { screen("""{"id":"page","type":"flex",$field}""") }
        }
    }
}
