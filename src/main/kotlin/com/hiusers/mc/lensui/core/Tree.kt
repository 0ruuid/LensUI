package com.hiusers.mc.lensui.core

import kotlin.math.roundToInt

internal data class TreeScreen(
    val pages: Map<String, Node>, val initial: String, val transition: Motion,
    val scale: Double, val sensitivity: Double, val localSensitivity: Int, val defaults: Dataset, val exit: Motion, val scripts: ScreenScripts, val accent: Int,
    val requiresPack: Boolean = false, val fullscreen: Boolean = false,
    val sources: Map<String,PageDeclaration> = emptyMap(),
    val overlays: Map<String, OverlaySpec> = emptyMap(),
    val overlayLimit: Int = 3,
    val clientInterpolation: Boolean = true,
    val layoutId: String = "default",
    val breakpoints: List<Breakpoint> = emptyList(),
    val stateDefaults: Document = emptyMap(),
    val sounds: Map<String,SoundCue> = emptyMap()
) {
    // Reserve overlay space once, not by moving player models on every push.
    private val reserved = overlays.values.map { it.plan.span + 0.038 }.sortedDescending()
        .take(overlayLimit).sum().coerceAtMost(1.6)
    val depthPlans: Map<String, DepthPlan> = pages.mapValues { DepthPlan(it.value, reserved) }
    val nodes = pages.values.flatMap { it.walk() }
    // Preserve the entity identity of a moving row when a guard row enters the viewport.
    val movingLists = nodes.filter { it.type == Kind.SCROLL && it.scrollSpec.smoothTicks > 0 && it.repeat != null }
        .mapTo(hashSetOf()) { it.id }
    val allNodes = nodes + overlays.values.flatMap { it.screen.nodes }
    val animated = pages.mapValues { (_, root) -> root.walk().any { it.transitions.spatial } }
    val replays = pages.mapValues { (_, root) -> root.walk().filter { it.replayOn != null } }
    val bindingIndexes = pages.mapValues { BindingIndex(it.value) }
    val structuralFields = nodes.flatMap { n ->
        listOfNotNull(n.scrollSpec.resetOn, n.repeat?.match?.dataKey, n.repeat?.source)
    }.toSet()
    val scrollContexts = nodes.filter { it.scrollSpec.resetOn != null }
    val inputs = nodes.filter { it.type==Kind.INPUT }.map { it.id }.toSet()
    val repeaters = pages.mapValues { (_,root) -> root.walk().filter { it.repeat!=null } }
    val tips = nodes.filter { it.target != null }.associateBy { requireNotNull(it.target) }
    val looping = pages.mapValues { (_,root) -> root.walk().any { it.loop && it.motion.duration>0 } }
    val durations = pages.mapValues { (_, root) ->
        maxOf(transition.duration, root.walk().maxOf { if (it.replayOn == null) it.motion.duration else 0 })
    }
}

internal enum class Kind {
    STACK, FLEX, GRID, SCROLL, CANVAS, PANEL, TEXT, IMAGE, ICON, NINE, ITEM, PLAYER, BUTTON, INPUT, SLIDER, CHECKBOX, TOOLTIP;
    val container get() = this == CANVAS || this == STACK || this == FLEX || this == GRID || this == SCROLL || this == PANEL
    val control get() = this == BUTTON || this == INPUT || this == SLIDER || this == CHECKBOX
    val bitmap get() = this == IMAGE || this == ICON || this == NINE
}

