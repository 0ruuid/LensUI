package com.hiusers.mc.lensui.core

/** Accumulates decoded patches until the next frame or an interaction that needs current data. */
internal class SessionUpdates {
    data class Update(val patch: Dataset?, val keys: Set<String?>, val edits: List<RowEdit>)

    private var patch: Dataset? = null
    private val keys = linkedSetOf<String?>()
    private val edits = mutableListOf<RowEdit>()
    private var pending = false

    fun add(update: Dataset?) {
        pending = true
        if (update != null) {
            edits.removeAll { it.source in update.lists || it.source in update.fields }
            patch = patch?.merge(update) ?: update
        }
    }

    fun edit(op: RowEdit) { pending=true; edits += op }

    fun merge(other: SessionUpdates) {
        other.drain()?.let { batch ->
            add(batch.patch)
            batch.edits.forEach(::edit)
            batch.keys.forEach(::invalidate)
        }
    }

    fun invalidate(key: String?) {
        pending = true
        if (key == null) keys.clear()
        if (null !in keys) keys.add(key)
    }

    fun drain(): Update? {
        if (!pending) return null
        val update = Update(patch, keys.toSet(), edits.toList())
        patch = null
        edits.clear()
        keys.clear()
        pending = false
        return update
    }
}
