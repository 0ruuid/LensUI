package com.hiusers.mc.lensui.core

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken

/** Strict wire format for generated documents. Do not coerce integer fields to Double or silently replace keys. */
internal object ScreenJson {
    // Gson 2.10 on older Paper defaults to non-lenient parsing but has no Strictness class.
    private val strict = JsonReader::class.java.methods.firstOrNull { it.name == "setStrictness" }
    private val mode = strict?.parameterTypes?.single()?.enumConstants?.first { it.toString() == "STRICT" }

    fun parse(source: String): Map<*, *> = JsonReader(source.reader()).use { reader ->
        strict?.invoke(reader,mode)
        val root = read(reader, 0) as? Map<*, *> ?: error("Expected JSON object")
        require(reader.peek() == JsonToken.END_DOCUMENT) { "Unexpected trailing content" }
        root
    }

    private fun read(r: JsonReader, depth: Int): Any {
        require(depth <= 48) { "Too deeply nested: ${r.path}" }
        return when (r.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                val fields = linkedMapOf<String, Any>()
                r.beginObject()
                while (r.hasNext()) {
                    val key = r.nextName()
                    require(key !in fields) { "Duplicate JSON key: ${r.path}" }
                    fields[key] = read(r, depth+1)
                }
                r.endObject()
                fields
            }
            JsonToken.BEGIN_ARRAY -> {
                val values = mutableListOf<Any>()
                r.beginArray()
                while (r.hasNext()) values.add(read(r, depth+1))
                r.endArray()
                values
            }
            JsonToken.STRING -> r.nextString()
            JsonToken.BOOLEAN -> r.nextBoolean()
            JsonToken.NUMBER -> {
                val raw = r.nextString()
                raw.toIntOrNull() ?: raw.toLongOrNull() ?: raw.toDouble().also {
                    require(it.isFinite()) { "Number outside finite range: ${r.path}" }
                }
            }
            else -> error("Unexpected ${r.peek()} at ${r.path}; omit unused fields instead of using null")
        }
    }
}
