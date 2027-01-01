package com.hiusers.mc.lensui.core

import kotlin.math.roundToInt

/** Layout is computed in parent units. Only round at the final display/hit boundary. */
internal data class Rect(val x: Double, val y: Double, val w: Double, val h: Double) {
    fun intersect(r: Rect): Rect? {
        val l = maxOf(x,r.x); val t = maxOf(y,r.y)
        val width = minOf(x+w,r.x+r.w)-l; val height = minOf(y+h,r.y+r.h)-t
        return if (width > 0 && height > 0) Rect(l,t,width,height) else null
    }
    fun box(overscan: Boolean = false): Box? {
        val width = (x+w).roundToInt()-x.roundToInt(); val height = (y+h).roundToInt()-y.roundToInt()
        return if (width > 0 && height > 0) Box(x.roundToInt(), y.roundToInt(),width,height,overscan) else null
    }
}
internal data class Placed(val node: Node, val bounds: Rect, val visible: Rect, val box: Box, val zoom: Double, val parents: List<String>, val alpha: Double, val depthSlot: Int, val paintKey: String = node.id,
    val identity: String = node.id, val retired: Boolean = false, val mapMarker: Box? = null, val captionClip: Rect? = null,
    val passive: Boolean = false, val bleed: Boolean = false) {
    val cost get() = node.displayCost
    val whole get() = bounds.x.roundToInt()==box.x && bounds.y.roundToInt()==box.y &&
        (bounds.x+bounds.w).roundToInt()==box.x+box.w && (bounds.y+bounds.h).roundToInt()==box.y+box.h
    fun itemClip(scale: Double, depth: Double) = StageClip.forBox(bounds, box, STAGE_UNIT * scale * depth)
}

internal data class Scrollbar(val box: Box, val depth: Double, val track: Box = box)

