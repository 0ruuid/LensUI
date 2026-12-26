package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.assets.*
import com.hiusers.mc.lensui.core.Kind
import com.hiusers.mc.lensui.platform.MinecraftTarget
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipFile
import kotlin.test.*

class PackageIntegrationTest {
    private val artwork = File("src/test/fixtures/art/compass.png")

    private fun screen(text: String, content: String = """{"type":"text","id":"caption","text":"$text"}""") = """
        {"format":"lensui/v1","initial":"home","pages":{"home":{"id":"root","type":"stack",
        "w":120,"h":80,"children":[$content]}}}
    """.trimIndent()

    private fun fixture(body: (File, File) -> Unit) {
        val temp = Files.createTempDirectory("lens-pack-integration").toFile()
        try {
            val root = temp.resolve("plugins/LensUI")
            root.resolve("art").mkdirs()
            root.resolve("screens").mkdir()
            root.resolve("packs").mkdir()
            root.resolve("screens/legacy.json").writeText(screen("legacy"))
            root.resolve("screens/extra.json").writeText(screen("legacy extra"))
            artwork.copyTo(root.resolve("art/compass.png"))
            val base = temp.resolve("base.zip")
            Art(emptyMap()).apply { base(File("pack")); publish(base) }
            body(root, base)
            assertFalse(root.listFiles().orEmpty().any { it.name.startsWith("lens-") }, "Staged archive leaked")
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun packageFolder(root: File, id: String, vararg dependencies: String): File {
        val pack = root.resolve("packs/$id")
        pack.resolve("screens").mkdirs()
        val requires = dependencies.joinToString(",") { "\"$it\":\"1.0\"" }
        pack.resolve("manifest.json").writeText(
            """{"format":"lensui/pack-v1","id":"$id","version":"1.0","dependencies":{$requires}}"""
        )
        pack.resolve("screens/home.json").writeText(screen(id))
        return pack
    }

    private fun ScreenLoader.load(previous: ScreenBundle? = null, target: String? = null) =
        prepare(previous, target).use { it.commit { true } }

    private fun ScreenBundle.caption(id: String) = screens.getValue(id).nodes.single { it.id == "caption" }.text

    @Test fun harborLoadsFromDirectoryAndExportRoundTripsThePublishedSnapshot() = fixture { root, base ->
        val folder = root.resolve("packs/harbor")
        assertTrue(File("src/test/fixtures/packs/harbor").copyRecursively(folder))
        val loader = ScreenLoader(root, base.toURI().toURL())
        val bundle = loader.prepare().use { candidate ->
            candidate.commit(validateScripts = { screens ->
                val scripts = screens.getValue("harbor:home").scripts.sources
                assertEquals(setOf("write-note", "cancel-note", "light-signal"), scripts.keys)
                assertContains(scripts.getValue("write-note"), "lens-set note &value")
            }, isItem = { true })
        }
        assertEquals(setOf("legacy", "extra", "harbor:home"), bundle.screens.keys)
        val harbor = bundle.screens.getValue("harbor:home")
        assertEquals("log", harbor.initial)
        assertEquals(0x222345, harbor.nodes.single { it.id == "signal-board" }.background)
        assertEquals(0xffca76, harbor.nodes.single { it.id == "beacon" }.background)
        val nine = harbor.nodes.single { it.id == "beacon-bed" }
        assertEquals(Kind.NINE, nine.type)
        assertEquals("harbor:signal-well", nine.src)
        assertEquals(4, bundle.art.sprites.getValue(nine.src!!).border)
        assertContains(bundle.art.sprites.keys, "compass")
        ZipFile(root.resolve(PACK_FILE)).use { zip ->
            assertNotNull(zip.getEntry("assets/lensui/font/ui/harbor/bearing.json"))
            assertNotNull(zip.getEntry("assets/lensui/font/ui/compass.json"))
        }

        val snapshot = bundle.packages.getValue("harbor")
        folder.resolve("shared.json").writeText("invalid on disk")
        val exported = loader.export(snapshot)
        assertEquals(root.resolve("exports/harbor.zip"), exported)
        assertTrue(folder.deleteRecursively())
        exported.copyTo(root.resolve("packs/harbor.zip"))
        val fromZip = loader.load(bundle, "harbor")
        val zipSnapshot = fromZip.packages.getValue("harbor")
        assertEquals(snapshot.version, zipSnapshot.version)
        assertEquals(snapshot.dependencies, zipSnapshot.dependencies)
        assertEquals(snapshot.screens, zipSnapshot.screens)
        assertEquals(snapshot.art.keys, zipSnapshot.art.keys)
        for ((name, bytes) in snapshot.art) assertContentEquals(bytes, zipSnapshot.art.getValue(name))
        assertFalse(fromZip.packChanged)
        assertEquals(bundle.sha1, fromZip.sha1)
    }

    @Test fun scopedReloadKeepsLegacyAndOtherDiskEditsOutOfThePublishedSnapshot() = fixture { root, base ->
        val shop = packageFolder(root, "shop")
        packageFolder(root, "cart", "shop")
        packageFolder(root, "receipt", "cart")
        val other = packageFolder(root, "unrelated")
        val loader = ScreenLoader(root, base.toURI().toURL())
        val first = loader.load()
        root.resolve("screens/legacy.json").writeText("malformed legacy screen")
        assertTrue(root.resolve("art/compass.png").delete())
        other.resolve("manifest.json").writeText("malformed other package")
        shop.resolve("screens/home.json").writeText(screen("updated"))

        val next = loader.load(first, "shop")
        assertFalse(next.packChanged)
        assertSame(first.legacy, next.legacy)
        assertSame(first.packages["unrelated"], next.packages["unrelated"])
        assertSame(first.screens["legacy"], next.screens["legacy"])
        assertSame(first.screens["unrelated:home"], next.screens["unrelated:home"])
        assertEquals("updated", next.caption("shop:home"))
        assertEquals("legacy", next.caption("legacy"))
        assertContains(next.art.sprites.keys, "compass")
        assertEquals(setOf("shop:home", "cart:home", "receipt:home"), next.affectedScreens)
        assertFalse(next.invalidates("unrelated:home"))
        assertFalse(next.invalidates("legacy"))
        assertFails { loader.load(next) }
    }

    @Test fun fullReloadTracksScreenOnlyChangesAcrossLegacyAndPackages() = fixture { root, base ->
        val common = packageFolder(root, "common")
        packageFolder(root, "shop", "common")
        packageFolder(root, "unrelated")
        val loader = ScreenLoader(root, base.toURI().toURL())
        val first = loader.load()
        common.resolve("screens/home.json").writeText(screen("new shared UI"))
        root.resolve("screens/extra.json").writeText(screen("updated legacy extra"))
        val next = loader.load(first)
        assertFalse(next.packChanged)
        assertEquals(setOf("common:home", "shop:home", "extra"), next.affectedScreens)
        assertFalse(next.invalidates("legacy"))
        assertFalse(next.invalidates("unrelated:home"))
    }

    @Test fun unknownPackageFailsAndRemovingADependencyKeepsTheLiveBundle() = fixture { root, base ->
        val common = packageFolder(root, "common")
        val shop = packageFolder(root, "shop", "common")
        val loader = ScreenLoader(root, base.toURI().toURL())
        val first = loader.load()
        val live = root.resolve(PACK_FILE)
        val original = live.readBytes()
        val typo = assertFailsWith<IllegalArgumentException> { loader.load(first, "typo") }
        assertContains(typo.message.orEmpty(), "typo")
        assertTrue(common.deleteRecursively())
        assertFailsWith<IllegalArgumentException> { loader.load(first, "common") }
        assertContentEquals(original, live.readBytes())
        assertEquals(setOf("common", "shop"), first.packages.keys)

        assertTrue(shop.deleteRecursively())
        val unloaded = loader.load(first, "shop")
        assertEquals(setOf("common"), unloaded.packages.keys)
        assertNull(unloaded.screens["shop:home"])
        assertTrue(unloaded.invalidates("shop:home"))
        assertFalse(unloaded.invalidates("common:home"))
        assertFalse(unloaded.packChanged)

        packageFolder(root, "new-shop", "common")
        val added = loader.load(unloaded, "new-shop")
        assertEquals("new-shop", added.caption("new-shop:home"))
        assertSame(unloaded.packages["common"], added.packages["common"])
    }

    @Test fun materialAndScriptValidationPrecedePublicationAndPackChangesInvalidateAllSessions() = fixture { root, base ->
        val shop = packageFolder(root, "shop")
        val loader = ScreenLoader(root, base.toURI().toURL())
        val first = loader.load()
        val live = root.resolve(PACK_FILE)
        val original = live.readBytes()
        shop.resolve("assets").mkdir()
        artwork.copyTo(shop.resolve("assets/logo.png"))
        shop.resolve("screens/home.json").writeText(screen("", """{"type":"item","id":"clock","src":"CLOCK"}"""))
        loader.prepare(first, "shop").use { candidate ->
            assertFailsWith<IllegalArgumentException> { candidate.commit { it != "CLOCK" } }
        }
        loader.prepare(first, "shop").use { candidate ->
            assertFailsWith<IllegalArgumentException> {
                candidate.commit(validateScripts = { require("shop:home" !in it) }, isItem = { true })
            }
        }
        assertContentEquals(original, live.readBytes())
        assertEquals("shop", first.caption("shop:home"))
        assertNull(first.art.sprites["shop:logo"])

        val next = loader.load(first, "shop")
        assertTrue(next.packChanged)
        assertTrue(next.invalidates("legacy"))
        val digest = MessageDigest.getInstance("SHA-1").digest(live.readBytes())
        assertEquals(HexFormat.of().formatHex(digest), next.sha1)
        assertNotEquals(first.sha1, next.sha1)
        assertTrue(loader.load(first, "shop").packChanged, "The active hash changed even if the file already matches")
    }

    @Test fun legacyArtworkCollisionRejectsTheCandidateAndExportRejectsLinkedDirectory() = fixture { root, base ->
        val shop = packageFolder(root, "shop")
        val loader = ScreenLoader(root, base.toURI().toURL())
        artwork.copyTo(root.resolve("art/shop.logo.png"))
        val first = loader.load()
        val original = root.resolve(PACK_FILE).readBytes()
        shop.resolve("assets").mkdir()
        artwork.copyTo(shop.resolve("assets/logo.png"))
        assertFailsWith<IllegalArgumentException> { loader.load(first, "shop") }
        assertContentEquals(original, root.resolve(PACK_FILE).readBytes())

        val outside = root.parentFile.resolve("outside").apply { mkdir() }
        Files.createSymbolicLink(root.resolve("exports").toPath(), outside.toPath())
        assertFailsWith<IllegalArgumentException> { loader.export(first.packages.getValue("shop")) }
        assertTrue(outside.list().orEmpty().isEmpty())
    }

    @Test fun packagesWithTheSameAssetBasenameKeepTheirOwnGeneratedSprites() = fixture { root, base ->
        for ((id, image) in mapOf("shop" to artwork, "market" to File("src/test/fixtures/art/home.png"))) {
            val pack = packageFolder(root, id)
            pack.resolve("assets").mkdir()
            image.copyTo(pack.resolve("assets/logo.png"))
            pack.resolve("screens/home.json").writeText(screen("", """{"id":"logo","type":"icon","src":"logo"}"""))
        }
        val loader = ScreenLoader(root, base.toURI().toURL())
        val bundle = loader.load()
        for (id in listOf("shop", "market")) {
            assertEquals("$id:logo", bundle.screens.getValue("$id:home").nodes.single { it.id == "logo" }.src)
            assertEquals("lensui:ui/$id/logo", bundle.art.sprites.getValue("$id:logo").pieces.first().font)
        }
        assertFalse(loader.load(bundle, "shop").packChanged)
    }

    @Test fun extensionContainsInstalledPackageAssetsWhileTheStandaloneZipKeepsTheOwnShaders() = fixture { root, base ->
        val folder = root.resolve("packs/harbor")
        assertTrue(File("src/test/fixtures/packs/harbor").copyRecursively(folder))
        val loader = ScreenLoader(root, base.toURI().toURL())
        val first = loader.load()
        val target = MinecraftTarget.V262
        val contribution = first.scenes.getValue(target)
        val core = "assets/minecraft/shaders/core/"
        val bearing = "assets/lensui/textures/generated/harbor/bearing/0.png"
        assertContains(contribution.files.keys, bearing)
        assertContains(contribution.files.keys, "assets/lensui/font/ui/harbor/bearing.json")
        assertContains(contribution.files.keys, "assets/lensui/font/ui/compass.json")
        ZipFile(root.resolve(PACK_FILE)).use { zip ->
            val prefix = target.overlay + "/"
            val effective = zip.entries().asSequence().map { it.name }
                .filter { it.startsWith("assets/lensui/") || it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
            assertEquals(setOf(core + "text.vsh", core + "text.fsh", core + "gui.vsh"), effective - contribution.files.keys)
            for ((path, bytes) in contribution.files) {
                val entry = assertNotNull(zip.getEntry(path) ?: zip.getEntry(prefix + path))
                assertContentEquals(bytes, zip.getInputStream(entry).use { it.readBytes() }, path)
            }
            for (name in listOf("text.vsh", "text.fsh", "gui.vsh")) {
                val entry = assertNotNull(zip.getEntry(prefix + core + name))
                assertContentEquals(File("pack/$core$name").readBytes(), zip.getInputStream(entry).use { it.readBytes() })
            }
        }

        assertSame(contribution, loader.load(first, "harbor").scenes.getValue(target))
        File("src/test/fixtures/art/home.png").copyTo(
            folder.resolve("assets/navigation/signals/bearing.png"), overwrite = true,
        )
        val next = loader.load(first, "harbor")
        assertTrue(next.packChanged)
        assertFalse(next.scenes.getValue(target).files.getValue(bearing).contentEquals(contribution.files.getValue(bearing)))
    }

    @Test fun failedRegistrationDoesNotReplaceTheStandaloneZip() = fixture { root, base ->
        val loader = ScreenLoader(root, base.toURI().toURL())
        val first = loader.load()
        val standalone = root.resolve(PACK_FILE)
        val published = standalone.readBytes()
        assertTrue(File("src/test/fixtures/packs/harbor").copyRecursively(root.resolve("packs/harbor")))
        loader.prepare(first, "harbor").use { candidate ->
            assertFailsWith<IllegalStateException> {
                candidate.commit(publish = { error("Xerr rejected the registration") }, isItem = { true })
            }
        }
        assertContentEquals(published, standalone.readBytes())
        assertTrue(loader.load(first, "harbor").packChanged)
    }
}
