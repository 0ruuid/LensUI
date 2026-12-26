package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.assets.*

internal class TreeView(private val stage: PacketStage, private val screen: TreeScreen, private val user: String,
                        private val art: Art, bindings: Bindings) : ScreenView {
    val state=TreeState(screen, bindings, clipItems = stage.local)
    private data class Paint(val p:Placed, val z:Double, val hover:Boolean, val pressed:Boolean, val selected:Boolean,
                             val edit:Boolean, val value:String?, val bar:Scrollbar?, val localHover:Boolean)
    private val painter = ComponentPainter(screen, user, art, stage.local)
    private var painted = mutableMapOf<String,Paint>()
    private var caret: Caret? = null
    private var redraws=0L
    private var retained=0L
    private var sparseFrames = 0L
    private var inspected = 0L
    private var nanos=0L
    private var frames=0L
    private val renderMicros = MetricSamples()
    fun stats()="layout_us_p95=${state.layoutMicros.p95()} content_passes=${state.contentPasses} layouts=${state.layoutCount} draws=$redraws retained=$retained sparse_frames=$sparseFrames inspected=$inspected render_us=${nanos/1000/maxOf(1L,frames)} render_us_p95=${renderMicros.p95()}"
    val finished get()=state.finished
    override val pointer get()=state.pointer
    private val tooltip = TooltipState()
    private val fade = TooltipFade()
    private var tooltipSpec: Transition? = null
    private var drawTooltip: (() -> Unit)? = null
    private var hoverTarget: String? = null
    private var editTicks = 0
    val caretBlinked get() = caret != null && editTicks > 0 && editTicks % 10 == 0
    override fun change(value:String)=state.change(value)
    override fun finish(apply:Boolean) {
        state.finish(apply)
        editTicks = 0
    }
    override fun scroll(by:Int)=state.scroll(by)
    override fun click()=state.click()
    fun takePendingEffect(): Effect? = state.takePendingEffect()
    fun clearPendingEffects() = state.clearPendingEffects()
    override fun tick(age: Int, editing: Boolean): Boolean {
        editTicks = if (editing) editTicks + 1 else 0
        val advanced = state.advance()
        val showTip = tooltip.due()
        val fading = fade.advance()
        val colors = painter.colors.tick()
        return advanced || showTip || fading || colors
    }

    override fun render(changed: Boolean, editing: Boolean) {
        val started=System.nanoTime()
        val target = if (editing) null else state.focus()
        val focus = target?.node
        val tip = focus?.let { screen.tips[it.id] }
        val rich = focus?.tooltipVisual as? TextSnapshot
        val item = focus?.tooltipStack as? StackSnapshot
        val message = (tip?.text?.let { state.bindings.expand(it) } ?: focus?.tooltip)?.takeIf(String::isNotEmpty)
        val switched = tooltip.focus(focus?.id, message != null || rich != null || item != null)
        val layout = state.layout
        val damage = layout.damage
        if (hoverTarget != focus?.id) {
            layout.mark(hoverTarget, DirtyFlag.STYLE)
            layout.mark(focus?.id, DirtyFlag.STYLE)
            hoverTarget = focus?.id
        }
        for (id in painter.colors.activeIds) layout.mark(id, DirtyFlag.STYLE)
        // Tooltip layers are not owned by a component group. Prune them on
        // transitions, including the last fade frame when alpha reaches zero.
        val full = damage.full || switched || changed && (tooltip.visible || drawTooltip != null)
        if (full || damage.pending) {
            if (full) stage.backdrop() else sparseFrames++
            val next = if (full) mutableMapOf<String, Paint>() else painted
            var nextCaret = if (full) null else caret
            val indices: Iterable<Int> = if (full) layout.layers.indices else damage.indices
            for (index in indices) {
                // A row snapshot may change while its button stays identical.
                if (!full && !damage.has(index, DirtyFlag.CONTENT) && !damage.has(index, DirtyFlag.STYLE)
                    && !damage.has(index, DirtyFlag.VISIBILITY)) continue
                inspected++
                val p = layout.layers[index]
                val n = p.node
                val edit = editing && state.field == n.id
                val bar = layout.scrollbars[n.id]?.takeIf { state.scrollbarVisible(n) }
                val paint = Paint(p,layout.depths[index],focus?.id==n.id && n.enabled,state.pressed==n.id,
                    state.selected==n.id,edit,state.values[n.id],bar,stage.local && layout.allowLocalHover(index))
                val prior = painted[p.paintKey]
                next[p.paintKey] = paint
                if (prior == paint && !painter.colors.changing(p.identity)) {
                    retained++
                    if (full) stage.retain(p.paintKey)
                    if (edit) nextCaret = caret
                } else {
                    redraws++
                    stage.beginGroup(p.paintKey, p.alpha, partial = !full)
                    val drawn = try {
                        painter.draw(p,paint.z,paint.hover,edit,paint.selected,paint.pressed,paint.value,paint.bar,paint.localHover)
                            .also { stage.paint(it.commands) }
                    } finally { stage.endGroup() }
                    if (edit) nextCaret = drawn.caret
                }
            }
            if (full) {
                painter.colors.retain(layout.layers.filter { !it.retired && it.node.id != state.field && it.node.transitions.state != null }
                    .mapTo(hashSetOf()) { it.identity })
                painted = next
                stage.prune(next.keys)
            }
            caret = nextCaret
        }
        if (full) {
            if (tooltip.visible && target != null) {
                tooltipSpec = focus?.transitions?.tooltip
                val size = tip?.size ?: 0.93
                drawTooltip = if (item != null || rich != null) {
                    val lines = item?.let(stage::itemTooltip).orEmpty()
                    val suffix = rich?.component ?: message?.let(net.kyori.adventure.text.Component::text)
                    val content = lines + listOfNotNull(suffix)
                    stage.tooltip(content, size, pointer)
                } else if (message != null) {
                    val style = tip ?: target.node
                    val face = style.font.takeIf { stage.local }
                    fun advance(cp: Int) = art.advance(face,cp)
                    val b = tooltipBox(target.box, message, size, ::advance)
                    val text = fitLabel(message, ((b.w-10)/size).toInt(), advance=::advance);
                    {
                        stage.panel("hint", b, tip?.background ?: 0x19191c, 1.86)
                        stage.label("hint.text", text, b.cx, b.cy, tip?.color ?: 0xffffff, size, 1.81, font(style))
                    }
                } else null
            }
            fade.target(tooltip.visible && drawTooltip != null && !editing, tooltipSpec.takeUnless { editing })
            if (fade.alpha == 0.0) drawTooltip = null
        }
        if (fade.alpha > 0.0) {
            stage.opacity = fade.alpha
            try { drawTooltip?.invoke() } finally { stage.opacity = 1.0 }
        }
        // The ungrouped caret survives partial flushes. A full flush removes it when its field disappears.
        if (editing) caret?.let { stage.caret(it.box, it.depth, it.alpha, editTicks % 20 < 10) }
        else stage.cursor(pointer,focus?.enabled==true && focus.type==Kind.INPUT,focus?.enabled==true && (focus.action!=null || focus.type.control))
        stage.flush(full)
        if (!editing && (full || damage.pending)) state.markPresented()
        else damage.clear()
        val elapsed = System.nanoTime() - started
        frames++; nanos += elapsed
        renderMicros.add(elapsed / 1000)
    }
    private fun font(n: Node?)=n?.font?.takeIf { stage.local }?.let { "lensui:${it.replace(':','/')}" }
}
