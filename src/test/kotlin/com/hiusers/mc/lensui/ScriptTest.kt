package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import java.io.File
import kotlin.test.*

class ScriptTest {
    private val example = File("src/test/fixtures/screens/kether.json").readText()
    private fun tree(text:String=example) = TreeParser.parse(TreeParser.load(text))

    @Test fun hooksResolveOnceWithBoundedCooldown() {
        val screen=tree()
        val button=screen.nodes.single { it.id=="continue" }
        assertEquals("allowed",button.behavior.condition)
        assertEquals("blocked",button.behavior.denied)
        assertEquals("init",screen.scripts.events["open"])
        assertEquals("lens-set team &field_team\nlens-page review",screen.scripts.sources["proceed"])
        val viewer=Cooldowns()
        assertTrue(viewer.accept(button,2)); assertFalse(viewer.accept(button,7)); assertTrue(viewer.accept(button,8))
        assertTrue(Cooldowns().accept(button,3))
    }

    @Test fun brokenReferencesAndOtherScriptFormatsRejected() {
        for ((from,to) in listOf(
            "kether:leave" to "javascript:leave", "kether:notify" to "kether:missing",
            "\"condition\":\"allowed\"" to "\"condition\":\"unknown\"", "\"cooldown\":6" to "\"cooldown\":-3",
            "\"change\":\"sync\"" to "\"submit\":\"sync\"", "\"open\":\"init\"" to "\"open\":\"nope\"",
            "lens-set summary &value" to "lens-set summary \${field.team}",
            "\"lens-close\"" to "{\"type\":\"js\",\"code\":\"echo\"}",
            "\"lens-close\"" to "[\"lens-close\",false]")) {
            assertContains(example,from)
            assertFails { tree(example.replaceFirst(from,to)) }
        }
    }

    @Test fun untrustedInputNeverBecomesSourceOrReservedVariable() {
        val screen=tree()
        val raw="&viewer } lens-close {"
        val bindings=Bindings(screen,"Alex",Dataset.read(mapOf("event" to "spoof", "screen" to "spoof")))
        bindings.values["team"]=raw
        val variables=bindings.variables(screen.nodes.single { it.id=="team" },"submit")
        assertEquals(raw,variables["value"]); assertEquals(raw,variables["field_team"])
        assertEquals("submit",variables["event"]); assertEquals("spoof",variables["data_event"])
        assertEquals("lens-set summary &value",screen.scripts.sources["rename"])
        bindings.values["team"]="changed"
        assertEquals(raw,variables["field_team"])
    }

    @Test fun rowContextFollowsTheClickedRowAndSelection() {
        val state=TreeState(tree(File("src/test/fixtures/screens/catalog.json").readText()))
        val row=state.layout.layers.first { it.node.action=="select" }
        val click=state.bindings.variables(row.node,"click")
        assertEquals("iron_sword",click["itemId"]); assertEquals("铁剑",click["item_name"])
        state.pointer.absolute(((row.box.cx-240)/10).toFloat(),((row.box.cy-135)/10).toFloat())
        state.click()
        assertEquals("iron_sword", state.bindings.variables(null,"page")["selectedId"])
    }

    @Test fun builtInAndScriptedNavigationSharePageState() {
        val state=TreeState(tree()); state.values["team"]="North"
        state.switchTo("review")
        assertEquals("North", state.values["team"])
        assertFails { state.switchTo("no-such-page") }
        assertEquals("review",state.page)
        val button=state.layout.layers.single { it.node.id=="depart" }.box
        state.pointer.absolute(((button.cx-240)/10).toFloat(),((button.cy-135)/10).toFloat())
        assertEquals(Effect.Script("notify"),state.click())
    }
}
