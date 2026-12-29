package com.hiusers.mc.lensui.assets

import com.hiusers.mc.lensui.core.TypedNode
import com.hiusers.mc.lensui.core.ComponentCompiler
import com.hiusers.mc.lensui.core.ComponentLibrary
import com.hiusers.mc.lensui.core.ScreenScripts
import com.hiusers.mc.lensui.core.TreeParser
import com.hiusers.mc.lensui.core.TreeScreen
import com.hiusers.mc.lensui.core.binding
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.BasicFileAttributes
import java.time.LocalDateTime
import java.util.Collections
import java.util.IdentityHashMap
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private val packageId = Regex("[a-z][a-z0-9_-]{0,47}")
private val reserved = setOf("ui", "skin", "lensui", "minecraft", "xerr")
private val exactVersion = Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}")
private val tokenId = Regex("[A-Za-z0-9_.-]{1,96}")
private val artworkName = Regex("""([a-z][a-z0-9_-]{0,47})(?:\.([1-9][0-9]?))?\.(png|ttf)""")
private val skinArtworkName = Regex("""skin\.([a-z][a-z0-9_-]{0,47})\.png""")
private val shareable = setOf("theme", "components", "scripts")
private const val maxPackages = 64
private const val maxArtwork = 256
private const val maxPackScreens = 32
private const val maxSnapshotScreens = 128
private const val maxSnapshotNodes = 16_384
private const val maxDesignEntries = 256
private const val maxSnapshotBytes = 64L * 1024 * 1024

internal enum class UiAssetKind { BITMAP, NINE, FONT, SKIN }
internal data class UiAssetKey(val kind: UiAssetKind, val name: String)
internal data class UiAssetReference(val scope: String, val asset: UiAssetKey, val path: String)

internal class UiPackage(
    val id: String,
    val version: String,
    dependencies: Map<String, String>,
    screens: Map<String, Map<*, *>>,
    internal val trees: Map<String, TreeScreen>,
    internal val artwork: Set<UiAssetKey>,
    internal val references: Set<UiAssetReference>,
    internal val expandedNodes: Int,
    private val source: Map<String, ByteArray>,
    private val directories: Set<String>,
    private val artPaths: Map<String, String>,
    val library: ComponentLibrary,
    val examples: Map<String, TreeScreen>
) {
    val dependencies: Map<String, String> = Collections.unmodifiableMap(dependencies.toMap())
    val screens: Map<String, Map<*, *>> = freezeScreens(screens)
    val art: Map<String, ByteArray> get() = artPaths.mapValues { (_, path) -> source.getValue(path).copyOf() }

    // Lowered nodes may have identical text but different runtime prop contracts.
    fun sameDefinitions(other: UiPackage): Boolean {
        val paths = source.keys.filter { it.endsWith(".json") }
        return paths.size == other.source.keys.count { it.endsWith(".json") } &&
            paths.all { source.getValue(it).contentEquals(other.source[it]) }
    }

    internal val sourceBytes = source.values.sumOf { it.size.toLong() }

    // Recompile dependents from the last accepted bytes, not uncommitted filesystem edits.
    fun snapshot() = UiPackageFiles().also {
        it.files.putAll(source.mapValues { (_, bytes) -> bytes.copyOf() })
        it.directories.addAll(directories)
    }

    internal fun write(zip: ZipOutputStream) {
        val timestamp = LocalDateTime.of(2000, 1, 1, 0, 0)
        for (path in (source.keys + directories.map { "$it/" }).sorted()) {
            val bytes = source[path] ?: byteArrayOf()
            val entry = ZipEntry(path).apply {
                setTimeLocal(timestamp)
                method = ZipEntry.STORED
                size = bytes.size.toLong()
                compressedSize = size
                crc = CRC32().apply { update(bytes) }.value
            }
            zip.putNextEntry(entry)
            zip.write(bytes)
            zip.closeEntry()
        }
    }

    private fun freezeScreens(screens: Map<String, Map<*, *>>): Map<String, Map<*, *>> {
        val frozen = IdentityHashMap<Any, Any>()
        fun freeze(value: Any?): Any? = when (value) {
            is TypedNode -> frozen.getOrPut(value) {
                value.rewrite(Collections.unmodifiableMap(value.mapValues { requireNotNull(freeze(it.value)) }))
            }
            is Map<*, *> -> frozen.getOrPut(value) { Collections.unmodifiableMap(value.mapValues { freeze(it.value) }) }
            is List<*> -> frozen.getOrPut(value) { Collections.unmodifiableList(value.map(::freeze)) }
            else -> value
        }
        return Collections.unmodifiableMap(screens.mapValues { freeze(it.value) as Map<*, *> })
    }
}

