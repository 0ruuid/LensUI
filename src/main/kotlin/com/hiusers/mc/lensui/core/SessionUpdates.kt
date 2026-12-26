package com.hiusers.mc.lensui.core

/** Accumulates decoded patches until the next frame or an interaction that needs current data. */
internal class SessionUpdates {
    data class Update(val patch: Dataset?, val keys: Set<String?>)

    private var patch: Dataset? = null
    private val keys = linkedSetOf<String?>()
    private var pending = false

    fun add(update: Dataset?) {
        pending = true
        if (update != null) patch = patch?.merge(update) ?: update
    }

    fun invalidate(key: String?) {
        pending = true
        if (key == null) keys.clear()
        if (null !in keys) keys.add(key)
    }

    fun drain(): Update? {
        if (!pending) return null
        val update = Update(patch, keys.toSet())
        patch = null
        keys.clear()
        pending = false
        return update
    }
}
