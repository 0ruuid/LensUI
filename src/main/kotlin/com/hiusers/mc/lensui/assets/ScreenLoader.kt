package com.hiusers.mc.lensui.assets

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.platform.MinecraftTarget
import java.io.File
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

internal const val PACK_FILE = "LensUI-26.2.zip"

internal data class LegacyScreens(val sources: Map<String, Map<*, *>>, val art: Map<String, ByteArray>)

internal data class ScreenBundle(
    val screens: Map<String, TreeScreen>, val art: Art, val packChanged: Boolean, val sha1: String,
    val packages: Map<String, UiPackage>, val legacy: LegacyScreens, val baseAssets: Map<String, ByteArray>,
    val affectedScreens: Set<String>, val shaderContribution: ShaderContribution,
) {
    fun invalidates(screen: String) = packChanged || screen in affectedScreens
}

/** File I/O, strict JSON parsing, raster work and ZIP compression. No Bukkit calls on this path. */
internal class ScreenLoader(
    private val root: File,
    private val base: URL,
    private val targetVersion: MinecraftTarget = MinecraftTarget.V262,
) {
    private val cache = ArtCache()

    fun prepare(previous: ScreenBundle? = null, target: String? = null): PreparedScreens {
        require(target == null || previous != null) { "A package reload requires an active bundle" }
        val oldPackages = previous?.packages.orEmpty()
        val packages = UiPackages.read(root.resolve("packs"), oldPackages, target)
        require(target == null || target in oldPackages || target in packages) { "未知包：$target" }

        val legacy = if (target == null) readLegacy() else requireNotNull(previous).legacy
        val catalog = compileCatalog(packages, legacy, cache, if (target != null) previous?.screens.orEmpty() else emptyMap())
        val (trees, art) = catalog
        val baseAssets = if (target == null) {
            art.base(base.openStream())
            art.compileShaders(targetVersion)
            art.baseSnapshot()
        } else requireNotNull(previous).baseAssets.also(art::base)

        val compiled = art.shaderContribution(targetVersion)
        val contribution = previous?.shaderContribution?.takeIf(compiled::sameContent) ?: compiled
        val affected = affectedScreens(previous, packages, legacy, target)
        return PreparedScreens(trees, art, art.stage(root.resolve(targetVersion.packFile)), packages, legacy, baseAssets,
            affected, contribution, previous?.sha1)
    }

    private fun readLegacy(): LegacyScreens {
        val folder = root.resolve("screens")
        require(Files.notExists(folder.toPath(), NOFOLLOW_LINKS) || Files.isDirectory(folder.toPath(), NOFOLLOW_LINKS)) {
            "Invalid screens directory"
        }
        val files = if (folder.exists()) requireNotNull(folder.listFiles()) { "Cannot read screens directory" }
            .filter { it.extension == "json" }.sortedBy { it.name } else emptyList()
        val sources = linkedMapOf<String, Map<*, *>>()
        for (file in files) {
            val id = file.nameWithoutExtension
            require(id.matches(Regex("[a-z0-9_-]+")) && id !in sources) { "Invalid or duplicate screen id: $id" }
            require(!Files.isSymbolicLink(file.toPath()) && file.isFile) { "Invalid screen: ${file.name}" }
            try {
                val raw = TreeParser.load(file)
                require("format" in raw) { "缺少 format: lensui/v1" }
                sources[id] = raw
            } catch (e: Exception) {
                throw IllegalArgumentException("${file.name}: ${e.message}", e)
            }
        }
        val art = root.resolve("art")
        return LegacyScreens(sources, if (Files.notExists(art.toPath(), NOFOLLOW_LINKS)) emptyMap() else readLegacyArt(art))
    }

    private fun affectedScreens(previous: ScreenBundle?, packages: Map<String, UiPackage>, legacy: LegacyScreens,
                                target: String?): Set<String> {
        if (previous == null) return emptySet()
        val old = previous.packages
        val changed = (old.keys + packages.keys).filterTo(mutableSetOf()) { id ->
            val before = old[id]
            val next = packages[id]
            when {
                id == target -> true
                before === next -> false
                before == null || next == null -> true
                else -> before.version != next.version || before.dependencies != next.dependencies ||
                    before.screens != next.screens || !sameArtwork(before.art, next.art)
            }
        }
        val snapshots = old.values + packages.values
        while (true) {
            val count = changed.size
            for (pack in snapshots) if (pack.dependencies.keys.any { it in changed }) changed.add(pack.id)
            if (count == changed.size) break
        }
        val affected = (previous.legacy.sources.keys + legacy.sources.keys).filterTo(mutableSetOf()) { id ->
            previous.legacy.sources[id] != legacy.sources[id]
        }
        for (pack in snapshots) if (pack.id in changed) affected.addAll(pack.screens.keys)
        return affected
    }

    private fun sameArtwork(a: Map<String, ByteArray>, b: Map<String, ByteArray>) = a === b ||
        a.keys == b.keys && a.all { (name, bytes) -> bytes.contentEquals(b.getValue(name)) }

    fun export(pack: UiPackage): File {
        val directory = root.resolve("exports").toPath()
        require(!Files.isSymbolicLink(directory)) { "Invalid exports directory: $directory" }
        Files.createDirectories(directory)
        require(Files.isDirectory(directory, NOFOLLOW_LINKS)) { "Invalid exports directory: $directory" }
        val output = directory.resolve("${pack.id}.zip")
        require(output.parent == directory) { "Invalid package ID: ${pack.id}" }
        return output.toFile().also { UiPackages.export(pack, it) }
    }
}