internal class Layout(private val screen: TreeScreen, page: String, tick: Int, offsets: Map<String,Int>, private val validating: Boolean = false,
    private val bindings: Bindings = Bindings(screen), private val hover: String? = null,
    private val hoverTick: Int = 0, private val pressed: String? = null, private val pressTick: Int = 0,
    private val exitTick: Int? = null, private val replayTicks: Map<String, Int> = emptyMap(),
    engine: AnimationEngine? = null, previous: Layout? = null, private val canvases: CanvasState = CanvasState(), layerBox: Box? = null,
    reuse: Layout? = null, boundary: String? = null, composeOnly: Boolean = false,
    private val outside: ((String) -> Unit)? = null) {
    val targets: List<Placed>
    private val inert = mutableSetOf<String>()
    private val placedById: MutableMap<String, Placed>
    val damage = ComponentDamage()

    // Build only on demand: animated layouts that never receive row patches
    // don't need a second index of the entire viewport.
    private val rowLayers by lazy(LazyThreadSafetyMode.NONE) {
        val index = hashMapOf<String, MutableList<Int>>()
        layers.forEachIndexed { i, placed ->
            val row = placed.node.itemId ?: return@forEachIndexed
            val key = placed.node.id.substringBefore('/') + "/" + row
            index.getOrPut(key) { mutableListOf() }.add(i)
        }
        index
    }
    val visibleRows: Set<String> get() = rowLayers.keys
    private val componentLayers by lazy(LazyThreadSafetyMode.NONE) {
        val index = hashMapOf<String, Int>()
        layers.forEachIndexed { i, placed ->
            if (!placed.retired) {
                index[placed.node.id] = i
                if (placed.identity != placed.node.id) index[placed.identity] = i
            }
        }
        index
    }
    fun mark(id: String?, flag: DirtyFlag) {
        if (!damage.full && id != null) componentLayers[id]?.let { damage.mark(it, flag) }
    }
    private val templateLayers by lazy(LazyThreadSafetyMode.NONE) {
        layers.indices.filter { layers[it].node.itemId != null }
            .groupBy { layers[it].node.id.substringAfterLast('/') }
    }

    fun pendingInteraction(id: String): Boolean =
        componentLayers[id]?.let { damage.has(it, DirtyFlag.INTERACTION) } == true

    enum class Repaint { UNCHANGED, PATCHED, REFLOW }

    /** Stage all replacements before committing: a fallback must see the old animation targets. */
    fun repaintFields(affected: Set<BindingIndex.Target>): Repaint {
        if (targets !== layers || inert.isNotEmpty()) return Repaint.REFLOW
        val replacements = mutableMapOf<Int, Placed>()
        for (target in affected) {
            val source = target.source
            val owner = target.owner
            val indices = if (owner == null) listOfNotNull(componentLayers[source.id])
                else templateLayers[source.id].orEmpty()
            for (i in indices) {
                val p = layers[i]
                val old = p.node
                val row = if (owner == null) emptyMap() else bindings.row(old.id, old.itemId)
                val prefix = if (owner == null) "" else old.id.dropLast(source.id.length)
                val next = bindings.resolve(source, row, prefix)
                if (next == old) continue
                // Inherited disablement, clip masks and hit occlusion depend on other layers.
                if ((next.enabled != old.enabled && p.parents.any { node(it)?.enabled != true }) ||
                    interactive(old) != interactive(next) ||
                    old.type == Kind.ICON && old.text.isEmpty() != next.text.isEmpty()) return Repaint.REFLOW
                replacements[i] = p.copy(node = next)
            }
        }
        for ((i, p) in replacements) {
            val old = layers[i].node
            layers[i] = p
            placedById[p.node.id] = p
            damage.mark(i, DirtyFlag.CONTENT)
            if (old.color != p.node.color || old.enabled != p.node.enabled) damage.mark(i, DirtyFlag.STYLE)
            if (old.action != null || old.type.control) damage.mark(i, DirtyFlag.INTERACTION)
        }
        return if (replacements.isEmpty()) Repaint.UNCHANGED else Repaint.PATCHED
    }

    /** A content-only update cannot move boxes or alter hit targets. Never use this
     * path for conditional trees, transitions, or when a control binding changed. */
    fun repaintRows(dirty: Set<String>, edits: List<RowEdit>): Boolean {
        if (targets !== layers || inert.isNotEmpty()) return false
        val changes = edits.groupBy { it.source }
        val replacements=mutableMapOf<Int,Placed>()
        for (id in dirty) {
            val root = node(id) ?: return false
            val spec = root.repeat ?: return false
            val batch = changes[spec.source] ?: return false
            val ids = batch.flatMapTo(hashSetOf()) { edit -> edit.rows.map { it.getValue("id") } }
            val templates = spec.template.walk()
            if (templates.any { it.visibleIf != null || it.visibleWhen != "true" || it.transitions.spatial || it.actionContext != null &&
                batch.any { edit -> edit.rows.any { row -> row.keys.any { key -> it.actionContext.contains("item.$key}") } } } }) return false
            val definitions = templates.associateBy { it.id }
            for (rowId in ids) {
                val indices = rowLayers["$id/$rowId"] ?: continue
                val row = bindings.store(spec.source).get(rowId) ?: return false
                for (index in indices) {
                    val p = layers[index]
                    val n = p.node
                    val raw = definitions[n.id.substringAfterLast('/')] ?: return false
                    val next = bindings.resolve(raw, row, "$id/$rowId/")
                    if (next.enabled != n.enabled || next.actionContext != n.actionContext ||
                        interactive(next) != interactive(n)) return false
                    if (next != n) replacements[index] = p.copy(node = next)
                    // Even unchanged buttons need the new row snapshot after flush.
                    if (n.action != null) damage.mark(index, DirtyFlag.INTERACTION)
                }
            }
        }
        replacements.forEach { (i, p) ->
            layers[i] = p
            placedById[p.node.id] = p
            damage.mark(i, DirtyFlag.CONTENT)
        }
        return true
    }

    fun placed(id: String) = placedById[id]
    fun node(id: String): Node? = placedById[id]?.node
    val layers = mutableListOf<Placed>()
    val ranges = mutableMapOf<String,IntRange>()
    val limits = mutableMapOf<String,Int>()
    private val stopValues = linkedMapOf<String,List<Int>>()
    val stops: Map<String,List<Int>> get() = stopValues
    private val childStarts = mutableMapOf<String, Map<String, Int>>()
    fun childStart(scroll: String, child: String): Int? = childStarts[scroll]?.get(child)
    private val depthPlan = screen.depthPlans.getValue(page)
    val depths: DoubleArray
    val scrollbars = mutableMapOf<String, Scrollbar>()
    val scrollExtents = mutableMapOf<String, ScrollExtent>()
    private val canvas = if (screen.fullscreen) OVERSCAN else DESIGN
    private val time = tick
    private val scroll = offsets
    // Keep only solved child slots, never a chain of prior layouts. The slots
    // are unscaled local units; clipping, motion and hit boxes remain frame-local.
    private data class Flow(val children: List<Node>, val slots: List<Rect>, val order: List<Int>)
    private data class Boundary(val source: Node, val slot: Rect, val clip: Rect, val zoom: Double,
        val path: List<String>, val flexW: Double?, val flexH: Double?, val opacity: Double, val enabled: Boolean)
    private val index = screen.bindingIndexes.getValue(page)
    private val flows = if (index.fixed && !validating) mutableMapOf<String, Flow>() else null
    private val entries = hashMapOf<String, Boundary>()
    fun canReflow(id: String) = id in entries && placedById.containsKey(id) && targets === layers
    private var priorFlow: Map<String, Flow>? = null
    private var priorNodes: Map<String, Placed>? = null
    var solvedFlows = 0
        private set

    private fun reflow(base: Layout, id: String) {
        val edge = base.entries.getValue(id)
        val at = base.layers.indexOfFirst { it.node.id == id }
        check(at >= 0)
        var end = at + 1
        while (end < base.layers.size && id in base.layers[end].parents) end++
        entries.putAll(base.entries.filterValues { id !in it.path })
        flows?.putAll(base.flows.orEmpty())
        // Invalidate hidden descendants too: their old slots must not return on reveal.
        edge.source.walk().forEach { flows?.remove(it.id) }
        layers.addAll(base.layers.subList(0,at))
        visit(edge.source,edge.slot,edge.clip,edge.zoom,edge.path,edge.flexW,edge.flexH,
            opacity=edge.opacity,enabled=edge.enabled)
        layers.addAll(base.layers.subList(end,base.layers.size))
    }

    init {
        if (reuse == null) bindings.prepare(page, offsets)
        val move = if (exitTick!=null) screen.exit.at(exitTick) else screen.transition.at(time)
        val origin = if (layerBox == null) DESIGN.copy(x = move.x, y = move.y) else Rect(
            layerBox.cx - layerBox.w * move.scale / 2 + move.x,
            layerBox.cy - layerBox.h * move.scale / 2 + move.y,
            layerBox.w.toDouble(), layerBox.h.toDouble())
        when {
            reuse != null && boundary != null -> reflow(reuse, boundary)
            reuse != null && composeOnly -> {
                // A FLIP track only changes the presented pose, not the solved targets.
                layers.addAll(reuse.targets)
                entries.putAll(reuse.entries)
                flows?.putAll(reuse.flows.orEmpty())
                limits.putAll(reuse.limits)
                ranges.putAll(reuse.ranges)
                stopValues.putAll(reuse.stopValues)
                childStarts.putAll(reuse.childStarts)
            }
            else -> {
                priorFlow = reuse?.flows
                priorNodes = reuse?.takeIf { it.targets === it.layers }?.placedById
                visit(screen.pages.getValue(page), origin, canvas, move.scale, emptyList(), opacity=move.alpha)
                priorFlow = null
                priorNodes = null
            }
        }
        require(layers.size<=DepthPlan.MAX_SLOTS && layers.sumOf { it.cost }<=360) { "Visible component budget exceeded" }
        if (screen.animated.getValue(page) && engine != null) {
            // Ambiguous shared names fall back to normal stable identities.
            val shared = layers.mapNotNull { it.node.transitions.sharedKey }.groupingBy { it }.eachCount()
            for (i in layers.indices) {
                val key = layers[i].node.transitions.sharedKey ?: continue
                if (shared[key] == 1) {
                    val name = "@$key/${layers[i].node.type}"
                    layers[i] = layers[i].copy(identity=name,paintKey=name)
                }
            }
            previous?.let { engine.plan(it,layers) }
        }
        if (engine?.active == true) {
            targets = layers.toList()
            layers.clear()
            engine.compose(targets,layers,inert,canvas)
        } else targets = layers
        placedById = layers.filterNot { it.retired }.associateByTo(hashMapOf()) { it.node.id }
        depths = depthPlan.resolve(layers)
        // The clipping thumb is painted after its own subtree, but below later siblings.
        for ((i, placed) in layers.withIndex()) {
            val n = placed.node
            if (n.id in inert) continue
            val limit = limits[n.id] ?: continue
            val style = n.scrollSpec.scrollbar
            if (limit == 0 || !placed.whole || style.width == 0) continue
            val b = placed.box
            val extent = if (n.column) b.h else b.w
            if (extent < 2) continue
            val cross = if (n.column) b.w else b.h
            val width = style.width.coerceAtMost(cross)
            if (width == 0) continue
            val maximum = extent - 1
            val minimum = minOf(maximum, maxOf(4, width * 2))
            val logical = ScrollExtent.of(n, bindings.pageStatuses[n.id], limit)
            scrollExtents[n.id] = logical
            val thumb = (extent * extent / (extent + logical.limit * placed.zoom)).roundToInt().coerceIn(minimum, maximum)
            val offset = (scroll[n.id] ?: 0).coerceIn(0, limit)
            val pos = logical.position(offset,extent - thumb)
            val track = if (n.column) Box(b.x+b.w-width, b.y, width, b.h, b.overscan) else Box(b.x, b.y+b.h-width, b.w, width, b.overscan)
            val bar = if (n.column) Box(track.x, track.y+pos, width, thumb, b.overscan) else Box(track.x+pos, track.y, thumb, width, b.overscan)
            val last = maxOf(i, layers.indexOfLast { n.id in it.parents })
            scrollbars[n.id] = Scrollbar(bar, depths[last] - 0.016, track)
        }
    }
    private fun interactive(n: Node) = (n.type.control && n.meter == null) || n.action != null ||
        n.hint != null || !n.tooltip.isNullOrEmpty() || n.tooltipVisual != null || n.tooltipStack != null ||
        n.type == Kind.SCROLL || n.repeat != null || n.id in tips

    // A single background quad cannot know that a higher target covers it. Fall back
    // to server hit testing for overlaps, clipped/moving controls and scrollbar tracks.
    fun allowLocalHover(index: Int): Boolean {
        val p = layers[index]
        val n = p.node
        val input = n.type == Kind.INPUT && n.surface == "inset"
        if (!n.enabled || !p.whole || p.retired || p.passive || p.alpha < 1.0 || n.id in inert) return false
        if (!input && (n.surface != "raised" ||
            !(n.type == Kind.BUTTON || n.type == Kind.CHECKBOX || n.type == Kind.PANEL && n.action != null))) return false
        for (i in index+1 until layers.size) {
            val above = layers[i]
            if (p.box.overlaps(above.box) && !above.passive && (interactive(above.node) || above.node.blockInput)) return false
        }
        return scrollbars.values.none { it.track.overlaps(p.box) }
    }

    /** Pre-arm one unobstructed control near the cursor. The vertex shader
     * decides entry and exit per frame; click authority stays with hit(). */
    fun cursorHint(x: Double, y: Double, target: Placed?): Placed? {
        if (target != null && (target.node.type.control || target.node.action != null))
            return target.takeIf { it.node.enabled && it.node.meter == null }
        var distance = 18.0 * 18.0
        var best: Placed? = null
        for (i in layers.indices.reversed()) {
            val p = layers[i]
            val n = p.node
            if (!n.type.control && n.action == null) continue
            val b = p.box
            val dx = x - x.coerceIn(b.x.toDouble(),(b.x+b.w).toDouble())
            val dy = y - y.coerceIn(b.y.toDouble(),(b.y+b.h).toDouble())
            val d = dx*dx + dy*dy
            if (d >= distance || !allowLocalHover(i)) continue
            distance = d
            best = p
        }
        return best
    }

    fun hit(x: Double, y: Double, clipItems: Boolean = false): Placed? {
        for (i in layers.indices.reversed()) {
            val p = layers[i]
            if (!p.box.contains(x, y)) continue
            val n = p.node
            if (n.id in inert) continue
            if (!p.passive && n.blockInput && !interactive(n)) return null
            if (p.passive || !interactive(n) || (n.type == Kind.SLIDER && !p.whole)) continue
            if (p.whole || n.type.container || n.type.control || n.type.bitmap ||
                (clipItems && n.type == Kind.ITEM && p.itemClip(screen.scale, depths[i] - 0.009) != null)) return p
        }
        return null
    }
    private val tips = screen.tips
    private fun fittedHeight(n: Node, row: Row): Double {
        val repeat = n.repeat
        val inside = if (repeat != null) {
            val count = bindings.rows(n).size
            count * (repeat.rowHeight + n.gap).toDouble() - n.gap
        } else {
            val heights = n.flowChildren.asSequence()
                .filter { validating || bindings.visible(it,row) }
                .map { if (it.fitContent) fittedHeight(it,row) else it.h?.toDouble() ?: 0.0 }
                .filter { it > 0.0 }.toList()
            if (n.type == Kind.STACK) heights.maxOrNull() ?: 0.0
            else heights.sum() + (heights.size-1)*n.gap
        }
        return if (inside > 0) inside + n.padding*2 else 0.0
    }

    private fun visit(source: Node, slot: Rect, clip: Rect, zoom: Double, path: List<String>, flexW: Double?=null, flexH: Double?=null,
                      row: Row=emptyMap(), prefix: String="", opacity: Double=1.0, enabled: Boolean=true, viewportIndex: Int=0, passive: Boolean=false) {
        if (source.type == Kind.TOOLTIP || (!validating && !bindings.visible(source,row))) return
        if (flows != null && path.isNotEmpty() && source.id in index.boundaryIds) {
            entries[source.id] = Boundary(source,slot,clip,zoom,path,flexW,flexH,opacity,enabled)
        }
        val bound = priorNodes?.get(source.id)?.node ?: bindings.resolve(source,row,prefix)
        val n = if(enabled) bound else bound.copy(enabled=false)
        val entry = n.motion.at(when {
            n.replayOn != null -> replayTicks[source.id] ?: n.motion.duration
            n.loop && n.motion.duration > 0 -> time % n.motion.duration
            else -> time
        })
        val over = if (hover==n.id && n.enabled) n.hover.at(hoverTick) else null
        val down = if (pressed==n.id && n.enabled) n.press.at(pressTick) else null
        val anim = if (over==null && down==null) entry else Frame(time,
            entry.x+(over?.x ?: 0.0)+(down?.x ?: 0.0),entry.y+(over?.y ?: 0.0)+(down?.y ?: 0.0),
            entry.scale*(over?.scale ?: 1.0)*(down?.scale ?: 1.0),"linear",
            entry.alpha*(over?.alpha ?: 1.0)*(down?.alpha ?: 1.0))
        val alpha=opacity*anim.alpha
        if(!validating && alpha<=0) return
        val scale = zoom * anim.scale
        val width = flexW ?: n.w?.toDouble() ?: slot.w * (n.widthRatio ?: 1.0)
        val height = flexH ?: if (n.fitContent) fittedHeight(source,row)
            else n.h?.toDouble() ?: slot.h * (n.heightRatio ?: 1.0)
        if (n.fitContent && height == 0.0) return
        val w = width * anim.scale
        val h = height * anim.scale
        val r = Rect(slot.x + (n.x + anim.x + slot.w*n.anchor.x - w*n.pivot.x)*zoom,
            slot.y + (n.y + anim.y + slot.h*n.anchor.y - h*n.pivot.y)*zoom, w*zoom,h*zoom)
        // The camera, minimap and input keep the same logical centre. Only expand the
        // culling mask of a full-size canvas; local panes still clip to their own boxes.
        val bleed = screen.fullscreen && n.type == Kind.CANVAS && width == DESIGN.w && height == DESIGN.h && n.padding == 0
        val visible = r.intersect(clip)
        if (visible == null && outside != null && !bleed && path.none { id ->
                layers.any { it.node.id == id && (it.node.type == Kind.SCROLL || it.node.type == Kind.CANVAS) }
            }) outside(n.id)
        visible?.box(screen.fullscreen)?.let {
            // Reuse the actor at each template slot. Input still addresses the stable data row.
            val key = if (prefix.isEmpty() || prefix.substringBefore('/') in screen.movingLists) n.id else "${source.id}/@$viewportIndex"
            val marker = n.action?.takeIf { it.startsWith("canvas-map:") }
                ?.let { action -> canvases.view(action.substringAfter(':'))?.mark(visible) }
            layers += Placed(n,r,visible,it,scale,path,alpha,depthPlan.slot(source,viewportIndex),key,
                mapMarker=marker,captionClip=if(n.type == Kind.ICON && n.text.isNotEmpty()) clip else null,passive=passive,bleed=bleed)
        }
        if (n.children.isEmpty() && n.repeat==null) return
        val pw = width - n.padding * 2
        val ph = height - n.padding * 2
        require(pw>0 && ph>0) { "${n.id}: padding consumes content" }
        val left=r.x+n.padding*scale; val top=r.y+n.padding*scale
        val childClip = if (!bleed && (n.clip || n.type == Kind.SCROLL || n.repeat!=null)) (clip.intersect(Rect(left,top,pw*scale,ph*scale)) ?: if(validating) canvas else return) else clip
        val ancestry = path+n.id
        val gap=n.gap.toDouble()
        val repeat=n.repeat
        if (repeat != null) {
            if (n.canvas != null) {
                val view = canvases.prepare(n,bindings,pw,ph)
                val camera = view.camera
                val factor = camera.zoom*scale
                var index = 0
                for (cell in view.cells) {
                    val x = left+pw*scale/2+(cell.x-camera.x-cell.w/2)*factor
                    val y = top+ph*scale/2+(cell.y-camera.y-cell.h/2)*factor
                    if (cell.opacity <= 0 || x >= childClip.x+childClip.w || y >= childClip.y+childClip.h ||
                        x+cell.w*factor <= childClip.x || y+cell.h*factor <= childClip.y) continue
                    val template = if (cell.tint != null) repeat.template.copy(color=cell.tint) else repeat.template
                    visit(template,Rect(x,y,cell.w,cell.h),childClip,factor,ancestry,row=cell.row,
                        prefix="${n.id}/${cell.row.getValue("id")}/",opacity=alpha*cell.opacity,
                        enabled=n.enabled,viewportIndex=index,passive=cell.passive)
                    if (++index == n.canvas.capacity) break
                }
                return
            }
            val window=bindings.window(n)
            val grid=n.type==Kind.GRID
            if (grid) {
                ranges[n.id] = window.offset until window.offset + window.rows.size
                val columns=n.columns
                val cw=(pw+gap)/columns-gap
                val ch=(ph+gap)/repeat.rows-gap
                require(cw>0 && ch>0) { "${n.id}: invalid template cell" }
                for (i in window.rows.indices) {
                    val item=window.rows[i]
                    val cell=Rect(left+i%columns*(cw+gap)*scale,top+(i/columns*(ch+gap))*scale,cw,ch)
                    visit(repeat.template,cell,childClip,scale,ancestry,row=item,prefix="${n.id}/${item.getValue("id")}/",opacity=alpha,enabled=n.enabled,viewportIndex=i)
                }
            } else {
                val main=repeat.rowHeight.toDouble()
                val pitch=main+gap
                val viewport=if(n.column) ph else pw
                val limit=kotlin.math.ceil(maxOf(0.0,pitch*window.rows.size-gap-viewport)).toInt()
                if (!n.fitContent) limits[n.id]=limit
                val offset=(scroll[n.id] ?: 0).coerceIn(0,limit)
                val visibleStart=if(n.column) (childClip.y-top)/scale else (childClip.x-left)/scale
                val visibleEnd=if(n.column) (childClip.y+childClip.h-top)/scale else (childClip.x+childClip.w-left)/scale
                val first=kotlin.math.floor((offset+visibleStart)/pitch).toInt().coerceAtLeast(0)
                val end=minOf(window.rows.size,kotlin.math.ceil((offset+visibleEnd)/pitch).toInt())
                ranges[n.id] = first until end
                for (i in first until end) {
                    val item=window.rows[i]
                    val cell=if(n.column) Rect(left,top+(i*pitch-offset)*scale,pw,main)
                        else Rect(left+(i*pitch-offset)*scale,top,main,ph)
                    visit(repeat.template,cell,childClip,scale,ancestry,row=item,prefix="${n.id}/${item.getValue("id")}/",opacity=alpha,enabled=n.enabled,viewportIndex=i-first)
                }
            }
            return
        }
        val solved = priorFlow?.get(n.id) ?: solveFlow(n,row,pw,ph)
        flows?.put(n.id,solved)
        val children = solved.children
        val slots = solved.slots
        // A zoom rail is a stationary click target; its children decorate the live
        // value. Slide them without moving the track itself or its clipping mask.
        val thumbOffset = if (n.type == Kind.STACK && n.action?.startsWith("canvas-zoom:") == true)
            (canvases.view(n.action.substringAfter(':'))?.zoomFraction ?: 0.0)*pw else 0.0
        // A subtree is a stacking context; sorting never changes flex/grid allocation.
        val flow=n.type==Kind.FLEX || n.type==Kind.SCROLL
        val order = solved.order
        for (i in order) {
            val s=slots[i]
            visit(children[i],s.copy(x=left+(s.x+thumbOffset)*scale,y=top+s.y*scale),childClip,scale,ancestry,
                s.w.takeIf { flow && !n.column },s.h.takeIf { flow && n.column },row,prefix,alpha,n.enabled,viewportIndex,passive)
        }
    }

    private fun solveFlow(n: Node, row: Row, pw: Double, ph: Double): Flow {
        solvedFlows++
        val gap = n.gap.toDouble()
        val active = n.flowChildren.filter { validating || bindings.visible(it,row) }
        val fitted = active.filter { it.fitContent }.associate { it.id to fittedHeight(it,row) }
        val children = active.filterNot { fitted[it.id]==0.0 }
        if (children.isEmpty()) {
            if (n.type == Kind.SCROLL) {
                limits[n.id] = 0
                stopValues[n.id] = listOf(0)
            }
            return Flow(emptyList(), emptyList(), emptyList())
        }
        val slots = when (n.type) {
            Kind.GRID -> {
                val rows = (children.size+n.columns-1)/n.columns
                val cw=(pw+gap)/n.columns-gap; val ch=(ph+gap)/rows-gap
                require(cw>0 && ch>0) { "${n.id}: empty grid cells" }
                children.indices.map { Rect(it%n.columns*(cw+gap),it/n.columns*(ch+gap),cw,ch) }
            }
            Kind.FLEX, Kind.SCROLL -> {
                val extent = if(n.column) ph else pw
                val sizes=children.map {
                    val ratio=if(n.column) it.heightRatio else it.widthRatio
                    fitted[it.id] ?: (if(n.column) it.h else it.w)?.toDouble() ?: extent * (ratio ?: 0.0)
                }
                val free=extent-sizes.sum()-gap*(children.size-1)
                val weight=children.sumOf { it.grow }
                val lengths=children.mapIndexed { i,c ->
                    val length=sizes[i]+if(weight>0) maxOf(0.0,free)*c.grow/weight else 0.0
                    require(length>0) { "${c.id}: provide positive main-axis size or available grow space" }
                    length
                }
                val content=lengths.sum()+gap*(children.size-1)
                val limit=kotlin.math.ceil(maxOf(0.0,content-extent)).toInt()
                if(n.type==Kind.SCROLL) {
                    limits[n.id]=limit
                    val starts=linkedMapOf<String,Int>()
                    var start=0.0
                    for (i in children.indices) {
                        starts[children[i].id]=start.roundToInt()
                        start+=lengths[i]+gap
                    }
                    childStarts[n.id]=starts
                    stopValues[n.id]=(starts.values.map { it.coerceAtMost(limit) }+limit).distinct()
                }
                var pos= -(scroll[n.id] ?: 0).coerceIn(0,limit).toDouble()
                children.indices.map { i ->
                    val length=lengths[i]
                    val cell=if(n.column) Rect(0.0,pos,pw,length) else Rect(pos,0.0,length,ph)
                    pos+=length+gap; cell
                }
            }
            else -> List(children.size) { Rect(0.0,0.0,pw,ph) }
        }
        val order=if(children.size==n.flowChildren.size) n.paintOrder else children.indices.sortedBy { children[it].z }
        return Flow(children,slots,order)
    }
}

