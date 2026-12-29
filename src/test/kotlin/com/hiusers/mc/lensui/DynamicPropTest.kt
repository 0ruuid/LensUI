package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.assets.UiPackages
import com.hiusers.mc.lensui.core.*
import java.io.File
import kotlin.test.*

class DynamicPropTest {
    private fun model() = TreeParser.parse(TreeParser.load("""
        {"format":"lensui/v1","initial":"a","components":{
          "status":{"props":{"amount":{"type":"number","default":7},
            "available":{"type":"boolean","required":true},"item":{"type":"item","default":"STONE"}},
            "root":{"type":"panel","children":[
              {"id":"label","type":"text","text":"HP @{props.amount}"},
              {"id":"button","type":"button","text":"Go","action":"emit:use","enabled":"@{props.available}"},
              {"id":"icon","type":"item","src":"@{props.item}"}]}}},
         "pages":{"a":{"type":"stack","id":"page","children":[
           {"id":"one","use":"status","props":{"amount":"@{hp}","available":"@{enabled}","item":"@{icon}"}},
           {"id":"list","type":"scroll","w":40,"h":20,"items":"rows",
            "template":{"id":"card","use":"status","props":{"amount":"@{item.hp}","available":"@{item.ready}","item":"@{item.icon}"}}}
         ]}}}
    """.replace('@','$')))

    @Test fun invalidValuesFallBackAndRecoverWithoutChangingTheDataset() {
        val s = TreeState(model())
        val original = s.layout
        s.refresh(Dataset.read(mapOf("hp" to "NaN","enabled" to "maybe","icon" to "not an item")))
        assertEquals("HP 7",s.layout.node("one-label")!!.text)
        assertEquals("NaN",s.bindings.dataset.fields["hp"])
        assertFalse(s.layout.node("one-button")!!.enabled)
        assertEquals("STONE",s.layout.node("one-icon")!!.src)
        assertTrue(s.bindings.propFallbacks > 0)
        s.refresh(Dataset.read(mapOf("hp" to 12, "enabled" to true, "icon" to "DIAMOND")))
        assertSame(original,s.layout)
        assertEquals("HP 12",s.layout.node("one-label")!!.text)
        assertTrue(s.layout.node("one-button")!!.enabled)
        assertEquals("DIAMOND",s.layout.node("one-icon")!!.src)
    }

    @Test fun rowEditsKeepContractsInsideVirtualTemplates() {
        val s = TreeState(model())
        s.refresh(Dataset.read(mapOf("rows" to listOf(mapOf("id" to "a","hp" to 90,"ready" to true,"icon" to "BOW")))))
        val initial = s.layoutCount
        fun text() = s.layout.layers.first { it.node.itemId == "a" && it.node.type == Kind.TEXT }.node.text
        assertEquals("HP 90",text())
        s.applyUpdates(null,emptySet(),listOf(RowEdit("rows",RowOp.PATCH,listOf(mapOf("id" to "a","hp" to "1e999")))))
        assertEquals(initial,s.layoutCount)
        assertEquals("HP 7",text())
    }

    @Test fun crossPackageContractsSurviveLinkingAndFrozenSnapshots() {
        val pack = UiPackages.read(File(".agents/skills/lensui-design/assets/library")).getValue("journal")
        for (screen in listOf(pack.trees.getValue("journal:main"),TreeParser.parse(pack.screens.getValue("journal:main")))) {
            val s = TreeState(screen)
            s.refresh(Dataset.read(mapOf("travel" to "oops")))
            assertEquals("探索  0%",s.layout.node("travel-caption")!!.text)
            assertEquals(0,s.layout.node("travel-bar")!!.value)
            assertEquals(34,s.layout.node("mining-bar")!!.value)
        }
    }
}
