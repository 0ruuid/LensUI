package com.hiusers.mc.lensui.core

import kotlin.math.roundToInt
import kotlin.math.sign

/** All mutable screen data belongs to a single viewer. UI definitions can be shared. */
internal class TreeState(private val screen: TreeScreen, val bindings: Bindings = Bindings(screen),
                         private val clipItems: Boolean = false,
                         val pointer: Pointer = Pointer(screen.sensitivity, screen.localSensitivity),
                         private var layerBox: Box? = null) {
    val layerAlpha get() = exitTick?.let { screen.exit.at(it).alpha } ?: screen.transition.at(frame).alpha

    fun position(box: Box) {
        if (layerBox == box) return
        layerBox = box
        layout = arrange()
        presented = null
    }

    fun suspendInteraction() {
        presented = null
        canvases.release()
        scrollbarDrag = null
        regions.values.forEach { it.settleAt(it.offset) }
        pendingEffects.clear()
        inputDelay = 0
        val animated = hover != null || pressed != null && (node(pressed!!)?.press?.duration ?: 0) > 0
        hover = null
        pressed = null
        resting = null
        if (animated) layout = arrange()
    }

    val values get() = bindings.values
    private val regions = mutableMapOf<String, ScrollRegionState>()
    private fun region(id: String) = regions.getOrPut(id, ::ScrollRegionState)
    var page = screen.initial; private set
    private val trail = ArrayDeque<String>()
    val history get() = trail.toList()
    val canGoBack get() = trail.isNotEmpty()
    val closing get() = exitTick != null
    var field: String? = null; private set
    val selected get() = bindings.selectedKey
    var frame = 0; private set
    var pressed: String? = null; private set
    private var inputDelay = 0
    private val animations = AnimationEngine()
    private var pressAge = 0
    private var pressLength = 0
    private var hover: String? = null
    private var hoverAge = 0
    private var resting: Box? = null
    private var hoverLength = 0
    private var exitTick: Int? = null
    val finished get() = exitTick == screen.exit.duration
    private data class Backup(
        val text: String, val scroll: Map<String,ScrollRegionState>,
        val pages: Map<String,Int>, val choice: String?
    )
    private lateinit var before: Backup
    private data class Anchor(val item: String?, val inside: Int, val numeric: Int)
    private data class ScrollHit(val id: String, val bar: Scrollbar, val thumb: Boolean)
    private data class ScrollDrag(
        val id: String, val grab: Double, var lastX: Double, var lastY: Double, var idleTicks: Int = 0
    )
    internal val canvases = CanvasState()
    private var scrollbarDrag: ScrollDrag? = null
    private val pendingEffects = ArrayDeque<Effect>()
    var contentPasses = 0L; private set
    val layoutMicros = MetricSamples()
    val transformMicros = MetricSamples()
    val localMicros = MetricSamples()
    var layoutCount = 0L; private set
    var transformPasses = 0L; private set
    var localLayouts = 0L; private set
    var flowSolves = 0L; private set
    val renderRevision get() = layoutCount + contentPasses + transformPasses + localLayouts
    private val index get() = screen.bindingIndexes.getValue(page)
    private val busy get() = field != null || closing || animations.active || tweenFrom != null
    var layout = arrange(); private set

    private fun node(id: String): Node? = layout.node(id)

    private fun scrollNodes(): List<Node> = layout.limits.keys.mapNotNull(layout::node)

    private fun arrange(previous: Layout? = null, reuse: Layout? = null,
                        boundary: String? = null, composeOnly: Boolean = false): Layout {
        val started = System.nanoTime()
        bindings.editing = field
        bindings.status["session.page"] = page
        bindings.status["session.canBack"] = canGoBack.toString()
        bindings.status["session.depth"] = trail.size.toString()
        val next = Layout(screen,page,frame,regions.mapValues { it.value.offset },bindings=bindings,hover=hover,hoverTick=hoverAge,
            pressed=pressed,pressTick=pressAge,exitTick=exitTick,replayTicks=animations.replayTicks,engine=animations,previous=previous,canvases=canvases,layerBox=layerBox,
            reuse=reuse,boundary=boundary,composeOnly=composeOnly)
        flowSolves += next.solvedFlows
        // Layout already clamps its input while calculating boxes. Keep the state clamped too;
        // do not build a second layout just to normalize an offset.
        for ((id, limit) in next.limits) regions[id]?.clamp(limit)
        val elapsed = (System.nanoTime()-started)/1000
        when {
            boundary != null -> { localLayouts++; localMicros.add(elapsed) }
            reuse != null -> { transformPasses++; transformMicros.add(elapsed) }
            else -> { layoutCount++; layoutMicros.add(elapsed) }
        }
        return next
    }

    fun offset(id: String) = regions[id]?.offset ?: 0
    fun targetOffset(id: String) = regions[id]?.target ?: 0
    fun takePendingEffect(): Effect? = if (pendingEffects.isEmpty()) null else pendingEffects.removeFirst()
    fun clearPendingEffects() = pendingEffects.clear()
    private fun queue(effect: Effect?) { if (effect != null) pendingEffects.addLast(effect) }
    val draggedScrollbarId get() = scrollbarDrag?.id
    val draggingScrollbar get() = scrollbarDrag != null

    fun scrollbarVisible(n: Node): Boolean {
        if (!n.enabled) return false
        val ticks = n.scrollSpec.scrollbar.autoHideTicks
        return ticks == 0 || (regions[n.id]?.age ?: 0) < ticks || scrollbarDrag?.id == n.id
    }

    private fun scrollbarHit(x: Double, y: Double, geometry: Layout = layout,
                             visible: (Node) -> Boolean = ::scrollbarVisible): ScrollHit? {
        val under = geometry.hit(x,y,clipItems)
        val underIndex = geometry.layers.indexOf(under)
        return geometry.scrollbars.mapNotNull { (id, bar) ->
            val n = geometry.node(id) ?: return@mapNotNull null
            if (!visible(n) || !bar.track.contains(x,y)) return@mapNotNull null
            if (under != null && under.node.id != id && underIndex >= 0 &&
                bar.depth >= geometry.depths[underIndex]) return@mapNotNull null
            ScrollHit(id,bar,bar.box.contains(x,y))
        }.minByOrNull { it.bar.depth }
    }

    private data class Presented(
        val navigation: Long, val layout: Layout, val bars: Set<String>,
        val selection: String?, val item: String?, val fields: Map<String, String>,
        val actionable: MutableMap<String,Row>,
    )
    private var navigation = 0L
    private var presented: Presented? = null
    private var tweenFrom: Layout? = null

    /** Called after packet emission. A data refresh may prepare another layout before the next flush. */
    fun markPresented(interpolating: Boolean = false) {
        if (interpolating) tweenFrom = presented?.layout
        val damage = layout.damage
        val prior = presented
        val bars = layout.scrollbars.keys.filterTo(mutableSetOf()) {
            layout.node(it)?.let(::scrollbarVisible) == true
        }
        if (prior != null && prior.layout === layout && !damage.full) {
            for (index in damage.indices) {
                if (!damage.has(index, DirtyFlag.INTERACTION)) continue
                val n = layout.layers[index].node
                if (n.itemId != null && n.action != null) prior.actionable[n.id] = bindings.row(n.id, n.itemId)
            }
            if (bars != prior.bars) presented = prior.copy(bars = bars)
        } else {
            presented = Presented(navigation, layout, bars, selected, bindings.selectedId, values.toMap(),
                layout.layers.asSequence().filter {
                    it.node.itemId != null && it.node.action != null && !it.retired
                }.associateTo(hashMapOf()) { it.node.id to bindings.row(it.node.id, it.node.itemId) })
        }
        damage.clear()
    }

    private fun presentedAtPointer(): Presented? = presented?.takeIf { it.navigation == navigation && !closing && field == null }

    fun presentedControl(): Node? {
        val shown = presentedAtPointer() ?: return null
        val x = pointer.x
        val y = pointer.y
        if (scrollbarHit(x,y,shown.layout) { it.id in shown.bars } != null) return null
        val then = shown.layout.hit(x,y,clipItems) ?: return null
        if (shown.layout.pendingInteraction(then.node.id)) return null
        val now = focus() ?: return null
        val n = now.node
        // During native interpolation either endpoint may still be visible.
        // Accept only when the hit resolves to the same control at both ends.
        tweenFrom?.let { from ->
            val previous = from.hit(x,y,clipItems)?.node ?: return null
            if (previous.id != n.id || previous.itemId != n.itemId || previous.action != n.action ||
                previous.actionContext != n.actionContext || !previous.enabled) return null
        }
        if (!then.node.enabled || !n.enabled || then.node.id != n.id || then.node.type != n.type ||
            then.node.action != n.action || then.node.itemId != n.itemId ||
            n.actionContext == "" || then.node.actionContext != n.actionContext) return null
        if (n.type == Kind.SLIDER && then.bounds != now.bounds) return null
        if (n.itemId!=null && n.action!=null) {
            val captured=shown.actionable[n.id] ?: return null
            val actual=bindings.row(n.id,n.itemId)
            if (captured != actual || captured.visuals()!=actual.visuals()) return null
        }
        val action = n.action
        if (action?.substringBefore(':') in setOf("emit", "kether", "modal", "popover", "resolve") &&
            (shown.fields != values || (n.itemId == null && (shown.selection != selected || shown.item != bindings.selectedId)))) return null
        return n
    }

    /** The real client may still show the previous frame. Reject a change of target instead of redirecting the click. */
    fun clickPresented(allow: (Node) -> Boolean): Effect? {
        val shown = presentedAtPointer() ?: return null
        if (canvases.dragging) return null
        if (draggingScrollbar) return click()
        val before = scrollbarHit(pointer.x,pointer.y,shown.layout) { it.id in shown.bars }
        val after = scrollbarHit(pointer.x,pointer.y)
        if (before != null || after != null) return if (before != null && before == after) click() else null
        val control = presentedControl() ?: return null
        return if (allow(control) && presentedControl()?.id == control.id) click(allow) else null
    }

    // Use true start/stop edges. Do not turn a swing into a latch, or release over
    // a node into a synthetic click. The last rotation can arrive in the release tick.
    fun pan(source: PanSource, down: Boolean): Boolean {
        if (field != null || closing || draggingScrollbar) return false
        if (down) {
            if (canvases.dragging) return false
            val hit = focus() ?: return false
            val id = (hit.parents + hit.node.id).lastOrNull { node(it)?.type == Kind.CANVAS } ?: return false
            if (node(id)?.enabled != true) return false
            animations.scroll(id)
            canvases.capture(id,pointer,source)
        } else {
            if (!canvases.heldBy(source)) return false
            canvases.move(layout,pointer)
            canvases.release()
        }
        layout = arrange()
        return true
    }

    fun scrollbarAtPointer() = scrollbarHit(pointer.x,pointer.y) != null
    fun scrollbarTarget() = scrollbarHit(pointer.x,pointer.y)?.id?.let(::node)

    /** The old protocol has no reliable mouse-up packet; the next click releases the capture. */
    fun focus() = if (exitTick!=null || canvases.dragging || scrollbarAtPointer()) null else layout.hit(pointer.x,pointer.y,clipItems)

    private fun captureAnchors(): Map<String,Anchor> = buildMap {
        for (n in scrollNodes()) {
            val current = offset(n.id)
            if (n.repeat != null) {
                val pitch = (n.repeat.rowHeight+n.gap).coerceAtLeast(1)
                val index = current/pitch
                put(n.id,Anchor(bindings.rows(n).getOrNull(index)?.get("id"),current-index*pitch,current))
            } else {
                val starts = staticScrollStops(layout,n.id).take(n.flowChildren.size)
                val index = starts.indices.lastOrNull { starts[it] <= current } ?: 0
                val start = starts.getOrNull(index) ?: 0
                put(n.id,Anchor(n.flowChildren.getOrNull(index)?.id,(current-start).coerceAtLeast(0),current))
            }
        }
    }

    private fun restoreAnchor(n: Node, anchor: Anchor) {
        val value = when {
            n.repeat != null -> dynamicRowIndex(n,bindings,anchor.item)?.let {
                dynamicRowOffset(n,it,anchor.inside)
            } ?: anchor.numeric
            else -> staticAnchorOffset(n,layout,anchor.item,anchor.inside) ?: anchor.numeric
        }
        val delta = value-offset(n.id)
        if (delta == 0) return
        val region = region(n.id)
        region.offset = value
        region.target += delta
        region.motion = region.motion?.let { it.copy(start=it.start+delta,target=it.target+delta) }
    }

    fun refresh(patch: Dataset?=null, key: String?=null) =
        applyUpdates(patch, if (patch == null) setOf(key) else emptySet())

    /** No anchor capture or list scan for ordinary values. A full refresh always wins. */
    private fun applyFields(patch: Dataset): Boolean {
        val plan = index.scheduler.fields(bindings.dataset,patch,screen.structuralFields,busy)
        when (plan.work) {
            Work.NONE -> if (plan.dataChanged) bindings.mergeFields(patch)
            Work.PAINT, Work.INTERACTION -> {
                bindings.mergeFields(patch)
                when (layout.repaintFields(plan.targets)) {
                    Layout.Repaint.UNCHANGED -> Unit
                    Layout.Repaint.PATCHED -> contentPasses++
                    Layout.Repaint.REFLOW -> layout = arrange(layout)
                }
            }
            Work.LAYOUT -> {
                val id = plan.boundary ?: return false
                if (screen.animated.getValue(page) || !layout.canReflow(id)) return false
                bindings.mergeFields(patch)
                layout = arrange(reuse=layout, boundary=id)
            }
            else -> return false
        }
        return true
    }

    fun applyUpdates(patch: Dataset?, invalidations: Set<String?>, edits: List<RowEdit> = emptyList(),
                     gridPage: Pair<String, Int>? = null) {
        if (null in invalidations) bindings.refresh()
        else invalidations.forEach { bindings.refresh(it) }
        if (patch == null && edits.isEmpty()) {
            layout=arrange(if (field == null && !closing) layout else null)
            return
        }
        if (patch != null && edits.isEmpty() && invalidations.isEmpty() && gridPage == null &&
            applyFields(patch)) return
        if (patch!=null && edits.isNotEmpty()) bindings.validateReplacement(patch,edits)
        val anchors = captureAnchors()
        val previous = bindings.dataset.fields
        val changed = patch?.let(bindings::update)?.toMutableSet() ?: mutableSetOf()
        // A replacement clears the prior page. Restore the new window index
        // before arranging so transitions never see an intermediate first page.
        if (gridPage != null) bindings.pages[gridPage.first] = gridPage.second
        if (edits.isNotEmpty()) {
            changed += bindings.edit(edits, layout.visibleRows)
            if (patch==null && invalidations.isEmpty()) {
                when (index.scheduler.rows(changed,bindings.contentOnly,busy)) {
                    Work.NONE -> return
                    Work.INTERACTION -> if (layout.repaintRows(changed,edits)) {
                        contentPasses++
                        return
                    }
                    else -> Unit
                }
            }
        }
        val animate = !closing
        if (animate && field == null) animations.replay(screen.replays.getValue(page),previous,bindings.dataset.fields)
        val resets = bindings.takeScrollResets()
        val rearms = bindings.takeScrollRearms()
        // Restore the logical anchor before the single new layout. Layout then clamps shortened
        // regions and virtualizes from the restored row without a second layout pass.
        for (id in resets) {
            regions.remove(id)
            if (scrollbarDrag?.id == id) scrollbarDrag = null
        }
        for ((id,anchor) in anchors) if (id in changed && id !in resets) {
            node(id)?.let { restoreAnchor(it,anchor) }
        }
        layout=arrange(if (animate) layout else null)
        if (changed.isNotEmpty()) layout.damage.rebuild(DirtyFlag.CHILDREN)
        for (id in rearms) regions[id]?.rearm()
        // Cancelling a search must not resurrect a pre-refresh quote or an invalid page.
        if (field != null && changed.isNotEmpty()) {
            before = before.copy(scroll = before.scroll - changed,
                pages = before.pages - changed,
                choice = before.choice?.takeUnless { it.substringBefore('/') in changed })
        }
    }

    private fun markScrollActivity(id: String) { region(id).age = 0 }

    private fun endEffect(n: Node): Effect? {
        if (!n.enabled || n.type != Kind.SCROLL || n.repeat == null) return null
        val raw = n.scrollSpec.onEnd ?: return null
        if (!raw.startsWith("emit:")) return null
        val name = raw.removePrefix("emit:").takeIf { it.isNotEmpty() } ?: return null
        return Effect.Emit(page,n.id,name,values.toMap(),null)
    }

    private fun emitEndIfNeeded(id: String): Effect? {
        val region = region(id)
        region.endPending = false
        if (region.endEmitted) return null
        return node(id)?.let(::endEffect)?.also { region.endEmitted = true }
    }

    private fun applyOffset(id: String, requested: Int, user: Boolean, direction: Int,
                            animate: Boolean = true, snap: Boolean = false): Effect? {
        val n = node(id) ?: return null
        if (!n.enabled) return null
        animations.scroll(id)
        val limit = scrollLimit(layout,id)
        val next = if (snap) snapScrollOffset(requested,n,layout) else requested.coerceIn(0,limit)
        val region = region(id)
        val old = region.offset
        region.target = next
        region.age = 0
        if (next < limit) {
            region.endEmitted = false
            region.endPending = false
        }
        val smooth = if (animate) n.scrollSpec.smoothTicks else 0
        if (smooth == 0 || next == old) region.settleAt(next)
        else if (region.motion?.target != next) {
            region.motion = region.motion?.retarget(old, next, smooth) ?: ScrollMotion(old, next, smooth)
        }
        if (user && direction > 0 && next >= limit) {
            if (region.motion == null) return emitEndIfNeeded(id)
            region.endPending = true
        }
        return null
    }

    private fun itemOffset(n: Node, by: Int, current: Int = targetOffset(n.id)): Int {
        if (n.repeat != null) {
            val pitch = (n.repeat.rowHeight+n.gap).coerceAtLeast(1)
            val index = current/pitch + by + if (by < 0 && current%pitch != 0) 1 else 0
            return (index*pitch).coerceIn(0,scrollLimit(layout,n.id))
        }
        val stops = staticScrollStops(layout,n.id)
        val index = stops.indices.lastOrNull { stops[it] <= current } ?: 0
        return stops[(index+by).coerceIn(0,stops.lastIndex)]
    }

    private fun moveBy(n: Node, by: Int): Effect? {
        if (by == 0) return null
        val region = region(n.id)
        val queued = region.target - region.offset
        // Reverse from the displayed position, never from an unseen destination.
        val current = if (queued.sign == -by.sign) region.offset else region.target
        val next = if (n.scrollSpec.snapToItems) itemOffset(n,by,current)
            else current + by * if (n.column) 20 else itemStep(n,layout)
        return applyOffset(n.id,next,true,by)
    }

    private fun turn(id:String, by:Int): Effect? {
        val list = node(id)
        if (list?.type == Kind.SCROLL && layout.limits.containsKey(id)) {
            val effect=applyOffset(id,itemOffset(list,by),true,by,animate=list.scrollSpec.snapToItems)
            layout=arrange()
            return effect
        }
        val grid = screen.repeaters.getValue(page).firstOrNull { it.id == id && it.type == Kind.GRID } ?: return null
        val source = requireNotNull(grid.repeat).source
        if (source in bindings.remote) bindings.turnRemote?.invoke(source,by)
        else turnCached(grid,by)
        return null
    }

    fun turnCached(grid: Node, by: Int): Boolean {
        val window = bindings.window(grid)
        val next = (window.index + by).coerceIn(0,window.pages-1)
        if (next == window.index) return false
        bindings.pages[grid.id] = next
        bindings.choices.remove(page)
        layout = arrange(layout)
        return true
    }

    private fun updateScrollbarDrag(): Boolean {
        val drag = scrollbarDrag ?: return false
        if (pointer.x == drag.lastX && pointer.y == drag.lastY) {
            if (++drag.idleTicks >= 60) { scrollbarDrag = null; return true }
            // A rounded global thumb may represent thousands of rows. Do not
            // feed that quantized coordinate back into the list at rest.
            return false
        }
        drag.lastX = pointer.x
        drag.lastY = pointer.y
        drag.idleTicks = 0
        val n = node(drag.id) ?: run { scrollbarDrag=null; return true }
        val bar = layout.scrollbars[drag.id] ?: run { scrollbarDrag=null; return true }
        val limit = scrollLimit(layout,drag.id)
        val travel = if (n.column) bar.track.h-bar.box.h else bar.track.w-bar.box.w
        if (limit <= 0 || travel <= 0) return false
        val coordinate = if (n.column) pointer.y-bar.track.y-drag.grab else pointer.x-bar.track.x-drag.grab
        val raw = layout.scrollExtents.getValue(drag.id).local(coordinate/travel, limit)
        val old=offset(drag.id)
        val effect=applyOffset(drag.id,raw,true,if(raw>=old) 1 else -1,animate=false,snap=n.scrollSpec.snapToItems)
        queue(effect)
        return old != offset(drag.id) || effect != null
    }

    private fun settleSmooth(): Boolean {
        var moved = false
        for ((id, region) in regions) {
            val motion = region.motion ?: continue
            if (node(id) == null) {
                region.settleAt(region.offset)
                continue
            }
            val previous = region.offset
            region.offset = motion.step()
            if (motion.age >= motion.ticks) {
                val reachedEnd = region.endPending && motion.target >= scrollLimit(layout,id)
                region.settleAt(motion.target)
                if (reachedEnd) queue(emitEndIfNeeded(id))
            }
            moved = moved || region.offset != previous
        }
        return moved
    }

    private fun advanceScrollbarTimers(): Boolean {
        var dirty=false
        for (n in scrollNodes()) {
            val ticks=n.scrollSpec.scrollbar.autoHideTicks
            if(ticks<=0) continue
            val region = region(n.id)
            if (region.age < ticks && ++region.age == ticks) {
                layout.mark(n.id, DirtyFlag.VISIBILITY)
                dirty = true
            }
        }
        return dirty
    }

    fun advance(): Boolean {
        tweenFrom = null
        if (field != null) {
            if (inputDelay > 0 && --inputDelay == 0) {
                val input = node(requireNotNull(field))
                val event = input?.behavior?.input
                if (input != null && input.enabled && event != null) {
                    queue(Effect.Emit(page, input.id, event, values.toMap(), null))
                }
            }
            if (!animations.advance(screen.replays.getValue(page))) return false
            layout = arrange()
            return true
        }
        var structural = updateScrollbarDrag()
        if (!closing && canvases.advance(layout,pointer)) structural = true
        val replaying = animations.replayTicks.isNotEmpty()
        val advanced = animations.advance(screen.replays.getValue(page))
        if (settleSmooth()) structural = true
        // Track-only frames can compose from the previous targets. Keyframe,
        // hover and page motion still project fresh geometry from solved slots.
        var dirty = replaying && advanced
        if(exitTick!=null) { exitTick=exitTick!!+1; dirty=true }
        else if(frame<screen.durations.getValue(page) || screen.looping.getValue(page)) { frame++; dirty=true }
        val hit=focus(); val previous=hover
        val locked=previous!=null && hit==null && resting?.contains(pointer.x,pointer.y)==true
        val target=hit?.node?.takeIf { it.enabled && it.hover.duration>0 }
        if(!locked && hover!=target?.id) {
            resting=hit?.box; hover=target?.id; hoverAge=0; hoverLength=target?.hover?.duration ?: 0; dirty=true
        } else if(hoverAge<hoverLength) { hoverAge++; dirty=true }
        var styleChanged = false
        pressed?.let { id ->
            pressAge++
            if (pressAge > pressLength) pressed = null
            if ((node(id)?.press?.duration ?: 0) > 0) dirty = true
            else if (pressAge == 1 || pressed == null) {
                layout.mark(id, DirtyFlag.STYLE)
                styleChanged = true
            }
        }
        val visibilityChanged = advanceScrollbarTimers()
        val work = index.scheduler.frame(structural,dirty || advanced,visibilityChanged || styleChanged)
        when (work) {
            Work.NONE -> return false
            Work.PAINT -> return true
            Work.TRANSFORM -> {
                val composeOnly = advanced && !dirty && !replaying
                layout = if (composeOnly || index.fixed) arrange(reuse=layout,composeOnly=composeOnly)
                    else arrange()
            }
            else -> layout = arrange()
        }
        layout.damage.rebuild(DirtyFlag.TRANSFORM)
        return true
    }

    private fun filter(id: String, value: String) {
        values[id]=value
        for(n in screen.repeaters.getValue(page)) if(n.repeat?.filter==id) {
            bindings.invalidate(n.id); regions.remove(n.id)
        }
        scrollbarDrag=null
        layout=arrange(layout)
    }
    fun change(value: String) {
        val id = field ?: return
        if (values[id] == value) return
        filter(id,value)
        inputDelay = node(id)?.behavior?.takeIf { it.input != null }?.debounceTicks ?: 0
    }

    fun finish(apply:Boolean) {
        val id=field ?: return
        inputDelay = 0
        if(!apply) {
            values[id]=before.text
            for ((id, region) in before.scroll) regions[id] = region
            bindings.pages.clear(); bindings.pages.putAll(before.pages)
            bindings.choices.remove(page); before.choice?.let { bindings.choices[page]=it }
        }
        field=null; layout=arrange(layout)
    }

    fun scroll(by:Int) {
        if(by==0 || canvases.dragging || closing || field!=null) return
        val direct=scrollbarHit(pointer.x,pointer.y)?.id?.let(::node)
        if (direct != null) {
            val old = offset(direct.id)
            queue(moveBy(direct,by))
            if (old != offset(direct.id)) layout = arrange()
            return
        }
        val p=focus() ?: return
        val n=p.node
        if(!n.enabled) return
        if (n.action?.startsWith("canvas-zoom:") == true) {
            val view = canvases.view(n.action.substringAfter(':')) ?: return
            view.wheel(by,Point(view.viewport.w/2,view.viewport.h/2))
            layout=arrange()
            return
        }
        if(n.type==Kind.SLIDER && n.meter==null) {
            setControl(n,n.snap(values.getValue(n.id).toDouble()+by*n.step).toString()); layout=arrange(); return
        }
        for(id in (p.parents+n.id).asReversed()) {
            if(screen.repeaters.getValue(page).any { it.id==id && it.type==Kind.GRID }) {
                queue(turn(id,by)); return
            }
            val list=node(id) ?: continue
            if (list.type == Kind.CANVAS && list.enabled) {
                val frame = layout.placed(id) ?: return
                canvases.view(id)?.wheel(by, Point((pointer.x-frame.bounds.x)/frame.zoom,(pointer.y-frame.bounds.y)/frame.zoom))
                layout=arrange()
                return
            }
            if(!list.enabled || id !in layout.limits) continue
            val old = offset(id)
            val prior = targetOffset(id)
            val effect = moveBy(list,by)
            queue(effect)
            if (old != offset(id)) { layout = arrange(); return }
            // A smooth wheel burst only changes its destination. advance()
            // computes the next visible layout once after draining the input.
            if (prior != targetOffset(id) || targetOffset(id) != old || effect != null) return
        }
    }

    fun switchTo(target: String) = navigate("page",target)
    fun navigate(mode: String, target: String = ""): Boolean {
        if(field!=null || closing) return false
        if(mode!="back") require(target in screen.pages) { "Unknown page: $target" }
        val proposed = if (mode=="back") trail.lastOrNull() ?: return false else target
        if (mode != "reset" && proposed == page || !allowNavigate(mode,proposed)) return false
        val destination=when(mode) {
            "back" -> if(trail.isEmpty()) return false else trail.removeLast()
            "page" -> { if(target==page) return false; if(trail.size>=32) trail.removeFirst(); trail.addLast(page); target }
            "replace" -> { if(target==page) return false; if(trail.lastOrNull()==target) trail.removeLast(); target }
            "reset" -> { trail.clear(); target }
            else -> error("Unknown navigation: $mode")
        }
        animations.clear()
        navigation++; page=destination; frame=0; hover=null; pressed=null; resting=null
        scrollbarDrag=null; canvases.release(); pendingEffects.clear()
        for (region in regions.values) {
            region.settleAt(region.offset)
            region.age = 0
        }
        layout=arrange(); return true
    }

    fun focusField(id: String): Effect.Edit? {
        if (field != null || closing || id !in screen.inputs || node(id)?.enabled != true) return null
        return editInput(id) as? Effect.Edit
    }

    fun scrollTo(id: String, value: Int): Boolean {
        val target = node(id) ?: return false
        if (target.type != Kind.SCROLL || closing || id !in layout.limits) return false
        applyOffset(id,value,false,0,animate=false)
        layout=arrange()
        return true
    }

    fun resetWindow(id: String) {
        regions.remove(id)
        bindings.pages.remove(id)
        bindings.choices[page]?.takeIf { it.startsWith(id+"/") }?.let { bindings.choices.remove(page) }
    }

    var allowNavigate: (String,String) -> Boolean = { _,_ -> true }
    var allowClose: () -> Boolean = { true }
    var allowValue: (Node,String?,String) -> Boolean = { _,_,_ -> true }
    private fun setControl(n: Node, value: String) {
        if (allowValue(n,values[n.id],value)) values[n.id]=value
    }

    private fun editInput(id: String, allowTarget: ((Node) -> Boolean)? = null): Effect? {
        // Focusing a collapsed field first resolves its actual visibility and parent state.
        animations.clear()
        field = id
        val editingLayout = arrange(layout)
        val target = editingLayout.node(id)
        if (target == null || !target.enabled || allowTarget?.invoke(target) == false) {
            field = null
            animations.clear()
            layout = arrange()
            return null
        }
        val affected = screen.repeaters.getValue(page).filter { it.repeat?.filter == id }
        val saved = affected.associate { node ->
            val region = regions[node.id]
            node.id to (region?.copy(motion = region.motion?.copy()) ?: ScrollRegionState())
        }
        before = Backup(values.getValue(id), saved, bindings.pages.toMap(), selected)
        layout = editingLayout
        return Effect.Edit(before.text)
    }

    fun dismiss(): Effect? {
        if (closing || !allowClose()) return null
        if (screen.exit.duration == 0) return Effect.Close
        canvases.release()
        scrollbarDrag = null
        exitTick = 0
        return null
    }

    fun changeState(key: String, value: String): Boolean {
        if (closing || field != null || !validState(screen.stateDefaults[key],value)) return false
        if (bindings.state[key] == value) return true
        bindings.state[key] = value
        presented = null
        layout = arrange(layout)
        return true
    }

    fun click(allowTarget: (Node) -> Boolean = { true }): Effect? {
        if(field!=null || closing) return null
        if (canvases.dragging) return null
        val bar=scrollbarHit(pointer.x,pointer.y)
        if(scrollbarDrag!=null) { scrollbarDrag=null; return null }
        if(bar!=null) {
            val n=node(bar.id) ?: return null
            markScrollActivity(bar.id)
            if(bar.thumb) {
                val extent = layout.scrollExtents.getValue(bar.id)
                val travel = if (n.column) bar.bar.track.h-bar.bar.box.h else bar.bar.track.w-bar.bar.box.w
                val position = if (n.column) pointer.y-bar.bar.track.y else pointer.x-bar.bar.track.x
                val fraction = (extent.start + offset(bar.id)) / extent.limit
                region(bar.id).settleAt(offset(bar.id))
                scrollbarDrag = ScrollDrag(bar.id, position - travel*fraction, pointer.x, pointer.y)
                return null
            }
            val travel=if(n.column) bar.bar.track.h-bar.bar.box.h else bar.bar.track.w-bar.bar.box.w
            val limit=scrollLimit(layout,bar.id)
            val coordinate=if(n.column) pointer.y-bar.bar.track.y-bar.bar.box.h/2.0
                else pointer.x-bar.bar.track.x-bar.bar.box.w/2.0
            val raw = if (travel <= 0 || limit <= 0) 0
                else layout.scrollExtents.getValue(bar.id).local(coordinate/travel, limit)
            val old=offset(bar.id)
            val effect=applyOffset(bar.id,raw,true,if(raw>=old) 1 else -1,snap=n.scrollSpec.snapToItems)
            layout=arrange(); return effect
        }
        val p=focus() ?: return null; val n=p.node
        if(!n.enabled || n.meter!=null || n.actionContext == "") return null
        if(n.type.control || n.action!=null) { pressed=n.id; pressAge=0; pressLength=maxOf(2,n.press.duration) }
        when(n.type) {
            Kind.CANVAS -> return null
            Kind.INPUT -> return editInput(n.id)
            Kind.SLIDER -> { val t=((pointer.x-p.bounds.x)/p.bounds.w).coerceIn(0.0,1.0); setControl(n,n.snap(n.min+t*(n.max-n.min)).toString()) }
            Kind.CHECKBOX -> setControl(n,(!values.getValue(n.id).toBoolean()).toString())
            else -> Unit
        }
        val action=n.action.orEmpty(); val arg=action.substringAfter(':')
        if (action.startsWith("canvas-")) {
            val mode = action.substringBefore(':')
            val camera = canvases.view(arg) ?: return null
            camera.control(mode,Point((pointer.x-p.bounds.x)/p.bounds.w,(pointer.y-p.bounds.y)/p.bounds.h))
            if (mode=="canvas-home" || mode=="canvas-fit") {
                val event = node(arg)?.canvas?.onReset ?: return null
                return Effect.Emit(page,n.id,event,values.toMap(),null)
            }
            return null
        }
        val mode = action.substringBefore(':')
        if (mode in setOf("modal","popover","resolve","dismiss") ||
            layerBox != null && mode in setOf("close","back","page","replace","reset"))
            return Effect.Overlay(action, n.id)
        when(mode) {
            "close" -> return dismiss()
            "page","replace","reset","back" -> { navigate(action.substringBefore(':'),arg); return null }
            "toggle" -> {
                changeState(arg,(!bindings.state.getValue(arg).toBoolean()).toString())
                return null
            }
            "set" -> {
                changeState(arg.substringBefore(':'),arg.substringAfter(':'))
                return null
            }
            "retry" -> return Effect.Retry(arg)
            "kether" -> return Effect.Script(arg)
            "select" -> bindings.choices[page]=n.id
            "focus" -> return editInput(arg, allowTarget)
            "clear" -> filter(arg,"")
            "prev" -> return turn(arg,-1)
            "next" -> return turn(arg,1)
            "scroll-to" -> {
                val scrollId = arg.substringBefore('/')
                layout.childStart(scrollId,arg.substringAfter('/'))?.let { applyOffset(scrollId,it,false,0) }
            }
            "emit" -> {
                val itemId = n.itemId ?: bindings.selectedId
                if (n.selectOnEmit ?: (n.itemId != null)) bindings.choices[page] = n.id
                layout = arrange(if (n.selectOnEmit ?: (n.itemId != null)) layout else null)
                return Effect.Emit(page, n.id, arg, values.toMap(), itemId)
            }
        }
        layout=arrange(if (!closing) layout else null); return null
    }
}
