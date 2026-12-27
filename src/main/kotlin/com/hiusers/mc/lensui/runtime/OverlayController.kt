package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.*
import com.hiusers.mc.lensui.LensEventType.*
import com.hiusers.mc.lensui.LensOverlayReason.*
import com.hiusers.mc.lensui.core.*
import java.util.function.Consumer
import java.util.logging.Level
import java.util.logging.Logger

/** Handles live only on the player owner thread. The stack owns no Bukkit objects. */
internal class OverlayController(
    private val session: ScreenSession, private val stack: OverlayStack,
    private val focus: FocusController, private val log: Logger,
    private val scopeFactory: () -> SessionScope, private val owner: () -> Unit
) : LensOverlays {
    private val handles = linkedMapOf<Long, Handle>()
    private var clearing = false
    override val depth: Int get() { owner(); return stack.layers.size }
    override fun top(): LensOverlay? { owner(); return handles[stack.top?.instance] }

    private inner class Handle(val layer: OverlayLayer) : LensOverlay {
        override val id = layer.spec.id
        override val instanceId = layer.instance
        override val kind = layer.spec.kind
        override val scope = scopeFactory()
        override val isOpen get() = session.isOpen && layer.result == null && instanceId in handles
        override val values get(): Map<String, String> { owner(); return layer.tree.values.toMap() }
        private val listeners = mutableListOf<Consumer<LensOverlayResult>>()
        private var delivered: LensOverlayResult? = null

        override fun update(values: Map<String, *>): Boolean {
            owner()
            if (!isOpen) return false
            layer.tree.refresh(snapshots(values))
            session.repaint()
            return true
        }

        override fun onResult(listener: Consumer<LensOverlayResult>): LensOverlay {
            owner()
            val result = delivered
            if (result == null) listeners += listener else notify(listener, result)
            return this
        }

        private fun notify(listener: Consumer<LensOverlayResult>, result: LensOverlayResult) {
            try { listener.accept(result) } catch (failure: Exception) {
                log.log(Level.WARNING, "LensUI overlay $id result callback failed", failure)
            }
        }

        fun deliver(result: LensOverlayResult) {
            delivered = result
            val callbacks = listeners.toList()
            listeners.clear()
            callbacks.forEach { notify(it, result) }
        }

        override fun resolve(value: String): Boolean {
            owner()
            require(value.matches(Regex("[a-z][a-z0-9_-]{0,47}"))) { "Invalid overlay result" }
            return layer === stack.top && close(RESOLVED, value)
        }

        override fun close(): Boolean {
            owner()
            return layer === stack.top && close(DISMISSED)
        }
    }

    override fun show(kind: LensOverlayKind, id: String, options: LensOverlayOptions) = open(kind,id,options,null)

    private fun open(kind: LensOverlayKind, id: String, options: LensOverlayOptions, source: String?): LensOverlay {
        owner()
        check(!clearing && session.state in setOf(LensState.ACTIVE, LensState.EDITING)) { "Session is not active" }
        val prior = stack.generation
        session.applyUpdates()
        check(session.isOpen && stack.generation == prior)
        val layer = stack.push(kind,id,options,snapshots(options.fields),source)
        val handle = Handle(layer)
        handles[layer.instance] = handle
        layer.tree.allowValue = { node,old,next -> session.event(VALUE_CHANGE,node.id,true,old=old,next=next) }
        focus.suspendEditor()
        session.layerChanged()
        session.event(OVERLAY_OPEN, action = id, layer = layer)
        return handle
    }

    fun action(action: String, source: String?) {
        val id = action.substringAfter(':')
        when (val mode = action.substringBefore(':')) {
            "modal", "popover" -> {
                val kind = if (mode == "modal") LensOverlayKind.MODAL else LensOverlayKind.POPOVER
                try { open(kind, id, LensOverlayOptions(), source) }
                catch (failure: IllegalStateException) { log.fine("LensUI $action refused: ${failure.message}") }
                catch (failure: IllegalArgumentException) { log.warning("LensUI $action: ${failure.message}") }
            }
            "dismiss", "close" -> close(DISMISSED)
            "resolve" -> close(RESOLVED, id)
            "back" -> close(BACK)
            "page" -> session.push(id)
            "replace" -> session.replace(id)
            "reset" -> session.reset(id)
        }
    }

    override fun closeTop() = close(DISMISSED)
    override fun closeAll() { owner(); clear(DISMISSED) }

    fun close(reason: LensOverlayReason, value: String? = null): Boolean {
        owner()
        val layer = stack.top ?: return false
        if (clearing || layer.result != null || !session.isOpen) return false
        val generation = stack.generation
        if (!session.event(OVERLAY_CLOSE, before = true, action = layer.spec.id, next = value) ||
            generation != stack.generation) return false
        if (!stack.beginClose(reason,value)) return false
        focus.suspendEditor()
        session.layerChanged()
        if (layer.spec.screen.exit.duration == 0) pop(null)
        return true
    }

    fun tick() {
        if (handles.isEmpty()) return
        for (handle in handles.values.toList()) if (handle.isOpen) handle.scope.tick()
        validate()
    }

    fun validate() {
        if (clearing || !session.isOpen) return
        val problem = stack.invalid() ?: return
        clear(problem.second, problem.first)
    }

    fun afterFrame() {
        val layer = stack.top ?: return
        if (layer.result != null && layer.tree.finished) pop(null)
        validate()
    }

    private fun pop(forced: LensOverlayReason?, retired: Boolean = false) {
        val layer = stack.pop()
        val originPage = layer.parent.page
        val generation = stack.generation
        val handle = handles.remove(layer.instance) ?: return
        val reason = forced ?: if (layer.result?.confirmed == true && !layer.validSource()) SOURCE_CHANGED else null
        val result = if (reason == null) checkNotNull(layer.result) else LensOverlayResult(
            layer.spec.id, layer.instance, reason, null,
            if (retired) emptyMap() else java.util.Collections.unmodifiableMap(layer.tree.values.toMap()), layer.rowId)
        handle.scope.dispose(retired)
        if (retired) return
        session.forgetLayer(layer.instance)
        if (session.isOpen) {
            session.layerChanged()
            if (!clearing) focus.resumeEditor()
            session.event(OVERLAY_CLOSE,action = layer.spec.id,layer = layer, result = result)
            if (session.isOpen && result.reason == RESOLVED)
                session.event(OVERLAY_RESULT,action = layer.spec.id,next = result.value,layer = layer,result = result)
        }
        handle.deliver(result)
        val action = layer.spec.confirm
        if (!session.isOpen || !result.confirmed || action == null || layer.source == null ||
            stack.generation != generation || stack.current !== layer.parent || layer.parent.page != originPage) return
        session.applyUpdates()
        if (!session.isOpen || stack.current !== layer.parent || !layer.validSource()) return
        session.emit(session.pageId,layer.source,action,result.values,layer.rowId)
    }

    fun clear(reason: LensOverlayReason, through: OverlayLayer? = null, retired: Boolean = false) {
        if (clearing || stack.top == null) return
        clearing = true
        try {
            if (!retired && session.isOpen) focus.suspendEditor()
            while (stack.top != null) {
                val layer = stack.top
                pop(reason, retired)
                if (through === layer) break
            }
        } finally { clearing = false }
        if (!retired && session.isOpen && reason != NAVIGATION) focus.resumeEditor()
    }
}
