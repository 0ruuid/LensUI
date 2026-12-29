package com.hiusers.mc.lensui.core

private fun mix(a: Double, b: Double, t: Double) = a + (b - a) * t
private fun Rect.mixTo(end: Rect, t: Double) = Rect(
    mix(x,end.x,t), mix(y,end.y,t), mix(w,end.w,t), mix(h,end.h,t)
)
private fun Rect.shift(dx: Double, dy: Double) = copy(x=x+dx, y=y+dy)
private fun Rect.scaled(root: Rect, factor: Double): Rect {
    val cx=root.x+root.w/2
    val cy=root.y+root.h/2
    return Rect(cx+(x-cx)*factor,cy+(y-cy)*factor,w*factor,h*factor)
}

/** A geometry sample is separate from the data-bearing node. Hit tests always use the
 * current row, never an old item preserved solely for a leave animation. */
private data class Pose(val bounds: Rect, val opacity: Double = 1.0, val mask: Rect? = null, val zoom: Double = 1.0) {
    fun interpolate(end: Pose, t: Double) = Pose(bounds.mixTo(end.bounds,t),mix(opacity,end.opacity,t),
        when {
            mask != null && end.mask != null -> mask.mixTo(end.mask,t)
            else -> null
        },mix(zoom,end.zoom,t))
}

private data class Track(
    val layer: Placed, val from: Pose, val to: Pose, val spec: Transition,
    val leaving: Boolean = false, val locks: Boolean = false, var tick: Int = 0
) {
    fun sample() = from.interpolate(to,spec.progress(tick))
}

/** First/last positions come from real clipped layout snapshots. No tracks are allocated for
 * offscreen rows. Only data changes, not wheel motion or hover redraws, retarget layout. */
internal class AnimationEngine {
    private val tracks = linkedMapOf<String, Track>()
    internal val replayTicks = mutableMapOf<String, Int>()
    val active get() = tracks.isNotEmpty()
    val trackCount get() = tracks.size

    fun clear() {
        tracks.clear()
        replayTicks.clear()
    }

    fun scroll(id: String) {
        // A scroll owns its local coordinate system. Never chase a moving wheel with FLIP.
        tracks.entries.removeIf { id in it.value.layer.parents }
    }

    fun replay(sources: List<Node>, previous: Row, next: Row) {
        for (source in sources) {
            val key = requireNotNull(source.replayOn)
            val value = next[key]
            if (value.isNullOrEmpty()) replayTicks.remove(source.id)
            else if (previous[key] != value) replayTicks[source.id] = 0
        }
    }

    fun advance(sources: List<Node>): Boolean {
        if (tracks.isEmpty() && replayTicks.isEmpty()) return false
        tracks.entries.removeIf { ++it.value.tick >= it.value.spec.ticks }
        if (replayTicks.isNotEmpty()) for (source in sources) {
            val next = (replayTicks[source.id] ?: continue) + 1
            if (next >= source.motion.duration) replayTicks.remove(source.id)
            else replayTicks[source.id] = next
        }
        return true
    }

    private fun pose(p: Placed, root: Placed, spec: Transition, leaving: Boolean): Pose {
        val r = p.bounds
        val distance = spec.distance * root.zoom
        val sign = if (leaving) 1.0 else -1.0
        return when (spec.preset) {
            "slide-up" -> Pose(r.shift(0.0,-distance*sign))
            "slide-down" -> Pose(r.shift(0.0,distance*sign))
            "slide-left" -> Pose(r.shift(-distance*sign,0.0))
            "slide-right" -> Pose(r.shift(distance*sign,0.0))
            "expand", "collapse" -> Pose(r,mask=root.bounds.copy(h=0.0))
            "scale" -> Pose(r.scaled(root.bounds,0.84),zoom=0.84)
            else -> if (p.node.type == Kind.ITEM || p.node.type == Kind.PLAYER)
                Pose(r.scaled(r,0.88),zoom=0.88) else Pose(r,spec.fromAlpha)
        }
    }

    /** Children follow the closest entering/leaving subtree as a single rigid group.
     * A child declaration overrides it. Stationary parents don't replay on row changes. */
    private fun effect(p: Placed, byId: Map<String,Placed>, other: Map<String,Placed>, leaving: Boolean): Pair<Placed,Transition>? {
        fun spec(layer: Placed) = if (leaving) layer.node.transitions.leave else layer.node.transitions.enter
        spec(p)?.let { return p to it }
        for (id in p.parents.asReversed()) {
            val parent = byId[id] ?: continue
            if (parent.identity in other) break
            spec(parent)?.let { return parent to it }
        }
        return null
    }

    private fun contentChanged(a: Node, b: Node) = a.text != b.text || a.flow != b.flow || a.src != b.src ||
        a.visual != b.visual || a.appearance != b.appearance || a.translate != b.translate