internal data class CompiledCatalog(val trees: Map<String, TreeScreen>, val art: Art,
                                    val artwork: Map<String, ByteArray>)

/** One asset namespace, parser and display budget for installed packs and the authoring CLI. */
internal fun compileCatalog(packages: Map<String, UiPackage>,
                            legacy: LegacyScreens = LegacyScreens(emptyMap(), emptyMap()),
                            cache: ArtCache = ArtCache(),
                            previousLegacy: Map<String, TreeScreen> = emptyMap()): CompiledCatalog {
    val artwork = legacy.art.toMutableMap()
    val trees = linkedMapOf<String, TreeScreen>()
    for ((id, raw) in legacy.sources) {
        trees[id] = try { previousLegacy[id] ?: TreeParser.parse(raw) }
        catch (error: Exception) { throw IllegalArgumentException("$id: ${error.message}", error) }
    }
    for ((id, pack) in packages) {
        for ((name, bytes) in pack.art) {
            require(artwork.putIfAbsent(name, bytes) == null) { "$id: artwork conflicts with an existing file: $name" }
        }
        for ((name, tree) in pack.trees) {
            require(name.startsWith("$id:") && trees.putIfAbsent(name, tree) == null) { "$id: duplicate screen $name" }
        }
    }
    val art = Art(artwork, cache)
    for ((id, tree) in trees) try { art.validate(tree) }
    catch (error: Exception) { throw IllegalArgumentException("$id: ${error.message}", error) }
    return CompiledCatalog(trees, art, artwork)
}

/** Only the main thread resolves Bukkit materials and accepts the new bundle. */
internal class PreparedScreens(
    private val trees: Map<String, TreeScreen>,
    private val art: Art,
    private val archive: StagedPack,
    private val packages: Map<String, UiPackage>,
    private val legacy: LegacyScreens,
    private val baseAssets: Map<String, ByteArray>,
    private val affectedScreens: Set<String>,
    val shaderContribution: ShaderContribution,
    private val previousSha1: String?
) : AutoCloseable {
    fun commit(validateScripts: (Map<String,TreeScreen>) -> Unit = {},
               publish: (() -> Boolean) -> Boolean = { it() }, isItem: (String) -> Boolean): ScreenBundle {
        for ((id, tree) in trees) {
            for (node in tree.nodes) {
                if (node.type == Kind.ITEM && !binding.matches(node.src!!)) {
                    require(isItem(node.src)) { "$id.${node.id}: not an item: ${node.src}" }
                }
                for ((slot,src) in node.appearance?.equipment.orEmpty()) {
                    require(src == "AIR" || binding.matches(src) || isItem(src)) { "$id.${node.id}: invalid $slot equipment: $src" }
                }
                val repeat = node.repeat ?: continue
                val materialFields = repeat.template.walk().filter { it.type == Kind.ITEM }
                    .mapNotNull { binding.matchEntire(it.src!!)?.groupValues?.get(1)?.takeIf { key -> key.startsWith("item.") }?.drop(5) }
                for (key in materialFields) for (row in tree.defaults.lists[repeat.source].orEmpty()) {
                    require(isItem(row[key].orEmpty())) { "$id.${node.id}: invalid item for row ${row["id"]}" }
                }
            }
        }
        validateScripts(trees)
        val packChanged = publish(archive::commit) || (previousSha1 != null && previousSha1 != archive.sha1)
        return ScreenBundle(trees, art, packChanged, archive.sha1, packages, legacy, baseAssets, affectedScreens, shaderContribution)
    }
    override fun close() = archive.close()
}
