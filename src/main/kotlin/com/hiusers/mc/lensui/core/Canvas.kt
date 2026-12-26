package com.hiusers.mc.lensui.core

import kotlin.math.pow
import kotlin.math.roundToInt

internal data class CanvasSpec(
    val capacity: Int, val minZoom: Double, val maxZoom: Double,
    val focusOn: String?, val focusAnchor: Point, val onReset: String?
)

internal data class CanvasCell(val row: Row, val x: Double, val y: Double, val w: Double, val h: Double,
                               val opacity: Double, val passive: Boolean, val tint: Int?) {
    companion object {
        fun read(row: Row): CanvasCell {
            fun number(name: String, range: ClosedFloatingPointRange<Double>, fallback: Double? = null): Double {
                if (fallback != null && name !in row) return fallback
                return row[name]?.toDoubleOrNull()?.takeIf { it in range }
                    ?: error("Canvas row ${row["id"]}: invalid $name")
            }
            return CanvasCell(row, number("x", -1e7..1e7), number("y", -1e7..1e7),
                number("w", 1.0..2048.0), number("h", 1.0..2048.0),
                number("opacity", 0.0..1.0, 1.0), row["passive"].toBoolean(),
                row["tint"]?.let { color ->
                    require(color.length == 7 && color.startsWith('#')) { "Expected #RRGGBB canvas tint" }
                    color.drop(1).toInt(16).also { require(it in 0..0xffffff) }
                })
        }
    }
}

internal data class Camera(val x: Double = 0.0, val y: Double = 0.0, val zoom: Double = 1.0) {
    fun at(view: Rect, point: Point) = Point(x + (point.x-view.x-view.w/2)/zoom, y + (point.y-view.y-view.h/2)/zoom)
    fun around(view: Rect, point: Point, scale: Double): Camera {
        val before = at(view,point)
        val after = copy(zoom=scale).at(view,point)
        return Camera(x+before.x-after.x,y+before.y-after.y,scale)
    }
}

/** One camera per canvas per viewer. Rows are parsed once per dataset, never per pointer packet. */
internal class CanvasView(private val spec: CanvasSpec) {
    private var rows: List<Row>? = null
    var cells = emptyList<CanvasCell>(); private set
    var world = Rect(-1.0,-1.0,2.0,2.0); private set
    var viewport = world; private set
    private var source = Camera()
    private var destination = Camera()
    private var age = 5
    private var focus: String? = null
    var camera = Camera(); private set

