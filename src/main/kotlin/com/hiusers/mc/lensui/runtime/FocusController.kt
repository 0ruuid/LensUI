package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.LensEventType.*
import com.hiusers.mc.lensui.core.Node
import org.bukkit.entity.Player

/** The editor exists on the client only. Never put an anvil or a placeholder in the real inventory. */
internal class FocusController(
    private val session: ScreenSession,
    private val view: TreeView,
    private val port: InputPort,
    private val player: Player
) {
    private val state get() = view.state
    private var editing: Node? = null

    fun focus(key: String): Boolean {
        if (!session.active() || !view.stack.acceptsInput) return false
        val effect = state.focusField(key) ?: return false
        begin(effect.value)
        return true
    }

    fun begin(value: String) {
        val id = state.field ?: return
        editing = state.layout.node(id)
        port.beginEditor(value)
        val editor = port.window
        if (!session.event(FOCUS, id) || port.window != editor ||
            !session.event(INPUT_START, id, next = value) || port.window != editor) return
        view.render(true, true)
        session.editorRendered(false)
    }

    fun rename(raw: String) {
        val tree = state
        val field = tree.field ?: return
        val text = raw.take(50).filter { it >= ' ' && it != '§' && it != '\u007f' }
            .dropLastWhile { it.isHighSurrogate() }
        val old = state.values[field]
        if (old == text || !session.event(INPUT_CHANGE, field, true, old = old, next = text) ||
            !session.event(VALUE_CHANGE, field, true, old = old, next = text)) return
        if (state !== tree || tree.field != field) return
        session.activity()
        view.change(text)
        if (session.event(INPUT_CHANGE, field, old = old, next = text))
            session.event(VALUE_CHANGE, field, old = old, next = text)
    }

    fun finish(apply: Boolean) {
        val editor = port.window
        if (editor < 0) return
        session.activity()
        session.applyUpdates()
        if (!session.isOpen || editor != port.window) return
        port.window = -1
        view.finish(apply)
        port.endEditor(editor, apply, view.pointer)
        view.pointer.reset()
        view.render(true, false)
        player.updateInventory()
        port.maskHands()
        session.editorRendered(true)
        val node = editing
        editing = null
        val origin = state
        session.event(if (apply) INPUT_SUBMIT else INPUT_CANCEL, node?.id, next = state.values[node?.id])
        if (session.isOpen && state === origin) session.event(BLUR, node?.id)
        if (node != null && session.isOpen && state === origin) session.fire(if (apply) "submit" else "cancel", node)
    }

    /** Preserve the draft and its cancellation backup on the covered TreeState. */
    fun suspendEditor() {
        if (port.window < 0) return
        val editor = detach()
        port.endEditor(editor, true, view.pointer)
        view.pointer.reset()
    }

    fun resumeEditor() {
        val field = state.field ?: return
        if (state.layout.node(field)?.enabled != true) {
            state.finish(false)
            return
        }
        editing = state.layout.node(field)
        port.beginEditor(state.values[field].orEmpty())
    }

    fun detach(): Int {
        editing = null
        return port.window.also { port.window = -1 }
    }
}
