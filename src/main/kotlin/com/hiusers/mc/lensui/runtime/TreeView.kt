package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.assets.*

internal class TreeView(private val stage: PacketStage, private val screen: TreeScreen, private val user: String,
                        private val art: Art, bindings: Bindings) : ScreenView {
    val root = TreeState(screen, bindings, clipItems = stage.local)
    val stack = OverlayStack(root, stage.local)
    val state get() = stack.current
    private var generation = 0L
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
    fun stats() = "layout_us_p95=${state.layoutMicros.p95()} content_passes=${state.contentPasses} " +
        "layouts=${state.layoutCount} local_layouts=${state.localLayouts} local_us_p95=${state.localMicros.p95()} " +
        "transform_us_p95=${state.transformMicros.p95()} transform_passes=${state.transformPasses} " +
        "flow_solves=${state.flowSolves} draws=$redraws retained=$retained sparse_frames=$sparseFrames " +
        "inspected=$inspected render_us=${nanos/1000/maxOf(1L,frames)} render_us_p95=${renderMicros.p95()}"
    val finished get()=root.finished
    override val pointer get()=state.pointer
    private var tooltip = TooltipState()
    private var fade = TooltipFade()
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
        val switchedLayer = generation != stack.generation
        if (switchedLayer) {
            generation = stack.generation
            tooltip = TooltipState()
            fade = TooltipFade()
            drawTooltip = null
            tooltipSpec = null
            hoverTarget = null
            caret = null
            editTicks = 0
        }
        val target = if (editing || !stack.acceptsInput) null else state.focus()
        val focus = target?.node
        val tip = focus?.let { state.bindings.screen.tips[it.id] }
        val rich = focus?.tooltipVisual as? TextSnapshot
        val item = focus?.tooltipStack as? StackSnapshot
        val message = (tip?.text?.let { state.bindings.expand(it,source=tip) } ?: focus?.tooltip)?.takeIf(String::isNotEmpty)
        val hint = focus?.hint
        val hasHint = hint != null && (hint.title != null || hint.lines.isNotEmpty() || !hint.material.isNullOrEmpty())
        val switched = tooltip.focus(focus?.id, message != null || rich != null || item != null || hasHint,
            hint?.delay ?: 5)
        val layout = state.layout
        val damage = layout.damage
        if (hoverTarget != focus?.id) {
            layout.mark(hoverTarget, DirtyFlag.STYLE)
            layout.mark(focus?.id, DirtyFlag.STYLE)
            hoverTarget = focus?.id
        }
        if (stack.top == null) for (id in painter.colors.activeIds) layout.mark(id, DirtyFlag.STYLE)
        // One flush and one visibility set for the entire scene. Only the top
        // layer can produce hover feedback, an input caret or a tooltip.
        val full = switchedLayer || damage.full || switched ||
            changed && (stack.top != null || tooltip.visible || drawTooltip != null)
        val interpolate = stage.local && screen.clientInterpolation && !editing && !switchedLayer &&
            !state.draggingScrollbar && !state.canvases.dragging && damage.has(-1,DirtyFlag.TRANSFORM)
        var tweening = false
        if (full || damage.pending) {
            if (full) stage.backdrop() else sparseFrames++
            val next = if (full) mutableMapOf<String, Paint>() else painted
            var nextCaret = if (full) null else caret
            val colors = if (full) hashSetOf<String>() else null
            fun paintTree(tree: TreeState, prefix: String, offset: Double) {
                val scene = tree.layout
                val active = state === tree && stack.acceptsInput
                val indices: Iterable<Int> = if (full) scene.layers.indices else damage.indices
                for (index in indices) {
                    if (!full && !damage.has(index, DirtyFlag.CONTENT) && !damage.has(index, DirtyFlag.STYLE)
                        && !damage.has(index, DirtyFlag.VISIBILITY)) continue
                    inspected++
                    val raw = scene.layers[index]
                    val p = if (prefix.isEmpty()) raw else raw.copy(
                        paintKey = prefix + raw.paintKey, identity = prefix + raw.identity)
                    val n = p.node
                    val edit = active && editing && tree.field == n.id
                    val bar = scene.scrollbars[n.id]?.takeIf { tree.scrollbarVisible(n) }
                        ?.let { if (offset == 0.0) it else it.copy(depth = it.depth - offset) }
                    val localHover = active && stage.local && scene.allowLocalHover(index)
                    val gpuFace = localHover && n.transitions.state == null && "hover" !in n.styles &&
                        tree.pressed != n.id && tree.selected != n.id
                    val paint = Paint(p, scene.depths[index] - offset, active && !gpuFace && focus?.id == n.id && n.enabled,
                        active && tree.pressed == n.id, tree.selected == n.id, edit, tree.values[n.id], bar, localHover)
                    val prior = painted[p.paintKey]
                    next[p.paintKey] = paint
                    if (!p.retired && !edit && n.transitions.state != null) colors?.add(p.identity)
                    if (prior == paint && !painter.colors.changing(p.identity)) {
                        retained++
                        if (full) stage.retain(p.paintKey)
                        if (edit) nextCaret = caret
                    } else {
                        redraws++
                        val blend = interpolate && active && DisplayMotion.eligible(prior?.p,p)
                        if (blend) tweening = true
                        stage.beginGroup(p.paintKey, p.alpha, partial = !full, interpolate = blend)
                        val drawn = try {
                            painter.draw(p,paint.z,paint.hover,edit,paint.selected,paint.pressed,paint.value,paint.bar,paint.localHover)
                                .also { stage.paint(it.commands) }
                        } finally { stage.endGroup() }
                        if (edit) nextCaret = drawn.caret
                    }
                }
                if (tree !== state) scene.damage.clear()
            }
            paintTree(root, "", 0.0)
            for (layer in stack.layers) {
                val prefix = "@overlay/${layer.instance}/"
                if (layer.maskAlpha > 0) {
                    stage.scrim(prefix + "mask", layer.spec.backdrop, layer.maskAlpha, 5.78 - layer.depthOffset + .019)
                }
                paintTree(layer.tree, prefix, layer.depthOffset)
            }
            if (full) {
                painter.colors.retain(checkNotNull(colors))
                painted = next
                stage.prune(next.keys)
            }
            caret = nextCaret
        }
        if (full) {
            if (tooltip.visible && target != null) {
                tooltipSpec = focus?.transitions?.tooltip
                val size = tip?.size ?: 0.93
                drawTooltip = if (hint != null) {
                    stage.cards(hint, item, rich, message, pointer)
                } else if (item != null || rich != null) {
                    val lines = item?.let(stage::itemTooltip).orEmpty()
                    val suffix = rich?.component ?: message?.let(net.kyori.adventure.text.Component::text)
                    val content = lines + listOfNotNull(suffix)
                    stage.tooltip(content, size, pointer)
                } else if (message != null) {
                    val style = tip ?: target.node
                    val face = style.font.takeIf { stage.local }
                    val ink = tip?.let { state.bindings.color(it) } ?: 0xffffff
                    fun advance(cp: Int) = art.advance(face,cp)
                    val b = tooltipBox(target.box, message, size, ::advance)
                    val text = fitLabel(message, ((b.w-10)/size).toInt(), advance=::advance);
                    {
                        stage.panel("hint", b, tip?.background ?: 0x19191c, 1.86)
                        stage.label("hint.text", text, b.cx, b.cy, ink, size, 1.81, font(style))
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
        else {
            val hint = if (stage.local && stack.acceptsInput && !state.canvases.dragging &&
                !state.draggingScrollbar && !state.closing && !state.scrollbarAtPointer())
                layout.cursorHint(pointer.x, pointer.y, target) else target
            val enabled = hint != null && hint.node.enabled && hint.node.meter == null
            stage.cursor(pointer, enabled && hint.node.type == Kind.INPUT,
                enabled && (hint.node.action != null || hint.node.type.control), hint?.box)
        }
        stage.flush(full)
        stack.top?.let { if (it.tree.frame >= it.spec.screen.transition.duration) it.presented = true }
        if (!editing && (full || damage.pending)) state.markPresented(tweening)
        else damage.clear()
        val elapsed = System.nanoTime() - started
        frames++; nanos += elapsed
        renderMicros.add(elapsed / 1000)
    }
    private fun font(n: Node?)=n?.font?.takeIf { stage.local }?.let { "lensui:${it.replace(':','/')}" }
}