internal data class Point(val x: Double = 0.0, val y: Double = 0.0)
internal data class ScrollbarStyle(
    val width: Int = 1, val thumb: Int = 0x909196, val track: Int? = null, val autoHideTicks: Int = 0
)
internal data class ScrollSpec(
    val smoothTicks: Int = 0, val snapToItems: Boolean = false, val onEnd: String? = null,
    val scrollbar: ScrollbarStyle = ScrollbarStyle(), val resetOn: String? = null
)
internal data class Node(
    val id: String, val type: Kind, val children: List<Node>, val x: Int, val y: Int, val w: Int?, val h: Int?,
    val anchor: Point, val pivot: Point, val z: Int, val clip: Boolean, val gap: Int, val padding: Int,
    val column: Boolean, val columns: Int, val grow: Double, val text: String, val font: String?, val size: Double,
    val color: Int?, val background: Int?, val src: String?, val tooltip: String?, val target: String?,
    val action: String?, val placeholder: String, val min: Int, val max: Int, val step: Int, val value: Int,
    val checked: Boolean, val motion: Motion,
    val repeat: RepeatSpec?, val visibleWhen: String, val enabledWhen: String,
    val enabled: Boolean = true, val itemId: String? = null,
    val hover: Motion, val press: Motion, val loop: Boolean,
    val widthRatio: Double?, val heightRatio: Double?, val styles:Map<String,Int>, val meter:String?,
    val align: String, val bold: Boolean, val translate: Boolean, val surface: String, val behavior: Behavior,
    val appearance: Appearance? = null, val visual: Visual? = null, val scrollSpec: ScrollSpec = ScrollSpec(),
    val tooltipItem: String? = null, val tooltipVisual: Visual? = null, val tooltipStack: Visual? = null,
    val fitContent: Boolean = false, val actionContext: String? = null, val selectOnEmit: Boolean? = null,
    val replayOn: String? = null, val transitions: Transitions = Transitions(), val canvas: CanvasSpec? = null, val blockInput: Boolean = false, val outline: Int? = null,
    val colorBinding: String? = null,
    val flow: TextFlow? = null, val hint: Hint? = null,
    val visibleIf: Predicate? = null, val enabledIf: Predicate? = null,
    val variants: List<Variant> = emptyList(),
    val sounds: Map<String,SoundCue> = emptyMap(),
    val propRules: Map<String,DynamicProp> = emptyMap()
) {
    val bound = flow != null || hint != null || enabledIf != null || variants.isNotEmpty() || colorBinding != null || appearance!=null || meter!=null || tooltipItem!=null || actionContext!=null || listOfNotNull(text, src, tooltip, placeholder, enabledWhen).any { '$' in it } || enabledWhen != "true"
    val displayCost get() = if (type == Kind.NINE) 9 else flow?.maxLines ?: 1
    // A node's flow and paint order are independent of time and player input.
    val flowChildren = children.filterNot { it.type == Kind.TOOLTIP }
    val paintOrder = flowChildren.indices.sortedBy { flowChildren[it].z }

    // TabooLib's bundled Kotlin runtime predates the coroutine helpers emitted by sequence {}.
    fun walk(): List<Node> = buildList { collectInto(this) }
    private fun collectInto(out: MutableList<Node>) {
        out.add(this)
        repeat?.template?.collectInto(out)
        for (child in children) child.collectInto(out)
    }
    fun snap(v: Double): Int = min + ((v - min) / step).roundToInt().coerceIn(0, (max - min) / step) * step
}

/** Two guard items cover a partially visible item at each end of a virtualized scroll. */
internal fun scrollCapacity(column: Boolean, mainSize: Int, width: Int? = null, height: Int? = null): Int {
    val viewport = if (column) height ?: 270 else width ?: 480
    return 2 + kotlin.math.ceil(viewport.toDouble() / mainSize).toInt()
}

internal fun repeatCapacity(node: Node, spec: RepeatSpec, viewportHeight: Int?): Int =
    if (node.canvas != null) node.canvas.capacity
    else if (node.type == Kind.GRID) node.columns * spec.rows
    else scrollCapacity(node.column, spec.rowHeight, node.w, if (node.fitContent) viewportHeight else node.h)

internal fun Node.viewportHeight(inherited: Int?): Int? =
    if (type == Kind.SCROLL && column) h ?: inherited else inherited

internal data class Frame(val tick: Int, val x: Double, val y: Double, val scale: Double, val easing: String, val alpha: Double = 1.0)
internal class Motion(val frames: List<Frame> = emptyList()) {
    private companion object { val identity = Frame(0, 0.0, 0.0, 1.0, "linear") }
    val duration = frames.lastOrNull()?.tick ?: 0
    fun at(t: Int): Frame {
        if (frames.isEmpty()) return identity
        if (t >= duration) return frames.last()
        val i = frames.indexOfFirst { it.tick > t }
        if (i == 0) return frames.first()
        val a = frames[i - 1]; val b = frames[i]
        val f = (t - a.tick).toDouble() / (b.tick - a.tick)
        val u = ease(b.easing, f)
        fun lerp(x: Double, y: Double) = x + (y - x) * u
        return Frame(t, lerp(a.x,b.x), lerp(a.y,b.y), lerp(a.scale,b.scale), b.easing, lerp(a.alpha,b.alpha))
    }
}