internal object UiPackages {
    /** Read a fresh snapshot or replace one namespace and recheck the combined snapshot. */
    fun read(
        folder: File,
        previous: Map<String, UiPackage> = emptyMap(),
        target: String? = null
    ): Map<String, UiPackage> {
        if (target != null) requireNamespace(target)
        val result = if (target == null) sortedMapOf() else previous.toSortedMap().apply { remove(target) }
        return readCandidates(collect(folder, target), result)
    }

    /** The authoring CLI reads the submitted artifact and an optional set of installed dependencies. */
    fun readForTool(input: File, dependencies: File?): Map<String, UiPackage> {
        val artifact = input.toPath().toAbsolutePath().normalize()
        val id = artifact.fileName.toString().removeSuffix(".zip")
        requireNamespace(id)
        val candidates = if (dependencies == null) sortedMapOf() else collect(dependencies, null)
        val existing = candidates[id]?.toAbsolutePath()?.normalize()
        require(existing == null || existing == artifact) { "$id: input conflicts with an installed package" }
        candidates[id] = artifact
        return readCandidates(candidates, sortedMapOf(), tooling = true)
    }

    private fun collect(folder: File, target: String?): java.util.SortedMap<String, Path> {
        val candidates = sortedMapOf<String, Path>()
        val root = folder.toPath()
        if (Files.notExists(root, NOFOLLOW_LINKS)) return candidates
        require(Files.isDirectory(root, NOFOLLOW_LINKS)) { "$folder: expected a packs directory" }
        Files.newDirectoryStream(root).use { entries ->
            for (path in entries) {
                val name = path.fileName.toString()
                if (target != null && name != target && name != "$target.zip") continue
                if (name.startsWith('.')) continue
                val id = name.removeSuffix(".zip")
                requireNamespace(id)
                require(candidates.put(id, path) == null) { "$id: both directory and ZIP are present" }
                require(candidates.size <= maxPackages) { "At most $maxPackages UI packages" }
            }
        }
        return candidates
    }

