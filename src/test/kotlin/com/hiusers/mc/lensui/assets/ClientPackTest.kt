package com.hiusers.mc.lensui.assets

import com.google.gson.JsonParser
import com.hiusers.mc.lensui.official.OfficialPacks
import com.hiusers.mc.lensui.platform.MinecraftTarget
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import kotlin.test.*

class ClientPackTest {
    @Test fun oneArchiveUsesOnlyTheMatchingShaderLayer() {
        val root = Files.createTempDirectory("lensui-clients").toFile()
        try {
            val packs = root.resolve("packs").apply { mkdirs() }
            for (id in OfficialPacks.ids) File(System.getProperty("lens.$id")).copyTo(packs.resolve("$id.zip"))
            val loader = ScreenLoader(root, requireNotNull(javaClass.getResource("/$BASE_PACK_FILE")))
            val first = loader.prepare().use { it.commit { true } }
            val targets = MinecraftTarget.values()
            assertEquals(targets.toSet(), first.scenes.keys)
            val archive = root.resolve(PACK_FILE)
            ZipFile(archive).use { zip ->
                val names = zip.entries().asSequence().map { it.name }.toSet()
                val core = "assets/minecraft/shaders/core/"
                // 1.21.2 changed how position_tex resolves its program. Never inherit
                // 1.20.1's unqualified entry point when the newer client requests it.
                for ((prefix,stage) in listOf(
                    "" to "lens_763_position_tex",
                    "lens_768/" to "minecraft:core/position_tex",
                    "lens_769/" to "minecraft:core/position_tex",
                )) {
                    val entry = requireNotNull(zip.getEntry(prefix + core + "position_tex.json"))
                    val json = zip.getInputStream(entry).reader().use { JsonParser.parseReader(it).asJsonObject }
                    assertEquals(stage,json["vertex"].asString)
                    assertEquals(stage,json["fragment"].asString)
                }
                assertTrue("assets/lensui/models/item/pan_handle.json" in names)
                assertTrue("assets/lensui/items/pan_handle.json" in names)
                assertEquals(1, names.count { it.endsWith(".ttf") })
                assertFalse(names.any { it.startsWith("assets/") && "/shaders/" in it &&
                    !it.endsWith(".json") && !it.substringAfterLast('/').startsWith("lens_763_") })
                val meta = JsonParser.parseString(zip.getInputStream(zip.getEntry("pack.mcmeta")).reader().readText()).asJsonObject
                val pack = meta.getAsJsonObject("pack")
                assertEquals(15, pack["pack_format"].asInt)
                assertEquals(listOf(15,104),pack["supported_formats"].asJsonArray.map { it.asInt })
                val entries = meta["overlays"].asJsonObject["entries"].asJsonArray.map { it.asJsonObject }
                assertEquals(targets.size - 1, entries.size)
                for (target in targets) {
                    if (target == MinecraftTarget.V12001) {
                        assertTrue("assets/minecraft/shaders/core/lens_763_rendertype_text.vsh" in names)
                        assertFalse(names.any { it.startsWith("lens_763/") })
                        continue
                    }
                    val entry = entries.single { it["directory"].asString == target.overlay }
                    assertEquals(listOf(target.major,target.major),entry["formats"].asJsonArray.map { it.asInt })
                    for (key in listOf("min_format", "max_format")) {
                        assertEquals(listOf(target.major, target.minor), entry[key].asJsonArray.map { it.asInt })
                    }
                    val prefix = target.overlay + "/"
                    val actual = names.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
                    // Compare the entire effective shader tree to the tested single-target compiler.
                    val isolated = Art(emptyMap()).apply { base(File("pack")); compileShaders(target) }
                    val expected = isolated.baseSnapshot().filterKeys { "/shaders/" in it }
                    assertEquals(expected.keys, actual)
                    for ((path, bytes) in expected) {
                        assertContentEquals(bytes, zip.getInputStream(zip.getEntry(prefix + path)).use { it.readBytes() })
                    }
                    val scene = first.scenes.getValue(target)
                    assertTrue(scene.files.keys.all { it.startsWith("assets/") })
                    assertTrue(scene.files.keys.any { it.endsWith(".ttf") })
                    assertEquals(isolated.shaderContribution(target).hooks, scene.hooks)
                }
            }
            val next = loader.prepare(first, "skills").use { it.commit { true } }
            assertFalse(next.packChanged)
            assertEquals(first.sha1, next.sha1)
            for (target in targets) assertSame(first.scenes[target], next.scenes[target])
            val output = File("build/verification/client/$PACK_FILE")
            archive.copyTo(output, overwrite = true)
        } finally {
            root.deleteRecursively()
        }
    }
}
