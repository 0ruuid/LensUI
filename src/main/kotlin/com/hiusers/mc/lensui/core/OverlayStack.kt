package com.hiusers.mc.lensui.core

import com.hiusers.mc.lensui.*
import java.util.Collections

internal data class OverlaySpec(
    val id: String, val kind: LensOverlayKind, val screen: TreeScreen,
    val dismissOnOutside: Boolean, val backdrop: Int, val anchor: String?,
    val placement: LensPlacement, val dx: Int, val dy: Int, val confirm: String?
) {
    val root = screen.pages.getValue(id)
    val width = requireNotNull(root.w)
    val height = requireNotNull(root.h)
    val plan: DepthPlan = screen.depthPlans.getValue(id)
    companion object {
        fun enter() = Motion(listOf(Frame(0,0.0,5.0,1.0,"linear",0.0), Frame(4,0.0,0.0,1.0,"out")))
        fun leave() = Motion(listOf(Frame(0,0.0,0.0,1.0,"linear"), Frame(3,0.0,4.0,1.0,"in",0.0)))
    }
}

internal fun overlayBox(spec: OverlaySpec, target: Box?, placement: LensPlacement = spec.placement,
                        dx: Int = spec.dx, dy: Int = spec.dy): Box {
    val w = spec.width
    val h = spec.height
    if (target == null) return Box((480-w)/2, (270-h)/2, w, h)
    val left = target.x - w - dx
    val right = target.x + target.w + dx
    val above = target.y - h - dy
    val below = target.y + target.h + dy
    fun fit(first: Int, alternate: Int, limit: Int): Int {
        fun overflow(v: Int) = maxOf(0, -v, v-limit)
        return (if (overflow(alternate) < overflow(first)) alternate else first).coerceIn(0,limit)
    }
    val horizontal = placement == LensPlacement.LEFT || placement == LensPlacement.RIGHT
    val top = placement == LensPlacement.TOP_END || placement == LensPlacement.TOP_START
    val end = placement == LensPlacement.TOP_END || placement == LensPlacement.BOTTOM_END
    val x = when {
        placement == LensPlacement.LEFT -> fit(left,right,480-w)
        horizontal -> fit(right,left,480-w)
        else -> (target.x + (if (end) target.w-w else 0) + dx).coerceIn(0,480-w)
    }
    val y = when {
        horizontal -> (target.y + dy).coerceIn(0,270-h)
        top -> fit(above,below,270-h)
        else -> fit(below,above,270-h)
    }
    return Box(x,y,w,h)
}

internal class OverlayLayer(
    val spec: OverlaySpec, val instance: Long, val tree: TreeState, val parent: TreeState,
    val anchor: String?, val source: String?, val row: Row, val placement: LensPlacement,
    val dx: Int, val dy: Int, val depthOffset: Double
) {
    val rowId = row["id"]
    private val context = source?.let { parent.layout.node(it)?.actionContext }
    val interactive get() = result == null && tree.frame >= spec.screen.transition.duration && presented
    var presented = false
    var result: LensOverlayResult? = null
        private set
    val maskAlpha get() = tree.layerAlpha * (spec.backdrop ushr 24) / 255.0

    fun finish(reason: LensOverlayReason, value: String? = null) {
        if (result != null) return
        result = LensOverlayResult(spec.id, instance, reason, value,
            Collections.unmodifiableMap(tree.values.toMap()), rowId)
    }

    fun validSource(): Boolean {
        if (source == null) return true
        val node = parent.layout.node(source) ?: return false
        if (!node.enabled || node.itemId != rowId || context != node.actionContext) return false
        val current = parent.bindings.row(source, rowId)
        return rowId == null || current == row && current.visuals() == row.visuals()
    }
}

/** Each layer owns a TreeState, never a second player session, camera or packet listener. */
internal class OverlayStack(val base: TreeState, private val clipItems: Boolean) {
    private val config = base.bindings.screen
    private val entries = mutableListOf<OverlayLayer>()
    val layers: List<OverlayLayer> get() = entries
    val top get() = entries.lastOrNull()
    val current get() = top?.tree ?: base
    val acceptsInput get() = top?.interactive ?: true
    var generation = 0L
        private set

