package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.assets.UiPackages
import com.hiusers.mc.lensui.core.*
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class ComponentLibraryTest {
    private fun parse(defs: String, children: String) = TreeParser.parse(TreeParser.load("""
        {"format":"lensui/v1","initial":"main","components":{$defs},
         "pages":{"main":{"id":"root","type":"stack","children":[$children]}}}
    """.replace('@','$')))

    private val badge = """
        "badge":{"props":{"title":{"type":"string","required":true},"tint":{"type":"color","default":"#123456"}},
          "root":{"type":"text","text":"@{props.title}","color":"@{props.tint}"}}
    """

    @Test fun nestedPropsPreserveBindingsAndSlotScope() {
        val screen = parse("""$badge,
            "frame":{"props":{"label":{"type":"string","required":true}},
               "slots":{"default":{},"end":{}},
               "root":{"type":"stack","children":[
                 {"id":"label","use":"badge","props":{"title":"@{props.label}"}},
                 {"type":"slot"},{"type":"slot","name":"end","children":[{"id":"dot","type":"text","text":"."}]}
               ]}}""","""
            {"id":"one","use":"frame","props":{"label":"@{name}"},"children":[{"id":"info","type":"text","text":"a"}]},
            {"id":"two","use":"frame","props":{"label":"B"},"slots":{"end":[{"id":"info","type":"text","text":"b"}]}}
        """)
        val state = TreeState(screen)
        val layout = state.layout
        state.markPresented()
        state.refresh(Dataset.read(mapOf("name" to "A")))
        assertSame(layout,state.layout)
        assertEquals("A",layout.node("one-label")!!.text)
        assertEquals(0x123456,layout.node("one-label")!!.color)
        assertEquals("B",layout.node("two-label")!!.text)
        assertEquals("a",layout.node("one-info")!!.text)
        assertEquals("b",layout.node("two-info")!!.text)
        assertNotNull(layout.node("one-dot"))
        assertNull(layout.node("two-dot"))
        assertEquals(1,layout.damage.indices.size)
    }

    @Test fun referencesAreLocalButBusinessActionsStayPublic() {
        val screen = parse("""
            "search":{"root":{"type":"stack","children":[
              {"id":"q","type":"input","w":80,"h":20},
              {"id":"clear","type":"button","text":"Clear","action":"clear:q","enabled":"@{input.q.active}"},
              {"id":"msg","type":"tooltip","text":"Search","target":"q"},
              {"id":"run","type":"button","text":"@{field.q}","action":"emit:q"}
            ]}}""","""{"id":"a","use":"search"},{"id":"b","use":"search"}""")
        val nodes = screen.nodes.associateBy { it.id }
        for (id in listOf("a","b")) {
            assertEquals("clear:$id-q",nodes.getValue("$id-clear").action)
            assertEquals("\${input.$id-q.active}",nodes.getValue("$id-clear").enabledWhen)
            assertEquals("\${field.$id-q}",nodes.getValue("$id-run").text)
            assertEquals("emit:q",nodes.getValue("$id-run").action)
            assertEquals("$id-q",nodes.getValue("$id-msg").target)
        }
    }

    @Test fun rejectsBadContractsAndCycles() {
        for (props in listOf("""{}""","""{"title":12}""","""{"title":"T","x":1}""","""{"title":"T","tint":"red"}""")) {
            assertFails { parse(badge,"""{"id":"b","use":"badge","props":$props}""") }
        }
        assertFails { parse(badge,"""{"id":"b","use":"badge","props":{"title":"ok"},"slots":{"unknown":[]}}""") }
        assertFails { parse("""
            "x":{"slots":{"body":{}},"root":{"type":"stack"}}
        ""","""{"id":"x","use":"x"}""") }
        val loop = assertFails { parse("""
            "a":{"root":{"use":"b"}},"b":{"root":{"use":"a"}}
        ""","""{"id":"x","use":"a"}""") }
        assertContains(loop.message.orEmpty(),"a -> b -> a")
        assertFails { parse("""
            "x":{"props":{"name":{"type":"string"}},"root":{"type":"button","text":"X","action":"emit:@{props.name}"}}
        ""","""{"id":"x","use":"x","props":{"name":"run"}}""") }
    }

    private fun File.put(path: String, body: String) {
        resolve(path).apply { parentFile.mkdirs(); writeText(body.trimIndent()) }
    }

    @Test fun assetOriginAndReloadFromAcceptedBytes() {
        val root = createTempDirectory("lens-library-").toFile()
        try {
            root.put("base/manifest.json","""{"format":"lensui/pack-v1","id":"base","version":"1"}""")
            root.put("base/assets/star.png","bitmap")
            fun define(text: String) = root.put("base/components/panel.json","""
                {"slots":{"default":{}},"root":{"type":"stack","children":[
                  {"id":"image","type":"image","src":"star"},
                  {"id":"title","type":"text","text":"$text"},{"type":"slot"}]}}
            """)
            define("One")
            root.put("app/manifest.json","""{"format":"lensui/pack-v1","id":"app","version":"1","dependencies":{"base":"1"}}""")
            root.put("app/assets/star.png","bitmap")
            root.put("app/screens/view.json","""
                {"format":"lensui/v1","initial":"main","pages":{"main":{"id":"pane","use":"base:panel",
                  "children":[{"id":"own","type":"image","src":"star"}]}}}
            """)
            val original = UiPackages.read(root)
            fun tree(packs: Map<String,com.hiusers.mc.lensui.assets.UiPackage>) =
                packs.getValue("app").trees.getValue("app:view").nodes.associateBy { it.id }
            assertTrue(original.getValue("base").screens.isEmpty())
            assertEquals("base:star",tree(original).getValue("pane-image").src)
            assertEquals("app:star",tree(original).getValue("pane-own").src)
            root.put("app/screens/view.json","not committed")
            define("Two")
            val next = UiPackages.read(root, original, "base")
            assertEquals("One",tree(original).getValue("pane-title").text)
            assertEquals("Two",tree(next).getValue("pane-title").text)
            root.resolve("base/components/panel.json").delete()
            assertFails { UiPackages.read(root,next,"base") }
            assertEquals("Two",tree(next).getValue("pane-title").text)
        } finally { root.deleteRecursively() }
    }

    @Test fun componentAsVirtualTemplateAndModalContent() {
        val doc = """
          {"format":"lensui/v1","initial":"main","components":{$badge,
           "box":{"root":{"type":"panel","w":100,"h":70,"children":[
              {"id":"msg","use":"badge","props":{"title":"@{title}"}}]}}},
           "modals":{"confirm":{"content":{"id":"panel","use":"box"}}},
           "data":{"rows":[{"id":"a","name":"First"}]},
           "pages":{"main":{"id":"root","type":"stack","children":[
             {"id":"list","type":"scroll","w":100,"h":40,"items":"rows","rowHeight":20,
              "template":{"id":"card","use":"badge","props":{"title":"@{item.name}","tint":"@{tint}"}}}
           ]}}}
        """
        val tree = TreeParser.parse(TreeParser.load(doc.replace('@','$')))
        val state = TreeState(tree)
        state.markPresented()
        val layout = state.layout
        state.refresh(Dataset.read(mapOf("tint" to "#123abc")))
        assertSame(layout,state.layout)
        assertEquals(0x123abc,layout.node("list/a/list-card")!!.color)
        assertEquals("First",layout.node("list/a/list-card")!!.text)
        val modal = TreeState(tree.overlays.getValue("confirm").screen)
        modal.refresh(Dataset.read(mapOf("title" to "Confirm")))
        repeat(tree.overlays.getValue("confirm").screen.transition.duration) { modal.advance() }
        assertEquals("Confirm",modal.layout.node("panel-msg")!!.text)
    }

    @Test fun installedExampleIsDiscoverableButNeverBecomesAScreen() {
        val packs = File(".agents/skills/lensui-design/assets/library")
        val tools = UiPackages.readForTool(packs.resolve("journal"),packs)
        assertEquals(setOf("stat"),tools.getValue("common-ui").examples.keys)
        val runtime = UiPackages.read(packs)
        assertTrue(runtime.getValue("common-ui").examples.isEmpty())
        assertTrue(runtime.getValue("common-ui").trees.isEmpty())
        val state = TreeState(runtime.getValue("journal").trees.getValue("journal:main"))
        state.markPresented()
        state.refresh(Dataset.read(mapOf("travel" to 79)))
        assertEquals(1L,state.layoutCount)
        assertEquals(79,state.layout.node("travel-bar")!!.value)
        assertEquals(34,state.layout.node("mining-bar")!!.value)
        assertEquals(setOf("travel-caption","travel-bar"),state.layout.damage.indices.map { state.layout.layers[it].node.id }.toSet())
    }
}