    fun plan(previous: Layout, next: List<Placed>) {
        val old = previous.targets.associateBy { it.identity }
        val current = next.associateBy { it.identity }
        val oldById = previous.targets.associateBy { it.node.id }
        val newById = next.associateBy { it.node.id }
        val oldSlots = previous.targets.associateBy { it.paintKey }
        val running = tracks.toMap()
        tracks.clear()
        for (p in next) {
            val key = p.identity
            if (p.node.type == Kind.INPUT) continue
            val start = old[key]
            val active = running[key]
            val config = p.node.transitions
            val replaced = start ?: oldSlots[p.paintKey]?.takeIf { it.identity !in current }
            val changed = replaced != null && contentChanged(replaced.node,p.node)
            val entrance = if (start == null) effect(p,newById,old,false) else null
            val from = active?.sample() ?: start?.let { Pose(it.bounds) }
            val move = config.layout?.takeIf { start != null && start.bounds != p.bounds }
            val content = config.content?.takeIf { changed }
            when {
                active?.leaving == true -> {
                    val spec = entrance?.second ?: config.layout ?: active.spec
                    val end = Pose(p.bounds,mask=active.from.mask)
                    tracks[key] = retarget(p,active.sample(),end,spec,false,active)
                }
                entrance != null -> {
                    val (root,spec) = entrance
                    val hidden = pose(p,root,spec,false)
                    tracks[key] = Track(p,hidden,Pose(p.bounds,mask=hidden.mask?.let { root.bounds }),spec,locks=true)
                }
                move != null && from != null -> {
                    tracks[key] = retarget(p,from,Pose(p.bounds),move,false,active)
                }
                content != null -> {
                    val hidden = pose(p,p,content,false)
                    tracks[key] = Track(p,hidden,Pose(p.bounds,mask=hidden.mask?.let { p.bounds }),content)
                }
                active != null -> tracks[key] = active.copy(layer=p)
            }
        }
        // Only outgoing layers consume spare budget. Active business controls always win.
        var units = 360 - next.sumOf { it.cost }
        fun retire(key: String, track: Track) {
            if (units < track.layer.cost || tracks.size >= DepthPlan.MAX_SLOTS) return
            units -= track.layer.cost
            tracks[key] = track
        }
        for ((key,track) in running) if (track.leaving && key !in current) retire(key,track)
        for ((key,p) in old) {
            if (key in current || p.node.type == Kind.INPUT) continue
            val (root,spec) = effect(p,oldById,current,true) ?: continue
            val hidden = pose(p,root,spec,true)
            val active = running[key]
            val start = active?.sample() ?: Pose(p.bounds,mask=hidden.mask?.let { root.bounds })
            retire(key,retarget(p,start,hidden,spec,true,active))
        }
    }

    private fun retarget(p: Placed, from: Pose, to: Pose, spec: Transition, leaving: Boolean, old: Track?): Track {
        // Symmetric easing can run in reverse without a pause, even on consecutive ticks.
        if (old != null && old.from == to && old.spec.ticks == spec.ticks &&
            old.spec.easing == spec.easing && spec.easing in setOf("linear","in-out")) {
            return Track(p, old.to, to, spec, leaving, true, spec.ticks-old.tick)
        }
        return Track(p,from,to,spec,leaving,true)
    }

    fun compose(raw: List<Placed>, output: MutableList<Placed>, inert: MutableSet<String>, viewport: Rect) {
        val clips = mutableMapOf<String, Rect>()
        val shifts = mutableMapOf<String, Point>()
        val blocked = mutableSetOf<String>()
        val keys = raw.mapTo(hashSetOf()) { it.paintKey }
        val hidden = Rect(0.0,0.0,0.0,0.0)
        var cost = 0
        fun draw(layer: Placed, track: Track?, retired: Boolean) {
            val n = layer.node
            val parent = layer.parents.lastOrNull()
            val delta = shifts[parent] ?: Point()
            val sampled = track?.sample()
            val base = layer.bounds
            // Preserve independent hover/press and page motion on top of the layout track.
            val r = if (sampled != null) sampled.bounds.shift(base.x-track.layer.bounds.x,base.y-track.layer.bounds.y)
                else base.shift(delta.x,delta.y)
            val zoom = layer.zoom * (sampled?.zoom ?: 1.0)
            var clip = clips[parent] ?: viewport
            if (sampled?.mask != null) clip = clip.intersect(sampled.mask) ?: hidden
            val visible = r.intersect(clip)
            if (n.type.container) {
                shifts[n.id] = Point(r.x-base.x,r.y-base.y)
                val pad = n.padding*zoom
                clips[n.id] = if (!layer.bleed && (n.clip || n.type == Kind.SCROLL || n.repeat != null))
                    clip.intersect(Rect(r.x+pad,r.y+pad,r.w-2*pad,r.h-2*pad)) ?: hidden else clip
            }
            val moving = retired || track?.locks == true || parent in blocked
            if (moving) {
                blocked.add(n.id)
                // Keep stationary rows responsive when just the height of a parent changes.
                if (retired || track?.locks == true || n.actionContext != null ||
                    delta.x != 0.0 || delta.y != 0.0) inert.add(n.id)
            }
            val box = visible?.box(layer.box.overscan) ?: return
            val alpha = layer.alpha * (sampled?.opacity ?: 1.0)
            if (alpha <= 0.0) return
            if (retired && (output.size >= DepthPlan.MAX_SLOTS || cost + layer.cost > 360)) return
            cost += layer.cost
            val paint = if (retired && layer.paintKey in keys) "~${n.id}" else layer.paintKey
            output += layer.copy(bounds=r,visible=visible,box=box,zoom=zoom,alpha=alpha,paintKey=paint,retired=retired)
        }
        for (layer in raw) draw(layer,tracks[layer.identity],false)
        for (track in tracks.values) if (track.leaving) draw(track.layer,track,true)
    }
}
