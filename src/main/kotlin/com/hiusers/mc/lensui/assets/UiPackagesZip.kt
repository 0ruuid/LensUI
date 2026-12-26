package com.hiusers.mc.lensui.assets

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.ZipEntry.DEFLATED
import java.util.zip.ZipEntry.STORED

private const val archiveLimit = 40 * 1024 * 1024
private const val endSignature = 0x06054b50
private const val centralSignature = 0x02014b50
private const val localSignature = 0x04034b50
private const val descriptorSignature = 0x08074b50
private const val endLength = 22
private const val centralLength = 46
private const val localLength = 30
private const val dataDescriptor = 0x0008
private const val utf8 = 0x0800

internal fun readUiPackageZip(path: Path, files: UiPackageFiles) {
    val bytes = Files.newInputStream(path, NOFOLLOW_LINKS).use { it.readNBytes(archiveLimit + 1) }
    require(bytes.size <= archiveLimit) { "ZIP exceeds 40 MiB" }
    UiPackageZip(bytes).read(files)
}

/** The central directory carries file types. Check it against local records before decoding entry data. */
private class UiPackageZip(private val bytes: ByteArray) {
    private val zip = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)

    private data class Entry(
        val name: String, val flags: Int, val method: Int, val crc: Long,
        val packed: Int, val size: Long, val offset: Int
    )

    fun read(files: UiPackageFiles) {
        val end = (bytes.size - endLength downTo maxOf(0, bytes.size - endLength - 65535)).firstOrNull {
            zip.getInt(it) == endSignature && it + endLength + u16(it + 20) == bytes.size
        } ?: error("Missing or truncated ZIP end record")
        val count = u16(end + 10)
        require(u16(end + 4) == 0 && u16(end + 6) == 0 && u16(end + 8) == count) { "Split ZIP is unsupported" }
        require(count in 1..maxUiPackageEntries) { "Invalid ZIP entry count" }
        val offset = u32(end + 16)
        require(offset + u32(end + 12) == end.toLong()) { "Invalid ZIP central directory bounds" }
        val centralStart = offset.toInt()
        var position = centralStart
        val entries = ArrayList<Entry>(count)
        repeat(count) {
            require(position + centralLength <= end && zip.getInt(position) == centralSignature) {
                "Invalid ZIP central directory record"
            }
            val names = u16(position + 28)
            val extras = u16(position + 30)
            val nameAt = position + centralLength
            val next = nameAt + names + extras + u16(position + 32)
            require(names in 1..513 && next <= end && u16(position + 34) == 0) { "Invalid ZIP entry metadata" }
            val name = bytes.decodeToString(nameAt, nameAt + names, throwOnInvalidSequence = true)
            val directory = name.endsWith('/')
            val attributes = u32(position + 38)
            val unixKind = ((attributes ushr 16) and 0xf000).toInt()
            require(unixKind == 0 || unixKind == (if (directory) 0x4000 else 0x8000)) {
                "$name: unsupported ZIP file type"
            }
            require(attributes and 0x0400L == 0L && (directory || attributes and 0x10L == 0L)) {
                "$name: invalid ZIP file attributes"
            }
            checkExtras(nameAt + names, extras, name)

            val method = u16(position + 10)
            val flags = u16(position + 8)
            val supported = when (method) {
                DEFLATED -> flags and (utf8 or dataDescriptor or 6) == flags
                STORED -> flags and utf8 == flags
                else -> false
            }
            require(supported) { "$name: unsupported ZIP compression or flags" }
            val local = u32(position + 42)
            val packed = u32(position + 20)
            require(local < centralStart && packed <= centralStart) { "$name: invalid ZIP entry bounds" }
            entries += Entry(name, flags, method, u32(position + 16), packed.toInt(), u32(position + 24), local.toInt())
            position = next
        }
        require(position == end) { "Unexpected ZIP central directory data" }
        entries.sortBy { it.offset }
        require(entries.first().offset == 0) { "Unexpected ZIP prefix" }
        for ((index, entry) in entries.withIndex()) {
            val limit = entries.getOrNull(index + 1)?.offset ?: centralStart
            val start = validateLocal(entry, limit)
            files.add(entry.name, entry.size) { size -> decode(entry, start, size) }
        }
    }

    private fun validateLocal(entry: Entry, limit: Int): Int {
        val (name, flags, method, crc, packed, size, offset) = entry
        require(offset + localLength <= limit && zip.getInt(offset) == localSignature &&
            flags == u16(offset + 6) && method == u16(offset + 8)) { "$name: invalid ZIP local header" }
        val names = u16(offset + 26)
        val extras = u16(offset + 28)
        val nameAt = offset + localLength
        val start = nameAt + names + extras
        val end = start + packed
        require(end <= limit && bytes.decodeToString(nameAt, nameAt + names, throwOnInvalidSequence = true) == name) {
            "$name: inconsistent ZIP local path or size"
        }
        checkExtras(nameAt + names, extras, name)
        val hasDescriptor = flags and dataDescriptor != 0
        fun matches(at: Int, expected: Long): Boolean =
            u32(at) == expected || (hasDescriptor && u32(at) == 0L)
        require(matches(offset + 14, crc) && matches(offset + 18, packed.toLong()) && matches(offset + 22, size)) {
            "$name: inconsistent ZIP local checksum or sizes"
        }
        if (hasDescriptor) {
            val descriptor = when (limit - end) {
                12 -> end
                16 -> (end + 4).also { require(zip.getInt(end) == descriptorSignature) { "$name: invalid ZIP descriptor signature" } }
                else -> error("$name: invalid ZIP descriptor length")
            }
            require(u32(descriptor) == crc && u32(descriptor + 4) == packed.toLong() && u32(descriptor + 8) == size) {
                "$name: inconsistent ZIP descriptor"
            }
        } else {
            require(end == limit) { "$name: unexpected data after ZIP entry" }
        }
        return start
    }

    private fun checkExtras(start: Int, length: Int, name: String) {
        // ZIP64 and Unix link metadata outside the central file type are unsupported.
        var current = start
        val end = start + length
        while (current < end) {
            require(current + 4 <= end) { "$name: truncated ZIP extra field" }
            val tag = u16(current)
            require(tag != 0x0001 && tag != 0x000d && tag != 0x756e && tag != 0x7075) {
                "$name: unsupported ZIP extra field"
            }
            current += 4 + u16(current + 2)
            require(current <= end) { "$name: truncated ZIP extra field value" }
        }
    }

    private fun decode(entry: Entry, start: Int, size: Int): ByteArray {
        val data = if (entry.method == STORED) {
            require(entry.packed == size) { "${entry.name}: invalid stored ZIP size" }
            bytes.copyOfRange(start, start + size)
        } else {
            val inflater = Inflater(true)
            try {
                inflater.setInput(bytes, start, entry.packed)
                val output = ByteArray(size)
                var count = 0
                while (count < size && !inflater.finished()) {
                    val read = inflater.inflate(output, count, size - count)
                    require(read > 0 || inflater.finished()) { "${entry.name}: incomplete deflate stream" }
                    count += read
                }
                if (count == size && !inflater.finished()) {
                    require(inflater.inflate(ByteArray(1)) == 0) { "${entry.name}: deflate exceeds declared size" }
                }
                require(count == size && inflater.finished() && inflater.remaining == 0) {
                    "${entry.name}: invalid deflate stream length"
                }
                output
            } finally {
                inflater.end()
            }
        }
        require(CRC32().apply { update(data) }.value == entry.crc) { "${entry.name}: ZIP CRC mismatch" }
        return data
    }

    private fun u16(at: Int): Int = zip.getShort(at).toInt() and 0xffff
    private fun u32(at: Int): Long = Integer.toUnsignedLong(zip.getInt(at))
}
