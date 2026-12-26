package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.authoring.LensPreview
import com.hiusers.mc.lensui.assets.*
import com.hiusers.mc.lensui.core.*
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.*

class PreviewTest {
    private val folder = File("src/test/fixtures/art")
    private val preview = LensPreview(Art(folder), folder)

    @Test fun detectsOverlapClippingAndOverflow(@TempDir dir: File) {
        val tree = TreeParser.parse(TreeParser.load("""{
          "format":"lensui/v1","initial":"main","pages":{"main":{"id":"body","type":"stack","children":[
            {"type":"button","id":"one","x":441,"w":30,"h":20,"text":"Very very long label","action":"close"},
            {"type":"button","id":"two","x":460,"w":30,"h":20,"text":"OK","action":"close"},
            {"type":"text","id":"raw","y":45,"h":16,"text":"<script>bad()</script>"},
            {"type":"button","id":"hidden","visible":false,"text":"NO","action":"close"}
          ]}}}
        """))
        val out = dir.resolve("preview.html")
        assertEquals(3, preview.write(tree, out))
        val html = out.readText()
        assertContains(html,"main / one ↔ two")
        assertContains(html,"&lt;script&gt;")
        assertFalse("<script>" in html || "title=\"hidden\"" in html)
    }

    @Test fun bothTemplatesRenderWithoutWarnings(@TempDir dir: File) {
        for (id in listOf("hub", "folio")) {
            val tree = TreeParser.parse(TreeParser.load(File("src/test/fixtures/screens/$id.json")))
            val out = dir.resolve("$id.html")
            assertEquals(0, preview.write(tree, out))
            val html = out.readText()
            for (page in tree.pages.keys) assertContains(html, "<h2>$page</h2>")
            assertContains(html, "物资集市")
            if (id == "hub") assertContains(html,"data:image/png;base64,")
            assertFalse("等待商店回应" in html || "https://" in html)
        }
    }
}
