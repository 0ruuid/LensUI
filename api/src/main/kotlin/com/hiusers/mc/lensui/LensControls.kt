package com.hiusers.mc.lensui

import java.util.function.Consumer
import java.util.function.Supplier

interface LensData {
    fun update(key: String, value: Any)
    fun update(values: Map<String, *>)
    fun set(key: String, value: Any) = update(key, value)
    fun patchRow(source: String, id: String, fields: Map<String, *>)
    fun removeRow(source: String, id: String)
    fun appendRows(source: String, rows: List<Map<String, *>>)
    fun prependRows(source: String, rows: List<Map<String, *>>)
    fun upsertRow(source: String, row: Map<String, *>)
    fun replaceRows(source: String, rows: List<Map<String, *>>) = update(source, rows)
    fun clearRows(source: String) = replaceRows(source, emptyList())
    fun batch(changes: Consumer<LensData>)
    fun revision(source: String): Long
}

interface LensNavigation {
    fun push(page: String): Boolean
    fun replace(page: String): Boolean
    fun reset(page: String): Boolean
    fun back(): Boolean
}
interface LensComponent {
    val id: String
    val visible: Boolean
    val value: String?
    fun focus(): Boolean
    fun scrollTo(offset: Int): Boolean
}
fun interface LensComponents { operator fun get(id: String): LensComponent }
fun interface LensTask : AutoCloseable {
    fun cancel()
    override fun close() = cancel()
}
interface LensScope {
    fun delay(ticks: Int, task: Consumer<LensSession>): LensTask
    fun <T> async(work: Supplier<T>, thenOnOwner: Consumer<T>): LensTask
    fun onClose(task: Runnable): LensSubscription
}