    private fun readCandidates(candidates: Map<String, Path>, result: MutableMap<String,UiPackage>, tooling: Boolean = false): Map<String, UiPackage> {
        require(candidates.size + result.size <= maxPackages) { "At most $maxPackages UI packages" }
        var sourceBytes = result.values.sumOf { it.sourceBytes }
        val pending = linkedMapOf<String, UiPackageFiles>()
        for ((id, path) in candidates) {
            try {
                val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                val content = UiPackageFiles()
                when {
                    path.fileName.toString() == id && attributes.isDirectory -> content.readDirectory(path)
                    path.fileName.toString() == "$id.zip" && attributes.isRegularFile -> readUiPackageZip(path, content)
                    else -> error("Expected a regular $id.zip or a directory named $id")
                }
                pending[id] = content
                sourceBytes += content.files.values.sumOf { it.size.toLong() }
                require(sourceBytes <= maxSnapshotBytes) { "Package snapshot exceeds 64 MiB" }
            } catch (e: Exception) {
                throw IllegalArgumentException("$path: ${e.message}", e)
            }
        }
        // Only exported component definitions are embedded into consumers. Plain
        // asset dependencies keep their original snapshots on a targeted reload.
        val changed = pending.keys.toMutableSet()
        while (true) {
            val dependents = result.values.filter { pack ->
                pack.dependencies.keys.any { it in changed &&
                    (pack.library.imports[it]?.exports?.isNotEmpty() == true ||
                        pending[it]?.files?.keys?.any { path -> path.startsWith("components/") } == true) }
            }
            if (dependents.isEmpty()) break
            for (pack in dependents) {
                pending[pack.id] = pack.snapshot()
                result.remove(pack.id)
                changed.add(pack.id)
            }
        }
        val budget = ScreenBudget(result.values)
        val stack = linkedSetOf<String>()
        fun build(id: String): UiPackage {
            result[id]?.let { return it }
            require(stack.add(id)) { "Package dependency cycle: ${(stack.toList() + id).joinToString(" -> ")}" }
            val files = requireNotNull(pending[id]) { "missing dependency $id" }
            val pack = try {
                load(id, files, budget, tooling, ::build)
            } catch (e: Exception) {
                throw IllegalArgumentException("$id: ${e.message}", e)
            }
            result[id] = pack
            stack.remove(id)
            return pack
        }
        pending.keys.forEach { build(it) }
        validate(result)
        return Collections.unmodifiableMap(result)
    }

