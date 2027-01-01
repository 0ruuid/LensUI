package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.*
import com.hiusers.mc.lensui.LensEventType.*
import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.script.KetherRuntime

/** Owner-thread gestures. Never act on a row that differs from the presented frame. */
internal class InteractionController(
    private val session: ScreenSession,
    private val view: TreeView,
    private val scripts: KetherRuntime,
    private val focus: FocusController,
    private val navigator: NavigationController
) {
    private val age get() = session.age
    private val cooldowns = Cooldowns()
    private var lastTarget: String? = null
    private var lastTargetTick = -100
    private var hovered: String? = null
    private var drag: LensButton? = null
    private var dragTarget: String? = null
    private var jumping = false
    private val scrolling = mutableMapOf<String, Int>()
    val dragging get() = drag != null

    fun reset() {
        hovered = null
        drag = null
        dragTarget = null
        jumping = false
        lastTarget = null
        scrolling.clear()
    }

    fun jump(down: Boolean) {
        if (jumping == down) return
        jumping = down
        pan(PanSource.JUMP, LensButton.JUMP, down)
    }

    fun pan(source: PanSource, button: LensButton, down: Boolean) {
        val state = view.state
        val hit = state.focus()
        if (down && hit != null && !session.accepts(hit.node)) return
        if (!state.pan(source, down)) return
        if (down) {
            dragTarget = hit?.let { p -> (p.parents + p.node.id).lastOrNull { state.layout.node(it)?.type == Kind.CANVAS } }
            drag = button
            session.event(DRAG_START, dragTarget, button = button)
        }
        session.activity()
    }

    fun trackPointer() {
        val state = view.state
        val page = state.page
        val target = state.focus()?.node?.id
        if (target != hovered) {
            hovered?.let { session.event(HOVER_LEAVE, it) }
            if (!session.isOpen || state.page != page) return
            hovered = target
            target?.let {
                state.layout.node(it)?.takeIf { n -> n.enabled }?.let { n -> session.sound("hover",n) }
                session.event(HOVER_ENTER, it)
            }
        }
        if (!session.isOpen || state.page != page) return
        if (state.canvases.dragging || state.draggingScrollbar) {
            if (drag == null) {
                drag = LensButton.LEFT
                dragTarget = state.draggedScrollbarId
                session.event(DRAG_START, dragTarget, button = drag)
            }
            if (session.isOpen && state.page == page) session.event(DRAG, dragTarget, button = drag)
        } else if (drag != null) {
            session.event(DRAG_END, dragTarget, button = drag)
            drag = null
            dragTarget = null
        }
    }

    fun observeScroll(previous: Map<String, Int>) {
        val state = view.state
        val page = state.page
        fun active() = session.isOpen && state.page == page
        for ((key, limit) in state.layout.limits) {
            val old = previous[key] ?: continue
            val offset = state.offset(key)
            if (old == offset) continue
            if (scrolling.put(key, age) == null) session.event(SCROLL_START, key)
            if (!active()) return
            session.event(SCROLL, key, old = old.toString(), next = offset.toString(), button = LensButton.WHEEL)
            if (!active()) return
            if (offset == 0) session.event(REACH_START, key)
            if (active() && offset == limit) session.event(REACH_END, key)
            if (!active()) return
        }
        if (scrolling.isEmpty()) return
        for (id in scrolling.keys.toList()) {
            val since = scrolling[id] ?: continue
            if (id in state.layout.limits && age - since < 3) continue
            scrolling.remove(id)
            session.event(SCROLL_END, id)
            if (!active()) return
        }
    }

    fun wheel(by: Int) {
        val state = view.state
        val target = state.scrollbarTarget() ?: state.focus()?.node ?: return
        if (!session.accepts(target)) return
        val slider = target.takeIf { it.type == Kind.SLIDER && it.meter == null }
        val old = state.values[slider?.id]
        if (slider != null && (state.presentedControl()?.id != slider.id || !allowed(slider))) return
        view.scroll(by)
        session.drainPendingEffect()
        if (session.isOpen && slider != null && old != state.values[slider.id]) {
            session.event(VALUE_CHANGE, slider.id, old = old, next = state.values[slider.id])
            session.fire("change", slider)
        }
    }

    private fun allowed(node: Node): Boolean {
        if (!node.enabled || !session.accepts(node) || !cooldowns.accept(node,age)) return false
        val guard = node.behavior.condition ?: return true
        val passed = scripts.immediate(guard,view.state.bindings.variables(node,"condition"))
        if (!passed && session.isOpen) {
            session.sound("failure", node)
            session.fire("denied",node,node.behavior.denied)
        }
        return passed && session.isOpen
    }

    fun click() {
        val state = view.state
        val oldPage = state.page
        val layer = view.stack.generation
        if (!view.stack.acceptsInput) return
        if (view.stack.outside()) {
            if (view.stack.top?.spec?.dismissOnOutside == true) session.overlayController.close(LensOverlayReason.OUTSIDE)
            return
        }
        if (!state.draggingScrollbar && state.scrollbarTarget()?.let(session::accepts) == false) return
        val selected=state.selected
        var accepted: Node? = null
        var oldValue: String? = null
        val result = state.clickPresented { node ->
            if (accepted!=null) return@clickPresented allowed(node)
            if (!allowed(node) || !session.event(CLICK,node.id,true,button=LensButton.LEFT)) return@clickPresented false
            session.applyUpdates()
            if (!session.isOpen || layer != view.stack.generation || state.page!=oldPage) return@clickPresented false
            if (node.action=="select" && !session.event(SELECTION_CHANGE,node.id,true,old=selected,next=node.id)) return@clickPresented false
            accepted = node
            oldValue = state.values[node.id]
            true
        }
        if (!session.isOpen || layer != view.stack.generation) return
        accepted?.let { node ->
            session.sound("click",node)
            session.event(CLICK,node.id,button=LensButton.LEFT,page=session.pageId)
            if (!session.isOpen) return
            if (lastTarget==node.id && age-lastTargetTick in 3..7) {
                session.event(DOUBLE_CLICK,node.id,button=LensButton.LEFT)
                lastTarget=null
            } else lastTarget=node.id
            lastTargetTick=age
            if (oldValue!=state.values[node.id]) session.event(VALUE_CHANGE,node.id,old=oldValue,next=state.values[node.id])
            if (selected!=state.selected && state.page==oldPage)
                session.event(SELECTION_CHANGE,node.id,old=selected,next=state.selected)
        }
        if (!session.isOpen || layer != view.stack.generation) return
        when (result) {
            is Effect.Overlay -> session.overlayController.action(result.action, result.source)
            Effect.Close -> session.exit()
            is Effect.Retry -> session.retry(result.id)
            is Effect.Edit -> focus.begin(result.value)
            is Effect.Script -> accepted?.let { session.fire("click", it, result.name) }
            is Effect.Emit -> session.emit(session.pageId,result.source,result.name,result.values,result.itemId)
            null -> {
                val node = accepted ?: return
                when {
                    navigator.commit() -> Unit
                    state.page != oldPage -> Unit
                    node.action == "select" -> session.fire("select", node)
                    node.action?.startsWith("clear:") == true -> session.fire("clear", node)
                    oldValue != state.values[node.id] -> session.fire("change",node)
                }
            }
        }
    }
}
