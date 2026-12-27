package com.hiusers.mc.lensui.assets

import com.hiusers.mc.lensui.core.ScreenJson
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

internal const val maxUiPackageEntries = 512
internal const val maxUiPackageBytes = 32 * 1024 * 1024
private const val maxJson = 512 * 1024
private const val maxAsset = 16 * 1024 * 1024
private val segment = Regex("[a-z][a-z0-9_-]{0,47}")
private val screenFile = Regex("[a-z][a-z0-9_-]{0,47}\\.json")
private val assetFile = Regex("[a-z][a-z0-9_-]{0,47}(?:\\.[a-z0-9_-]{1,48})?\\.(?:png|ttf)")

internal class UiPackageFiles {
    private val paths = mutableSetOf<String>()
    private var size = 0L
    val files = linkedMapOf<String, ByteArray>()
    val directories = linkedSetOf<String>()

    fun readDirectory(root: Path) {
        val realRoot = root.toRealPath()
        fun scan(folder: Path) {
            Files.newDirectoryStream(folder).use { children ->
                for (child in children) {
                    val path = root.relativize(child).joinToString("/")
                    val attributes = Files.readAttributes(child, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                    require(attributes.isDirectory || attributes.isRegularFile) { "$path: expected a regular file or directory" }
                    require(child.toRealPath() == realRoot.resolve(path)) { "$path: not inside the package" }
                    if (attributes.isDirectory) {
                        add("$path/", 0) { byteArrayOf() }
                        scan(child)
                    } else {
                        add(path, attributes.size()) { expected ->
                            Files.newInputStream(child, NOFOLLOW_LINKS).use { it.readNBytes(expected + 1) }
                        }
                    }
                }
            }
        }
        scan(root)
    }

    fun add(path: String, declaredSize: Long, read: (Int) -> ByteArray) {
        val directory = path.endsWith('/')
        val name = path.removeSuffix("/")
        require(name.length <= 512) { "Entry path is too long" }
        val parts = name.split('/')
        val limit = if (directory) {
            require(name == "screens" || name == "components" || assetFolders(parts)) { "Unexpected package directory: $path" }
            0
        } else when {
            name == "manifest.json" || name == "LICENSE" -> 64 * 1024
            name == "shared.json" -> maxJson
            parts.size == 2 && parts[0] in setOf("screens", "components") && screenFile.matches(parts[1]) -> maxJson
            assetFolders(parts.dropLast(1)) && assetFile.matches(parts.last()) -> maxAsset
            else -> error("Unexpected package file: $path")
        }
        require(paths.add(name)) { "Duplicate package path: $path" }
        require(paths.size <= maxUiPackageEntries) { "At most $maxUiPackageEntries package entries" }
        require(declaredSize in (if (directory) 0L else 1L)..limit.toLong()) { "$path: invalid entry size" }
        size += declaredSize
        require(size <= maxUiPackageBytes) { "Package exceeds 32 MiB uncompressed" }
        val bytes = read(declaredSize.toInt())
        require(bytes.size.toLong() == declaredSize) { "$path: entry size changed while reading" }
        if (directory) directories += name else files[name] = bytes
    }

    @Suppress("UNCHECKED_CAST")
    fun json(path: String): Map<String, Any> {
        val bytes = requireNotNull(files[path]) { "Missing $path" }
        return try {
            ScreenJson.parse(bytes.decodeToString(throwOnInvalidSequence = true)) as Map<String, Any>
        } catch (e: Exception) {
            throw IllegalArgumentException("$path: ${e.message}", e)
        }
    }

    private fun assetFolders(parts: List<String>): Boolean =
        parts.size in 1..9 && parts[0] == "assets" && parts.drop(1).all(segment::matches)
}
