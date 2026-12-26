package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.assets.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class ReloadTest {
    private val defaults = File("src/test/fixtures")

    private fun fixture(body: (File, ScreenLoader) -> Unit) {
        val root = Files.createTempDirectory("lens-reload").toFile()
        try {
            defaults.resolve("art").copyRecursively(root.resolve("art"))
            root.resolve("screens").mkdirs()
            defaults.resolve("screens/studio.json").copyTo(root.resolve("screens/studio.json"))
            val base = root.resolve("base.zip")
            Art(root.resolve("art")).apply { base(File("pack")); publish(base) }
            body(root, ScreenLoader(root, base.toURI().toURL()))
            assertFalse(root.listFiles()!!.any { it.name.startsWith("lens-") }, "Staged file leaked")
        } finally { root.deleteRecursively() }
    }

    private fun ScreenLoader.load() = prepare().use { it.commit { true } }

    @Test fun invalidMaterialCannotPublishNewArtwork() = fixture { root, loader ->
        assertTrue(loader.load().packChanged)
        val live = root.resolve(PACK_FILE)
        val original = live.readBytes()
        root.resolve("art/compass.png").copyTo(root.resolve("art/extra.png"))
        loader.prepare().use { pending ->
            assertContentEquals(original, live.readBytes())
            assertFailsWith<IllegalArgumentException> { pending.commit { it != "CLOCK" } }
        }
        assertContentEquals(original, live.readBytes())
        assertTrue(loader.load().packChanged)
        assertFalse(original.contentEquals(live.readBytes()))
        assertFalse(loader.load().packChanged)
    }

    @Test fun cancelAndInvalidJsonKeepPublishedBundle() = fixture { root, loader ->
        val live = loader.load()
        val zip = root.resolve(PACK_FILE)
        val before = zip.readBytes()
        root.resolve("art/compass.png").copyTo(root.resolve("art/new.png"))
        loader.prepare().close()
        root.resolve("screens/studio.json").writeText("format: lensui/v1\ninitial: missing")
        assertFails { loader.load() }
        assertContentEquals(before, zip.readBytes())
        assertEquals("camp", live.screens.getValue("studio").initial)
        assertNull(live.art.sprites["new"])
    }

    @Test fun legacyFormatRejectedWithoutOverwrite() = fixture { root, loader ->
        val legacy = root.resolve("screens/legacy.json")
        legacy.writeText("title: first")
        assertFailsWith<IllegalArgumentException> { loader.load() }
        assertEquals("title: first",legacy.readText())
        legacy.delete()
        root.resolve("screen.json").writeText("ignored old root screen")
        assertEquals(setOf("studio"),loader.load().screens.keys)
    }
}