/** Encode margin fractions in a bitmap quad. Single-axis scrolling retains 12 bits per edge. */
internal fun crop(rect: Rect, visible: Rect): Pair<Int,Int> {
    fun margin(delta: Double, extent: Double, levels: Int) = (delta/extent*levels).roundToInt().coerceIn(0,levels)
    val l=visible.x-rect.x; val r=rect.x+rect.w-visible.x-visible.w
    val t=visible.y-rect.y; val b=rect.y+rect.h-visible.y-visible.h
    val horizontal=l>0.00001 || r>0.00001
    val vertical=t>0.00001 || b>0.00001
    if(!horizontal && !vertical) return 255 to 0xffffff
    if(!vertical) return 247 to ((margin(l,rect.w,4095) shl 12) or margin(r,rect.w,4095))
    if(!horizontal) return 248 to ((margin(t,rect.h,4095) shl 12) or margin(b,rect.h,4095))
    return 249 to ((margin(l,rect.w,63) shl 18) or (margin(t,rect.h,63) shl 12) or
        (margin(r,rect.w,63) shl 6) or margin(b,rect.h,63))
}

internal data class Caption(val box: Box, val size: Double)

/** Captions never extend the hit box. Suppress them if they would bleed outside the viewport. */
internal fun Placed.caption(advance: (Int) -> Int = ::vanillaAdvance): Caption? {
    val viewport = captionClip ?: return null
    if (!whole || zoom < .72) return null
    // Extra strips exposed by non-16:9 windows are paint only. Don't float the
    // captions of inaccessible nodes along the edge above the fixed controls.
    val clip = if (box.overscan) viewport.intersect(DESIGN) ?: return null else viewport
    val size = node.size * zoom.coerceIn(.8,1.0)
    val width = (node.text.codePoints().toArray().sumOf { advance(it) }*size+6).roundToInt()
    val height = (size*10+3).roundToInt()
    val x = (box.cx-width/2.0).roundToInt()
    val y = box.y+box.h+1
    if (x<clip.x || y<clip.y || x+width>clip.x+clip.w || y+height>clip.y+clip.h) return null
    return Caption(Box(x,y,width,height,box.overscan),size)
}
