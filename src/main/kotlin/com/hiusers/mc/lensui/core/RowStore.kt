package com.hiusers.mc.lensui.core

import java.time.Instant

internal enum class SortType { AUTO, STRING, NUMBER, DECIMAL, TIMESTAMP }
internal enum class RowOp { PATCH, REMOVE, APPEND, PREPEND, UPSERT }
internal data class RowEdit(val source: String, val op: RowOp, val rows: List<Row>)
internal data class RowChange(val ids: Set<String>, val fields: Set<String>, val structural: Boolean)
internal data class RowQuery(val needle: String, val exact: String, val descending: Boolean)

/** A view contains IDs, not stale copies of rows. Replacing a stock field is O(1)
 * regardless of the size of the sorted list. All mutations run on the owner. */
internal class RowStore(rows: List<Row>) {
    private val records = rows.associateByTo(LinkedHashMap()) { it.getValue("id") }
    private val order = records.keys.toMutableList()
    private val indices = mutableMapOf<String,Int>()
    private val keys = mutableMapOf<Pair<String,SortType>,MutableMap<String,Key>>()
    var parsed = 0L; private set
    var sorts = 0L; private set
    var scans = 0L; private set
    init { reindex() }
    private fun reindex() {
        indices.clear()
        order.forEachIndexed { i,id -> indices[id]=i }
    }
    inner class View(private val ids: List<String>) : AbstractList<Row>() {
        private val positions = if (ids === order) this@RowStore.indices else ids.withIndex().associate { it.value to it.index }
        override val size get() = ids.size
        override fun get(index: Int) = records.getValue(ids[index])
        fun position(id: String) = positions[id]
        fun find(id: String) = positions[id]?.let(::get)
    }
    val all = View(order)
    fun get(id: String) = records[id]
    private data class Key(val number: java.math.BigDecimal?, val text: String) : Comparable<Key> {
        override fun compareTo(other: Key): Int =
            compareValues(number,other.number).takeIf { it != 0 } ?: text.compareTo(other.text)
    }
    private fun key(text: String, type: SortType): Key {
        parsed++
        val numeric = when (type) {
            SortType.STRING -> null
            SortType.TIMESTAMP -> text.toLongOrNull()?.toBigDecimal()
                ?: runCatching { Instant.parse(text).toEpochMilli().toBigDecimal() }.getOrNull()
            SortType.AUTO, SortType.NUMBER, SortType.DECIMAL -> text.toBigDecimalOrNull()
        }
        return Key(numeric,text)
    }
    fun view(spec: RepeatSpec, query: RowQuery): View {
        val search = query.needle
        val exact = query.exact
        val ids = if (search.isBlank() && exact.isBlank()) order else {
            scans++
            order.filter { id ->
                val row = records.getValue(id)
                (exact.isEmpty() || row[spec.match?.column] == exact) &&
                    (search.isEmpty() || if (spec.searchFields.isEmpty()) row.values.any { it.contains(search,true) }
                    else spec.searchFields.any { row[it]?.contains(search,true) == true })
            }
        }
        val column = spec.sort ?: return View(ids)
        val cache = keys.getOrPut(column to spec.sortType) { HashMap() }
        for (id in ids) cache.getOrPut(id) { key(records.getValue(id)[column].orEmpty(),spec.sortType) }
        sorts++
        val comparator = compareBy<String> { cache.getValue(it) }
        return View(ids.sortedWith(if (query.descending) comparator.reversed() else comparator))
    }

    /** Plan the complete batch against only touched IDs before committing any row. */
    fun plan(edits: List<RowEdit>): () -> RowChange {
        val pending = linkedMapOf<String,Row?>()
        val front = mutableListOf<String>()
        val back = mutableListOf<String>()
        val removed = hashSetOf<String>()
        val fields = hashSetOf<String>()
        var size = records.size
        for (edit in edits) {
            val prepend = mutableListOf<String>()
            for (item in edit.rows) {
                val id = item.getValue("id")
                val old = if (pending.containsKey(id)) pending[id] else records[id]
                if (edit.op == RowOp.REMOVE) {
                    if (old != null) {
                        size--
                        pending[id] = null
                        removed += id
                        front.remove(id); back.remove(id)
                    }
                    continue
                }
                if (edit.op == RowOp.PATCH && old == null) continue
                if (old != null && edit.op in setOf(RowOp.APPEND,RowOp.PREPEND)) error("Duplicate row: $id")
                val next = if (old != null && edit.op == RowOp.PATCH) {
                    val visuals = (old.visuals() - item.keys) + item.visuals()
                    VisualRow(visuals).apply { putAll(old); putAll(item) }
                } else item
                require(next.size <= 64) { "Too many columns: $id" }
                if (old == next && old.visuals() == next.visuals()) continue
                if (old == null) {
                    require(++size <= 10000) { "At most 10000 resident rows" }
                    if (edit.op == RowOp.PREPEND) prepend += id else back += id
                }
                fields.addAll(item.keys - "id")
                if (old != null && edit.op == RowOp.UPSERT) fields.addAll(old.keys - next.keys)
                pending[id] = next
            }
            front.addAll(0,prepend)
        }
        return {
            val structural = removed.isNotEmpty() || front.isNotEmpty() || back.isNotEmpty()
            for ((id,next) in pending) {
                if (next == null) records.remove(id) else records[id] = next
                for ((column,cache) in keys) if (next == null || column.first in fields) cache.remove(id)
            }
            if (structural) {
                order.removeAll(removed)
                order.addAll(0,front)
                order.addAll(back)
                reindex()
            }
            RowChange(pending.keys.toSet(),fields,structural)
        }
    }
}