    /** Write the original authoring files as a ZIP. Install it as `<id>.zip` to load it. */
    fun export(pack: UiPackage, output: File) {
        val path = output.toPath().toAbsolutePath()
        val parent = Files.createDirectories(path.parent)
        val staging = Files.createTempFile(parent, ".lensui-", ".tmp")
        try {
            ZipOutputStream(Files.newOutputStream(staging)).use(pack::write)
            Files.move(staging, path, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(staging)
        }
    }

    private fun load(id: String, content: UiPackageFiles, budget: ScreenBudget,
                     tooling: Boolean, resolve: (String) -> UiPackage): UiPackage {
        val manifest = content.json("manifest.json")
        require(manifest.keys.all { it in setOf("format", "id", "version", "dependencies", "minLensUI") }) {
            "manifest.json: unexpected key"
        }
        require(manifest["format"] == "lensui/pack-v1") { "manifest.json: expected format lensui/pack-v1" }
        require(manifest["id"] == id) { "manifest.json: id must match $id" }
        if ("minLensUI" in manifest) LensVersion.requireAtLeast(manifest["minLensUI"], id)
        val version = manifest["version"]
        require(version is String && exactVersion.matches(version)) { "manifest.json: invalid version" }
        val dependencies = table(manifest, "dependencies").mapValues { (dependency, requirement) ->
            requireNamespace(dependency)
            require(requirement is String && (requirement == "*" || exactVersion.matches(requirement))) {
                "manifest.json: invalid version for dependency $dependency"
            }
            requirement
        }

        val imports = dependencies.mapValues { (dependency, version) ->
            val pack = resolve(dependency)
            require(version == "*" || pack.version == version) { "requires $dependency $version, found ${pack.version}" }
            pack.library
        }
        val artwork = linkedSetOf<UiAssetKey>()
        val artPaths = linkedMapOf<String, String>()
        val basenames = mutableSetOf<String>()
        for (path in content.files.keys.filter { it.startsWith("assets/") }.sorted()) {
            val filename = path.substringAfterLast('/')
            val skin = skinArtworkName.matchEntire(filename)
            if (skin != null) {
                val name = skin.groupValues[1]
                val flat = "skin.${skinRuntimeId(id, name)}.png"
                require(basenames.add("skin.$name")) { "$path: duplicate skin basename" }
                artwork += UiAssetKey(UiAssetKind.SKIN, name)
                artPaths[flat] = path
                continue
            }
            val (name, border, extension) = requireNotNull(artworkName.matchEntire(filename)) {
                "$path: invalid asset basename"
            }.destructured
            require(extension == "png" || border.isEmpty()) { "$path: border is only valid on PNG files" }
            require(basenames.add(name)) { "$path: duplicate asset basename $name" }
            val kind = when {
                extension == "ttf" -> UiAssetKind.FONT
                border.isNotEmpty() -> UiAssetKind.NINE
                else -> UiAssetKind.BITMAP
            }
            val flat = "$id.$filename"
            artwork += UiAssetKey(kind, name)
            artPaths[flat] = path
        }
        require(artwork.size <= maxArtwork) { "At most $maxArtwork assets per package" }

        val shared = if ("shared.json" in content.files) content.json("shared.json") else emptyMap()
        require(shared.keys.all { it in shareable }) { "shared.json: only theme, components and scripts are allowed" }
        validateTables(shared)
        ScreenScripts.parse(shared)

        val references = linkedSetOf<UiAssetReference>()
        val definitions = content.files.keys.filter { it.startsWith("components/") }.sorted()
        require(definitions.size <= maxDesignEntries) { "$id: too many components" }
        val library = ComponentLibrary(id, definitions.associate { path ->
            path.substringAfter('/').removeSuffix(".json") to content.json(path)
        }, table(shared, "theme"), imports)
        val examples = linkedMapOf<String, TreeScreen>()
        val screens = linkedMapOf<String, Map<*, *>>()
        val trees = linkedMapOf<String, TreeScreen>()
        val screenPaths = content.files.keys.filter { it.startsWith("screens/") }.sorted()
        require(screenPaths.size <= maxPackScreens) { "At most $maxPackScreens screens per package" }
        budget.addScreens(screenPaths.size)
        val nodesBefore = budget.nodes
        fun link(name: String, raw: Map<String, Any>): Map<String, Any> {
            val compiler = ComponentCompiler(library)
            val lowered = compiler.compile(raw)
            return ScreenAssets(compiler, name, lowered, references, budget).rewrite()
        }
        for ((key, definition) in library.exports) try {
            val sample = link(definition.name, definition.example())
            val tree = TreeParser.parse(sample)
            if (tooling) examples[key] = tree
        } catch (e: Exception) {
            throw IllegalArgumentException("components/$key.json: ${e.message}", e)
        }
        for (path in screenPaths) {
            val screenId = "$id:${path.removePrefix("screens/").removeSuffix(".json")}"
            val screen = content.json(path).toMutableMap()
            try {
                validateTables(screen)
                for (key in shareable) {
                    val inherited = table(shared, key)
                    if (inherited.isEmpty()) continue
                    val local = table(screen, key)
                    screen[key] = if (local.isEmpty()) inherited else inherited + local
                }
                checkDesignSize(screen)
                val qualified = link(screenId, screen)
                trees[screenId] = TreeParser.parse(qualified)
                screens[screenId] = qualified
            } catch (e: Exception) {
                throw IllegalArgumentException("$path: ${e.message}", e)
            }
        }
        return UiPackage(
            id, version, dependencies, screens, trees, artwork, references, budget.nodes - nodesBefore,
            content.files, content.directories, artPaths, library, examples
        )
    }

    private fun validateTables(raw: Map<String, Any>) {
        checkDesignSize(raw)
        for ((key, value) in table(raw, "theme")) {
            require(tokenId.matches(key) && (value is String || value is Number || value is Boolean)) {
                "Invalid theme token $key"
            }
        }
        for ((key, value) in table(raw, "components")) {
            require(packageId.matches(key) && value is Map<*, *> && "use" !in value) {
                "Invalid component $key"
            }
        }
        table(raw, "scripts")
    }

    private fun checkDesignSize(raw: Map<String, Any>) {
        for (key in listOf("theme", "components")) {
            require(table(raw, key).size <= maxDesignEntries) { "$key: at most $maxDesignEntries entries" }
        }
    }

    private fun validate(packs: Map<String, UiPackage>) {
        require(packs.size <= maxPackages) { "At most $maxPackages UI packages" }
        require(packs.values.sumOf { it.sourceBytes } <= maxSnapshotBytes) { "Package snapshot exceeds 64 MiB" }
        val finished = mutableSetOf<String>()
        val visiting = linkedSetOf<String>()
        fun visit(pack: UiPackage) {
            if (pack.id in finished) return
            require(visiting.add(pack.id)) { "Package dependency cycle: ${(visiting.toList() + pack.id).joinToString(" -> ")}" }
            for ((id, expected) in pack.dependencies) {
                val dependency = requireNotNull(packs[id]) { "${pack.id}: missing dependency $id" }
                require(expected == "*" || dependency.version == expected) {
                    "${pack.id}: requires $id $expected, found ${dependency.version}"
                }
                visit(dependency)
            }
            for ((scope, asset, path) in pack.references) {
                require(asset in packs[scope]?.artwork.orEmpty()) {
                    "$path: missing ${asset.kind.name.lowercase()} asset $scope:${asset.name}"
                }
            }
            visiting.remove(pack.id)
            finished.add(pack.id)
        }
        for ((id, pack) in packs) {
            require(id == pack.id) { "Snapshot key $id does not match package ${pack.id}" }
        }
        packs.values.forEach(::visit)
    }
}

private class ScreenBudget(previous: Collection<UiPackage>) {
    private var screens = previous.sumOf { it.screens.size }
    var nodes = previous.sumOf { it.expandedNodes }
        private set

