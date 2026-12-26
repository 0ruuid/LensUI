package com.hiusers.mc.lensui.official

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Bootstrap is deliberately separate from the loader. Reload, export, and deletion stay ordinary pack operations. */
internal object OfficialPacks {
    val ids = listOf("augments","profile","skills")

    fun seed(root: File, enabled: (String) -> Boolean, resource: (String) -> InputStream) {
        val packs = root.resolve("packs").toPath()
        Files.createDirectories(packs)
        require(Files.isDirectory(packs, NOFOLLOW_LINKS)) { "Invalid packs directory" }
        for (id in ids) {
            val marker = root.resolve(".installed-$id").toPath()
            if (!enabled(id) || Files.exists(marker, NOFOLLOW_LINKS)) continue
            val target = packs.resolve("$id.zip")
            if (!Files.exists(target, NOFOLLOW_LINKS) && !Files.exists(packs.resolve(id), NOFOLLOW_LINKS)) {
                val temp = Files.createTempFile(packs, ".$id-", ".tmp")
                try {
                    resource("official/$id.zip").use { input -> Files.newOutputStream(temp).use { input.copyTo(it) } }
                    Files.move(temp,target) // Never replace a user file, even if created during extraction.
                } finally {
                    Files.deleteIfExists(temp)
                }
            }
            Files.createFile(marker)
        }
    }
}