    fun prepare(items: List<Row>, width: Double, height: Double, target: String?) {
        viewport = Rect(0.0,0.0,width,height)
        val changed = rows !== items
        if (changed) {
            cells = items.map(CanvasCell::read)
            rows = items
            if (cells.isEmpty()) world = Rect(-1.0,-1.0,2.0,2.0)
            else {
                val x = cells.minOf { it.x-it.w/2 } - 14
                val y = cells.minOf { it.y-it.h/2 } - 14
                world = Rect(x,y,cells.maxOf { it.x+it.w/2 }+14-x,cells.maxOf { it.y+it.h/2 }+14-y)
            }
        }
        if (target != focus) {
            focus = target
            if (!target.isNullOrEmpty()) cells.find { it.row["id"] == target }?.let {
                val scale = maxOf(camera.zoom,1.25).coerceAtMost(spec.maxZoom)
                fly(Camera(it.x + (.5-spec.focusAnchor.x)*width/scale,
                    it.y + (.5-spec.focusAnchor.y)*height/scale,scale))
            }
        }
    }
    private fun fly(next: Camera) {
        source = camera
        destination = next
        age = 0
    }
    fun settle(next: Camera = camera) {
        camera = next
        age = 5
    }
    fun advance(): Boolean {
        if (age >= 5) return false
        val t = 1.0 - (1.0 - ++age/5.0).pow(3)
        fun interpolate(a: Double,b: Double) = a+(b-a)*t
        camera = if (age == 5) destination else Camera(interpolate(source.x,destination.x),
            interpolate(source.y,destination.y),interpolate(source.zoom,destination.zoom))
        return true
    }
    fun wheel(by: Int, point: Point) {
        val z = (camera.zoom * 1.25.pow(-by)).coerceIn(spec.minZoom,spec.maxZoom)
        settle(camera.around(viewport,point,z))
    }
    // One linear interval shared by the hit target and the moving thumb.
    val zoomFraction: Double get() {
        val span = spec.maxZoom - spec.minZoom
        return if (span == 0.0) .5 else ((camera.zoom-spec.minZoom)/span).coerceIn(0.0,1.0)
    }
    fun control(action: String, relative: Point) {
        val z = camera.zoom
        when (action) {
            "canvas-home" -> fly(Camera())
            "canvas-fit" -> fly(Camera(world.x+world.w/2,world.y+world.h/2,
                (minOf(viewport.w/world.w,viewport.h/world.h)*.85).coerceIn(spec.minZoom,spec.maxZoom)))
            "canvas-map" -> fly(Camera(world.x+relative.x*world.w,world.y+relative.y*world.h,z))
            "canvas-zoom" -> fly(camera.copy(zoom=spec.minZoom + relative.x.coerceIn(0.0,1.0)*(spec.maxZoom-spec.minZoom)))
            "canvas-in" -> fly(camera.copy(zoom=minOf(spec.maxZoom,z*1.25)))
            "canvas-out" -> fly(camera.copy(zoom=maxOf(spec.minZoom,z/1.25)))
            "canvas-actual" -> fly(camera.copy(zoom=1.0))
        }
    }
    fun mark(map: Rect): Box? {
        val a = camera.at(viewport,Point())
        return Rect(map.x+(a.x-world.x)*map.w/world.w, map.y+(a.y-world.y)*map.h/world.h,
            viewport.w*map.w/world.w/camera.zoom, viewport.h*map.h/world.h/camera.zoom)
            .intersect(map)?.box(overscan=true)
    }
}

internal enum class PanSource { USE, JUMP }

internal class CanvasState {
    private val views = mutableMapOf<String,CanvasView>()
    private data class Grab(val id: String, val source: PanSource, var x: Double, var y: Double)
    private var grab: Grab? = null
    val dragging get() = grab != null
    fun release() { grab = null }
    fun heldBy(source: PanSource) = grab?.source == source
    fun capture(id: String, pointer: Pointer, source: PanSource) {
        views.getValue(id).settle()
        grab = Grab(id,source,pointer.x,pointer.y)
    }
    fun view(id: String) = views[id]
    fun prepare(n: Node, bindings: Bindings, width: Double, height: Double): CanvasView {
        val spec = requireNotNull(n.canvas)
        val view = views.getOrPut(n.id) { CanvasView(spec) }
        view.prepare(bindings.rows(n),width,height,spec.focusOn?.let { bindings.expand(it) })
        val percent = (view.camera.zoom*100).roundToInt()
        bindings.status["${n.id}.zoom"] = percent.toString()
        bindings.status["${n.id}.multiplier"] = "${percent/100}.${(percent%100).toString().padStart(2,'0')}"
        bindings.status["${n.id}.dragging"] = (grab?.id == n.id).toString()
        return view
    }
    fun advance(layout: Layout, pointer: Pointer): Boolean {
        var dirty = false
        for ((id,v) in views) if (layout.node(id) != null && v.advance()) dirty = true
        return move(layout,pointer) || dirty
    }
    fun move(layout: Layout, pointer: Pointer): Boolean {
        val drag = grab ?: return false
        val placed = layout.placed(drag.id)
        if (placed == null || !placed.node.enabled) {
            release()
            return true
        }
        if (drag.x == pointer.x && drag.y == pointer.y) return false
        val view = views.getValue(drag.id)
        val c = view.camera
        val scale = placed.zoom*c.zoom
        view.settle(c.copy(x=c.x+(drag.x-pointer.x)/scale,y=c.y+(drag.y-pointer.y)/scale))
        drag.x = pointer.x; drag.y = pointer.y
        return true
    }
}
