package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.LensEventType.*
import com.hiusers.mc.lensui.LensNavigation
import com.hiusers.mc.lensui.core.TreeState

/** API, Kether and component actions must all pass through the same navigation gate. */
internal class NavigationController(
    private val session: ScreenSession,
    private val state: TreeState,
    private val enter: () -> Unit,
    private val ready: () -> Unit
) : LensNavigation {
    private data class Change(val from: String, val mode: String)
    private var pending: Change? = null
    private var dispatching = false

    init {
        state.allowNavigate = ::approve
    }

    private fun approve(mode: String, target: String): Boolean {
        if (dispatching || pending != null) return false
        dispatching = true
        try {
            val from = state.page
            if (!session.event(NAVIGATE, before = true, action = mode, old = from, next = target) ||
                !session.event(PAGE_LEAVE, before = true, next = target) ||
                !session.event(PAGE_ENTER, before = true, next = target)) return false
            pending = Change(from, mode)
            return true
        } finally {
            dispatching = false
        }
    }

    override fun push(page: String) = navigate("page", page)
    override fun replace(page: String) = navigate("replace", page)
    override fun reset(page: String) = navigate("reset", page)
    override fun back() = navigate("back", "")

    fun navigate(mode: String, target: String): Boolean {
        if (!session.active() || dispatching || pending != null ||
            mode != "back" && target !in state.bindings.screen.pages) return false
        session.applyUpdates()
        if (!session.isOpen || !state.navigate(mode, target)) return false
        return commit()
    }

    /** A click commits only after TreeState has switched layout and history. */
    fun commit(): Boolean {
        val change = pending ?: return false
        pending = null
        dispatching = true
        try {
            enter()
            if (session.isOpen) session.event(PAGE_LEAVE, page = change.from, next = state.page)
            if (session.isOpen) session.event(PAGE_ENTER, old = change.from)
            if (session.isOpen) session.event(NAVIGATE, action = change.mode, old = change.from, next = state.page)
            if (session.isOpen) {
                session.sound("page")
                ready()
            }
            return true
        } finally {
            dispatching = false
        }
    }
}