    fun addScreens(count: Int) {
        screens += count
        require(screens <= maxSnapshotScreens) { "At most $maxSnapshotScreens screens in a package snapshot" }
    }

    fun addNode() {
        require(++nodes <= maxSnapshotNodes) { "At most $maxSnapshotNodes expanded nodes in a package snapshot" }
    }
}

private fun requireNamespace(id: String) {
    require(packageId.matches(id) && id !in reserved) { "Invalid or reserved package namespace: $id" }
}

@Suppress("UNCHECKED_CAST")
private fun table(raw: Map<String, Any>, key: String): Map<String, Any> =
    if (key !in raw) emptyMap()
    else (raw[key] as? Map<String, Any>) ?: error("$key: expected object")

/** Link assets against each node's author, including caller-owned slot content. */
private class ScreenAssets(
    private val compiler: ComponentCompiler,
    private val screenId: String,
    private val screen: Map<String, Any>,
    private val references: MutableSet<UiAssetReference>,
    private val budget: ScreenBudget
) {
    private val theme = table(screen, "theme")
    private val home = compiler.origin(screen)
    private val data = table(screen, "data")
    private val skinDefaults = linkedMapOf<String, String>()
    private var expanded = 0

    fun rewrite(): Map<String, Any> {
        val pages = table(screen, "pages")
        require(pages.size in 1..16) { "$screenId: invalid page count" }
        val rewritten = screen.toMutableMap()
        screen["font"]?.let { rewritten["font"] = qualify(it, UiAssetKind.FONT, "$screenId.font", home) }
        rewritten["pages"] = pages.mapValues { (page, node) ->
            rewriteNode(node, "$screenId.pages.$page", 1)
        }
        for (kind in listOf("modals", "popovers")) if (kind in screen) {
            rewritten[kind] = table(screen,kind).mapValues { (id, value) ->
                val def = value as? Map<*, *> ?: error("$screenId.$kind.$id: expected object")
                val content = requireNotNull(def["content"]) { "$screenId.$kind.$id: missing content" }
                def.entries.associate { it.key as String to requireNotNull(it.value) } +
                    ("content" to rewriteNode(content, "$screenId.$kind.$id.content", 1))
            }
        }
        if (skinDefaults.isNotEmpty()) rewritten["data"] = data + skinDefaults
        return rewritten
    }

    @Suppress("UNCHECKED_CAST")
    private fun rewriteNode(value: Any, path: String, depth: Int): Map<String, Any> {
        require(depth <= 12 && ++expanded <= 512) { "$path: tree budget exceeded" }
        budget.addNode()
        val node = value as? Map<String, Any> ?: error("$path: expected object")
        val origin = compiler.origin(node)
        fun effective(key: String): Any? {
            val raw = node[key]
            return if (raw is String && raw.startsWith('@')) {
                theme[raw.drop(1)] ?: error("$path.$key: unknown token $raw")
            } else raw
        }
        val rewritten = node.toMutableMap()
        when (effective("type")) {
            "icon" -> {
                val src = effective("src")
                if (src !is String || !binding.matches(src)) rewritten["src"] = qualify(src, UiAssetKind.BITMAP, "$path.src", origin)
            }
            "image" -> rewritten["src"] = qualify(effective("src"), UiAssetKind.BITMAP, "$path.src", origin)
            "nine" -> rewritten["src"] = qualify(effective("src"), UiAssetKind.NINE, "$path.src", origin)
            "player" -> effective("skin")?.let { value ->
                require(value is String) { "$path.skin: expected skin id" }
                val field = binding.matchEntire(value)?.groupValues?.get(1)
                if (field != null) {
                    val default = data[field] as? String
                    if (default?.startsWith("pack:") == true) skinDefaults[field] = skin(default, "$path.skin", home)
                } else if (':' in value) {
                    rewritten["skin"] = skin(value, "$path.skin", origin)
                }
            }
        }
        effective("font")?.let { rewritten["font"] = qualify(it, UiAssetKind.FONT, "$path.font", origin) }
        effective("children")?.let {
            val children = it as? List<*> ?: error("$path.children: expected array")
            rewritten["children"] = children.mapIndexed { index, child ->
                rewriteNode(requireNotNull(child), "$path.children[$index]", depth + 1)
            }
        }
        effective("template")?.let { rewritten["template"] = rewriteNode(it, "$path.template", depth + 1) }
        return if (node is TypedNode) node.rewrite(rewritten) else rewritten
    }

    private fun qualify(raw: Any?, kind: UiAssetKind, path: String, origin: ComponentLibrary): String {
        require(raw is String) { "$path: expected asset id" }
        if (kind == UiAssetKind.FONT && raw == PixelFont.ID) return raw
        val owner = raw.substringBefore(':', origin.id)
        val name = raw.substringAfter(':')
        reference(origin, owner, UiAssetKey(kind, name), path)
        return "$owner:$name"
    }

    // pack:pilot refers to the local PNG. common:pilot or pack:common:pilot names a dependency's PNG.
    // The flattened id is unique because neither author segment contains "__", and the last "__" is the separator.
    private fun skin(value: String, path: String, origin: ComponentLibrary): String {
        val authored = value.removePrefix("pack:")
        val owner = authored.substringBefore(':', origin.id)
        val name = authored.substringAfter(':')
        val flat = skinRuntimeId(owner, name)
        reference(origin, owner, UiAssetKey(UiAssetKind.SKIN, name), path)
        return "pack:$flat"
    }

    private fun reference(origin: ComponentLibrary, owner: String, asset: UiAssetKey, path: String) {
        require(packageId.matches(owner) && packageId.matches(asset.name)) { "$path: invalid asset id" }
        require(owner == origin.id || owner in origin.imports) { "$path: undeclared asset dependency $owner" }
        references += UiAssetReference(owner, asset, path)
    }
}

private fun skinRuntimeId(owner: String, name: String): String {
    require(packageId.matches(owner) && packageId.matches(name) && "__" !in owner && "__" !in name &&
        owner.length + name.length + 2 <= 48) { "Invalid or oversized pack skin id: $owner:$name" }
    return "${owner}__${name}"
}