    fun push(kind: LensOverlayKind, id: String, options: LensOverlayOptions, data: Dataset,
             source: String? = null): OverlayLayer {
        val spec = requireNotNull(config.overlays[id]) { "Unknown overlay: $id" }
        require(spec.kind == kind) { "Wrong overlay type: $id" }
        check(!base.closing && entries.size < config.overlayLimit && entries.none { it.spec.id == id || it.result != null }) {
            "Overlay stack is full, closing or already contains $id"
        }
        val parent = current
        val popover = kind == LensOverlayKind.POPOVER
        require(popover || options.target == null && options.position == null && options.dx == null) {
            "Only popovers can be anchored"
        }
        val anchor = if (popover) requireNotNull(options.target ?: spec.anchor ?: source) { "Missing popover anchor" } else null
        val target = anchor?.let { requireNotNull(parent.layout.placed(it)) { "Anchor not visible: $it" }.box }
        val origin = source?.let { requireNotNull(parent.layout.node(it)) { "Source not visible: $it" } }
        val row = if (origin?.itemId == null) emptyMap() else parent.bindings.row(origin.id,origin.itemId)
        val position = options.position ?: spec.placement
        val dx = options.dx ?: spec.dx
        val dy = options.dy ?: spec.dy
        val box = overlayBox(spec, target, position, dx, dy)
        val offset = (top?.depthOffset ?: 0.0) + parent.bindings.screen.depthPlans.getValue(parent.page).span + 0.038
        val layer = OverlayLayer(spec,generation+1,
            TreeState(spec.screen, parent.bindings.child(spec.screen, data, row), clipItems, base.pointer, box),
            parent, anchor, source, row, position, dx, dy, offset)
        check(fits(layer)) { "Overlay exceeds the scene budget: $id" }
        parent.suspendInteraction()
        generation++
        entries += layer
        return layer
    }

    // Reserve stable depths before entry (the first animation frame can be empty).
    private fun fits(layer: OverlayLayer): Boolean {
        val plans = listOf(config.depthPlans.getValue(base.page)) + entries.map { it.spec.plan } + layer.spec.plan
        return layer.depthOffset + layer.spec.plan.span <= 3.81 &&
            plans.sumOf { it.size } + entries.size + 1 <= DepthPlan.MAX_SLOTS &&
            plans.sumOf { it.cost } + entries.size + 1 <= 360
    }

    /** Verify anchors before routing input as well as after background data updates. */
    fun invalid(): Pair<OverlayLayer, LensOverlayReason>? {
        if (entries.isEmpty()) return null
        var below = base
        var baseOffset = 0.0
        var count = base.layout.layers.size
        var cost = base.layout.layers.sumOf { it.cost }
        for (entry in entries) {
            if (entry.anchor != null) {
                val box = below.layout.placed(entry.anchor)?.box ?: return entry to LensOverlayReason.ANCHOR_LOST
                entry.tree.position(overlayBox(entry.spec, box, entry.placement, entry.dx, entry.dy))
            }
            val layout = below.layout
            count += entry.tree.layout.layers.size + 1
            cost += entry.tree.layout.layers.sumOf { it.cost } + 1
            if (count > DepthPlan.MAX_SLOTS || cost > 360 ||
                layout.depths.any { it - baseOffset < 5.78 - entry.depthOffset + .035 } ||
                entry.tree.layout.depths.any { it - entry.depthOffset < 1.96 }) {
                return entry to LensOverlayReason.BUDGET
            }
            below = entry.tree
            baseOffset = entry.depthOffset
        }
        return null
    }

    fun outside(): Boolean {
        val layer = top ?: return false
        val tree = layer.tree
        if (tree.draggingScrollbar || tree.canvases.dragging) return false
        return tree.layout.placed(layer.spec.root.id)?.box?.contains(tree.pointer.x,tree.pointer.y) != true
    }

    fun beginClose(reason: LensOverlayReason, value: String? = null): Boolean {
        val layer = top ?: return false
        if (layer.result != null) return false
        // An editor pauses the normal animation clock. Finish this layer's
        // draft only, not the covered editor kept for focus restoration.
        if (layer.tree.field != null) layer.tree.finish(reason == LensOverlayReason.RESOLVED)
        layer.finish(reason,value)
        layer.tree.suspendInteraction()
        layer.tree.dismiss()
        generation++
        return true
    }

    fun pop(): OverlayLayer {
        val layer = entries.removeAt(entries.lastIndex)
        generation++
        return layer
    }
}
