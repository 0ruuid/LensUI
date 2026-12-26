package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.assets.UiPackages
import com.hiusers.mc.lensui.core.TreeParser
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class UiPackagesTest {
    @Test fun qualifiesEffectiveReferencesThroughSharedComponentsTokensAndTemplates() = fixture { packs ->
        pack(packs, "common").apply {
            put("assets/logos/badge.png", "dependency bitmap")
            put("assets/type/face.ttf", "dependency font")
            put("shared.json", """{"scripts":{"external":"lens-emit common"}}""")
        }
        val shop = pack(packs, "shop", dependencies = """{"common":"1.0.0"}""")
        shop.put("assets/branding/logo.png", "shop bitmap")
        shop.put("assets/ore/title.4.png", "shop nine")
        shop.put("assets/type/face.ttf", "shop font")
        shop.put("shared.json", """
            {
              "theme":{"logo":"missing","accent":"#112233","typeface":"face","caption":"@literal"},
              "components":{
                "tile":{"type":"panel","children":[{"id":"logo","type":"image","src":"@logo","w":8,"h":8}]},
                "call":{"type":"button","text":"@caption","font":"@typeface","action":"kether:boot"},
                "photo":{"type":"image","src":"missing","w":8,"h":8}
              },
              "scripts":{"boot":"lens-emit original","shared":"lens-emit shared"}
            }
        """.trimIndent())
        val dollar = '$'
        shop.put("screens/home.json", screen("""
            {"id":"tile","use":"tile"},
            {"id":"copy","use":"photo","src":"common:badge"},
            {"id":"button","use":"call","font":"face"},
            {"id":"heading","type":"nine","src":"title","w":20,"h":20},
            {"id":"scroll","type":"scroll","w":40,"h":20,"items":"rows",
             "template":{"id":"row","type":"text","text":"${dollar}{item.label}","font":"common:face"}},
            {"id":"material","type":"item","src":"${dollar}{material}","w":8,"h":8}
        """, """
            "theme":{"logo":"logo","accent":"#445566"},
            "scripts":{"boot":["lens-emit override"]},"on":{"open":"shared"},
            "data":{"src":"logo","font":"other:face","material":"STONE",
                    "rows":[{"id":"r","label":"common:badge","font":"face"}]}
        """))
        val packages = UiPackages.read(packs)
        val common = packages.getValue("common")
        assertTrue(common.screens.isEmpty())
        val pkg = packages.getValue("shop")
        assertEquals("1.0.0", pkg.version)
        assertEquals(mapOf("common" to "1.0.0"), pkg.dependencies)
        assertEquals(setOf("shop.logo.png", "shop.title.4.png", "shop.face.ttf"), pkg.art.keys)
        val screen = TreeParser.parse(pkg.screens.getValue("shop:home"))
        val nodes = screen.nodes.associateBy { it.id }
        assertEquals("shop:logo", nodes.getValue("tile-logo").src)
        assertEquals("common:badge", nodes.getValue("copy").src)
        assertEquals("shop:title", nodes.getValue("heading").src)
        assertEquals("shop:face", nodes.getValue("button").font)
        assertEquals("@literal", nodes.getValue("button").text)
        assertEquals("common:face", nodes.getValue("scroll").repeat!!.template.font)
        assertEquals("${dollar}{material}", nodes.getValue("material").src)
        assertEquals("logo", screen.defaults.fields["src"])
        assertEquals("other:face", screen.defaults.fields["font"])
        assertEquals("face", screen.defaults.lists.getValue("rows").single()["font"])
        assertEquals(mapOf("boot" to "lens-emit override", "shared" to "lens-emit shared"), screen.scripts.sources)
        assertEquals(0x445566, screen.accent)
    }

    @Test fun refreshValidatesPreservedDependentsAndReadsOnlyTheTarget() = fixture { packs ->
        val common = pack(packs, "common")
        common.put("assets/badge.png", "one")
        val shop = pack(packs, "shop", dependencies = """{"common":"*"}""")
        shop.put("screens/main.json", screen("""{"id":"badge","type":"icon","src":"common:badge"}"""))
        val extra = pack(packs, "extra")
        val previous = UiPackages.read(packs)
        shop.put("manifest.json", "broken")
        extra.put("manifest.json", "also broken")
        common.put("assets/badge.png", "two")
        val current = UiPackages.read(packs, previous, "common")
        assertSame(previous.getValue("shop"), current.getValue("shop"))
        assertSame(previous.getValue("extra"), current.getValue("extra"))
        assertEquals("two", current.getValue("common").art.getValue("common.badge.png").decodeToString())
        assertEquals("one", previous.getValue("common").art.getValue("common.badge.png").decodeToString())
        assertFails { UiPackages.read(packs, previous) }

        assertTrue(common.resolve("assets/badge.png").delete())
        rejected("missing bitmap asset common:badge") { UiPackages.read(packs, current, "common") }
        assertTrue(common.deleteRecursively())
        rejected("missing dependency common") { UiPackages.read(packs, current, "common") }

        assertTrue(extra.deleteRecursively())
        val unloaded = UiPackages.read(packs, current, "extra")
        assertEquals(setOf("common", "shop"), unloaded.keys)
        assertSame(current.getValue("common"), unloaded.getValue("common"))
        assertEquals(unloaded, UiPackages.read(packs, unloaded, "unknown"))
    }

    @Test fun validatesDependencyVersionsCyclesAndAssetKinds() = fixture { packs ->
        val shop = pack(packs, "shop", dependencies = """{"common":"2.0.0"}""")
        rejected("missing dependency common") { UiPackages.read(packs) }
        val common = pack(packs, "common")
        common.put("assets/badge.4.png", "nine")
        rejected("requires common 2.0.0") { UiPackages.read(packs) }
        pack(packs, "shop")
        shop.put("screens/main.json", screen("""{"id":"logo","type":"image","src":"common:badge"}"""))
        rejected("undeclared asset dependency common") { UiPackages.read(packs) }
        pack(packs, "shop", dependencies = """{"common":"*"}""")
        rejected("missing bitmap asset common:badge") { UiPackages.read(packs) }
        shop.put("screens/main.json", screen("""{"id":"logo","type":"nine","src":"common:badge"}"""))
        assertTrue("shop" in UiPackages.read(packs))
        pack(packs, "common", dependencies = """{"shop":"*"}""")
        rejected("dependency cycle") { UiPackages.read(packs) }
        pack(packs, "common", dependencies = """{"common":"*"}""")
        rejected("common -> common") { UiPackages.read(packs) }
    }

    @Test fun supportsPackSkinsAndOnlyRewritesBoundSkinDefaults() = fixture { packs ->
        val dollar = '$'
        pack(packs, "common").put("assets/portrait/skin.pilot.png", "common skin")
        val shop = pack(packs, "shop_", dependencies = """{"common":"*"}""")
        shop.put("assets/skin.pilot.png", "shop skin")
        shop.put("screens/main.json", screen("""
            {"id":"local","type":"player","skin":"pack:pilot","model":"slim","w":24,"h":40},
            {"id":"remote","type":"player","skin":"common:pilot","w":24,"h":40},
            {"id":"bound","type":"player","skin":"${dollar}{look}","w":24,"h":40},
            {"id":"other","type":"player","skin":"${dollar}{localLook}","w":24,"h":40}
        """, """"data":{"look":"pack:common:pilot","localLook":"pack:pilot","unused":"pack:pilot"}"""))
        val pkg = UiPackages.read(packs).getValue("shop_")
        val screen = TreeParser.parse(pkg.screens.getValue("shop_:main"))
        val nodes = screen.nodes.associateBy { it.id }
        assertEquals(setOf("skin.shop___pilot.png"), pkg.art.keys)
        assertEquals("pack:shop___pilot", nodes.getValue("local").appearance?.skin)
        assertEquals("pack:common__pilot", nodes.getValue("remote").appearance?.skin)
        assertEquals("${dollar}{look}", nodes.getValue("bound").appearance?.skin)
        assertEquals("pack:common__pilot", screen.defaults.fields["look"])
        assertEquals("pack:shop___pilot", screen.defaults.fields["localLook"])
        assertEquals("pack:pilot", screen.defaults.fields["unused"])

        shop.put("assets/skin.bad__name.png", "ambiguous")
        rejected("oversized pack skin id") { UiPackages.read(packs) }
        assertTrue(shop.resolve("assets/skin.bad__name.png").delete())
        shop.put("assets/skin.${"a".repeat(43)}.png", "oversized")
        rejected("oversized pack skin id") { UiPackages.read(packs) }
    }

    @Test fun exportsImmutableOriginalLayoutAndReimportsStoredZip() = fixture { packs ->
        val shop = pack(packs, "shop")
        val original = screen("""{"id":"logo","type":"image","src":"logo"}""")
        shop.put("screens/main.json", original)
        shop.put("shared.json", """{"theme":{"accent":"#ffffff"}}""")
        shop.put("assets/icons/extra/logo.png", "bitmap")
        check(shop.resolve("assets/empty").mkdir())
        val packageSnapshot = UiPackages.read(packs).getValue("shop")
        packageSnapshot.art.getValue("shop.logo.png").fill(0)
        shop.put("screens/main.json", "broken")
        shop.put("assets/icons/extra/logo.png", "changed")

        val exports = packs.parentFile.resolve("exports")
        val output = exports.resolve("shop.zip")
        UiPackages.export(packageSnapshot, output)
        val first = output.readBytes()
        UiPackages.export(packageSnapshot, output)
        assertContentEquals(first, output.readBytes())
        ZipFile(output).use { zip ->
            assertEquals("bitmap", zip.getInputStream(zip.getEntry("assets/icons/extra/logo.png")).reader().readText())
            assertEquals(original, zip.getInputStream(zip.getEntry("screens/main.json")).reader().readText())
            assertTrue(zip.getEntry("assets/empty/").isDirectory)
            assertTrue(zip.entries().asSequence().all { it.method == ZipEntry.STORED && it.size == it.compressedSize })
        }
        val imported = UiPackages.read(exports).getValue("shop")
        assertEquals(packageSnapshot.screens, imported.screens)
        assertContentEquals(packageSnapshot.art.getValue("shop.logo.png"), imported.art.getValue("shop.logo.png"))
        assertTrue(output.renameTo(exports.resolve("other.zip")))
        rejected("id must match other") { UiPackages.read(exports) }
    }

    @Test fun rejectsMalformedManifestsSharedTablesAndBasenameConflicts() = fixture { packs ->
        val shop = pack(packs, "shop")
        val version = """"version":"1.0.0""""
        for ((field, expected) in listOf(
            """"version":1""" to "invalid version",
            """"version":"*"""" to "invalid version",
            """$version,"extra":false""" to "unexpected key",
            """$version,"version":"2.0.0"""" to "Duplicate JSON key",
            """$version,"dependencies":{"other":">=1.0"}""" to "invalid version for dependency",
            """$version,"dependencies":{"minecraft":"*"}""" to "reserved package namespace"
        )) {
            shop.put("manifest.json", """{"format":"lensui/pack-v1","id":"shop",$field}""")
            rejected(expected) { UiPackages.read(packs) }
        }
        pack(packs, "shop")
        shop.resolve("shared.json").writeBytes(byteArrayOf(0xc3.toByte(), 0x28))
        rejected("shared.json") { UiPackages.read(packs) }
        shop.put("shared.json", """{"language":"javascript"}""")
        rejected("only theme, components and scripts") { UiPackages.read(packs) }
        shop.put("shared.json", """{"theme":[] }""")
        rejected("theme: expected object") { UiPackages.read(packs) }
        shop.put("shared.json", """{"components":{"Invalid":42}}""")
        rejected("Invalid component") { UiPackages.read(packs) }
        shop.put("shared.json", """{"scripts":{"boot":{"engine":"js","source":"bad"}}}""")
        rejected("expected Kether source") { UiPackages.read(packs) }
        shop.put("shared.json", """{"scripts":{"boot":"lens-emit ready"}}""")
        assertTrue(UiPackages.read(packs).getValue("shop").screens.isEmpty())
        shop.put("assets/icons/badge.png", "bitmap")
        shop.put("assets/ore/badge.4.png", "nine")
        rejected("duplicate asset basename badge") { UiPackages.read(packs) }
        assertTrue(shop.resolve("assets/ore/badge.4.png").delete())
        shop.put("assets/fonts/badge.ttf", "font")
        rejected("duplicate asset basename badge") { UiPackages.read(packs) }
    }

    @Test fun rejectsUndeclaredSharedScriptsAndInvalidScreenKeys() = fixture { packs ->
        pack(packs, "common").put("shared.json", """{"scripts":{"boot":"lens-emit ready"}}""")
        val shop = pack(packs, "shop", dependencies = """{"common":"*"}""")
        shop.put("screens/main.json", screen("", """"on":{"open":"boot"}"""))
        rejected("unknown Kether script") { UiPackages.read(packs) }
        shop.put("screens/main.json", screen("""{"id":"copy","type":"text","text":"Example","src":"copy"}"""))
        rejected("unexpected field 'src'") { UiPackages.read(packs) }
    }

    @Test fun readsDeflatedZipAndRejectsArchivePathAliasesAndLinks() = fixture { packs ->
        val zip = packs.resolve("shop.zip")
        val manifest = manifest("shop")
        writeZip(zip, "manifest.json" to manifest, "assets/" to "", "assets/one/logo.png" to "bitmap")
        assertEquals(setOf("shop.logo.png"), UiPackages.read(packs).getValue("shop").art.keys)
        pack(packs, "shop")
        rejected("both directory and ZIP") { UiPackages.read(packs) }
        assertTrue(packs.resolve("shop").deleteRecursively())
        for (bad in listOf("../escape.png", "/manifest.json", "assets//logo.png", "assets/./logo.png",
                "assets/../logo.png", "assets\\logo.png", "C:/logo.png", "screens/nested/logo.json", "readme.txt")) {
            writeZip(zip, "manifest.json" to manifest, bad to "bad")
            rejected("Unexpected package file") { UiPackages.read(packs) }
        }

        writeZip(zip, "manifest.json" to manifest, "assets/link.png" to "elsewhere")
        val symlink = zip.readBytes()
        val link = centralEntries(symlink).last()
        ByteBuffer.wrap(symlink).order(LITTLE_ENDIAN).putInt(link + 38, 0xa1ff shl 16)
        zip.writeBytes(symlink)
        rejected("unsupported ZIP file type") { UiPackages.read(packs) }

        writeZip(zip, "manifest.json" to manifest, "assets/a.png" to "a", "assets/b.png" to "b")
        val duplicate = zip.readBytes()
        val last = centralEntries(duplicate).last()
        val meta = ByteBuffer.wrap(duplicate).order(LITTLE_ENDIAN)
        val local = meta.getInt(last + 42)
        duplicate[last + 46 + "assets/".length] = 'a'.code.toByte()
        duplicate[local + 30 + "assets/".length] = 'a'.code.toByte()
        zip.writeBytes(duplicate)
        rejected("Duplicate package path") { UiPackages.read(packs) }
    }

    @Test fun rejectsZipCorruptionAndEntryBudgets() = fixture { packs ->
        val zip = packs.resolve("shop.zip")
        writeZip(zip, "manifest.json" to manifest("shop"), "assets/badge.png" to "byte data")
        val good = zip.readBytes()
        zip.writeBytes(good.copyOf(good.size - 3))
        rejected("truncated ZIP end") { UiPackages.read(packs) }
        val damaged = good.clone()
        val local = ByteBuffer.wrap(damaged).order(LITTLE_ENDIAN).getInt(centralEntries(damaged).last() + 42)
        val dataOffset = local + 30 + "assets/badge.png".length
        damaged[dataOffset] = 0xff.toByte()
        zip.writeBytes(damaged)
        assertFailsWith<IllegalArgumentException> { UiPackages.read(packs) }

        writeZip(zip, "manifest.json" to manifest("shop"), "screens/oversized.json" to " ".repeat(512 * 1024 + 1))
        rejected("invalid entry size") { UiPackages.read(packs) }
        writeZip(zip, "manifest.json" to manifest("shop"),
            *(0 until 512).map { "assets/dir$it/" to "" }.toTypedArray())
        rejected("Invalid ZIP entry count") { UiPackages.read(packs) }

        // Each asset fits. Their declared sizes together exceed the package budget.
        val largeAsset = " ".repeat(11 * 1024 * 1024)
        writeZip(zip, "manifest.json" to manifest("shop"), "assets/a.png" to largeAsset,
            "assets/b.png" to largeAsset, "assets/c.png" to largeAsset)
        rejected("Package exceeds 32 MiB uncompressed") { UiPackages.read(packs) }
    }

    @Test fun verifiesStoredChecksumsAndCleansUpFailedAtomicExports() = fixture { packs ->
        val shop = pack(packs, "shop")
        shop.put("assets/logo.png", "bitmap")
        val snapshot = UiPackages.read(packs).getValue("shop")
        val exports = packs.parentFile.resolve("exports")
        val zip = exports.resolve("shop.zip")
        check(zip.mkdirs())
        zip.put("sentinel", "unchanged")
        assertFails { UiPackages.export(snapshot, zip) }
        assertEquals("unchanged", zip.resolve("sentinel").readText())
        assertEquals(listOf("shop.zip"), exports.list()?.toList())

        assertTrue(zip.deleteRecursively())
        UiPackages.export(snapshot, zip)
        val bytes = zip.readBytes()
        val meta = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
        val local = meta.getInt(centralEntries(bytes).last() + 42)
        val payload = local + 30 + meta.getShort(local + 26) + meta.getShort(local + 28)
        bytes[payload] = 0
        zip.writeBytes(bytes)
        rejected("ZIP CRC mismatch") { UiPackages.read(exports) }
    }

    @Test fun rejectsDirectorySymlinksAndExcessScreens() = fixture { packs ->
        val shop = pack(packs, "shop")
        val outside = packs.parentFile.resolve("outside.png").apply { writeText("outside") }
        val link = shop.resolve("assets/badge.png").toPath()
        Files.createDirectories(link.parent)
        Files.createSymbolicLink(link, outside.toPath())
        rejected("regular file or directory") { UiPackages.read(packs) }
        Files.delete(link)
        for (i in 0..32) shop.put("screens/page$i.json", screen(""))
        rejected("At most 32 screens") { UiPackages.read(packs) }
        assertTrue(shop.deleteRecursively())
        Files.createSymbolicLink(packs.resolve("shop").toPath(), outside.toPath())
        rejected("Expected a regular shop.zip or a directory named shop") { UiPackages.read(packs) }
    }

    @Test fun boundsExpansionAcrossScreensEvenWithSmallSharedSources() = fixture { packs ->
        val children = (0 until 97).joinToString(",") { """{"id":"child$it","type":"panel"}""" }
        val doc = """{"format":"lensui/v1","initial":"first","pages":{
          "first":{"id":"first","use":"group"},"second":{"id":"second","use":"group"}}}"""
        for (i in 0..2) {
            val dir = pack(packs, "pack$i")
            dir.put("shared.json", """{"components":{"group":{"type":"stack","children":[$children]}}}""")
            for (j in 0 until 32) dir.put("screens/screen$j.json", doc)
        }
        rejected("At most 16384 expanded nodes") { UiPackages.read(packs) }
    }

    @Test fun boundsScreenCountAcrossTargetedReloads() = fixture { packs ->
        for (i in 0 until 4) {
            val dir = pack(packs, "pack$i")
            for (j in 0 until 32) dir.put("screens/screen$j.json", screen(""))
        }
        val previous = UiPackages.read(packs)
        assertEquals(128, previous.values.sumOf { it.screens.size })
        pack(packs, "extra").put("screens/screen.json", screen(""))
        rejected("At most 128 screens") { UiPackages.read(packs, previous, "extra") }
        val reloaded = UiPackages.read(packs, previous, "pack0")
        assertEquals(128, reloaded.values.sumOf { it.screens.size })
        assertSame(previous.getValue("pack1"), reloaded.getValue("pack1"))
    }

    private fun fixture(run: (File) -> Unit) {
        val root = createTempDirectory("lensui-pack-test-").toFile()
        try {
            run(root.resolve("packs").apply { mkdir() })
        } finally {
            root.deleteRecursively()
        }
    }

    private fun manifest(id: String, dependencies: String = "{}") =
        """{"format":"lensui/pack-v1","id":"$id","version":"1.0.0","dependencies":$dependencies}"""

    private fun pack(root: File, id: String, dependencies: String = "{}") =
        root.resolve(id).apply { put("manifest.json", manifest(id, dependencies)) }

    private fun screen(children: String, fields: String = ""): String {
        val extra = if (fields.isBlank()) "" else "$fields,"
        return """{"format":"lensui/v1","initial":"main",$extra
          "pages":{"main":{"id":"main","type":"stack","w":400,"h":220,"children":[$children]}}}"""
    }

    private fun File.put(path: String, text: String) {
        resolve(path).apply { parentFile.mkdirs(); writeText(text) }
    }

    private fun writeZip(file: File, vararg entries: Pair<String, String>) {
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, value) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.encodeToByteArray())
                zip.closeEntry()
            }
        }
    }

    private fun centralEntries(bytes: ByteArray): List<Int> {
        val zip = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
        val end = bytes.size - 22
        var offset = zip.getInt(end + 16)
        return List(zip.getShort(end + 10).toInt()) {
            val entry = offset
            offset += 46 + zip.getShort(entry + 28) + zip.getShort(entry + 30) + zip.getShort(entry + 32)
            entry
        }
    }

    private fun rejected(message: String, run: () -> Unit) {
        val failure = assertFailsWith<IllegalArgumentException>(block = run)
        assertTrue(failure.message.orEmpty().contains(message), "Expected '$message', got '${failure.message}'")
    }
}
