package com.hiusers.mc.lensui.assets

import com.hiusers.mc.lensui.authoring.LensPreview
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class PackAuthoringTest {
    @Test fun emptyInstallationAndAuthoringUseTheSameQualifiedScreens() {
        val root = Files.createTempDirectory("lens-authoring").toFile()
        try {
            val base = root.resolve("base.zip")
            Art(emptyMap()).apply { base(File("pack")); publish(base) }
            val loader = ScreenLoader(root, base.toURI().toURL())
            val empty = loader.prepare().use { it.commit(isItem = { true }) }
            assertTrue(empty.screens.isEmpty())
            val source = File("src/test/fixtures/packs/harbor")
            val directory = compileCatalog(UiPackages.readForTool(source, null))
            val pack = UiPackages.readForTool(source,null).getValue("harbor")
            val installed = root.resolve("packs/harbor.zip")
            UiPackages.export(pack,installed)
            val zip = compileCatalog(UiPackages.readForTool(installed,null))
            val bundle = loader.prepare().use { it.commit(isItem = { true }) }
            assertEquals(directory.trees.keys, zip.trees.keys)
            assertEquals(bundle.screens.keys, zip.trees.keys)
            val preview = root.resolve("harbor.html")
            LensPreview(zip.art,zip.artwork::getValue).write(zip.trees.values.first(),preview)
            assertContains(preview.readText(), "data:image/png;base64,")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun incompatibleEngineVersionFailsWithInstalledAndRequiredVersions() {
        val root = Files.createTempDirectory("lens-requires").toFile()
        try {
            val source = File("src/test/fixtures/packs/harbor").copyRecursively(root.resolve("harbor"))
            assertTrue(source)
            val pack = root.resolve("harbor")
            val manifest = pack.resolve("manifest.json")
            manifest.writeText(manifest.readText().trimEnd().removeSuffix("}") + ""","minLensUI":"99.0.0"}""")
            val error = assertFailsWith<IllegalArgumentException> { UiPackages.readForTool(pack,null) }
            assertContains(error.message.orEmpty(), "requires LensUI 99.0.0")
            assertContains(error.message.orEmpty(), "running ${LensVersion.current}")
        } finally {
            root.deleteRecursively()
        }
    }
}
