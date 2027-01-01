package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.assets.*
import com.hiusers.mc.lensui.platform.MinecraftTarget
import com.hiusers.mc.lensui.platform.TextDisplayMetrics

/** Shared screen geometry and presentation state; only the packet writer varies by server. */
internal abstract class Stage(scale: Double, protected val clientTarget: MinecraftTarget?, localSensitivity: Int,
                              private val metrics: TextDisplayMetrics = TextDisplayMetrics.forViewer(clientTarget)) {
    val local = clientTarget != null
    protected val mergedBackground = clientTarget?.oit == true
    protected val clock = if (clientTarget?.legacyClock == true) LegacyClock(scale,localSensitivity) else null
    protected val unit = STAGE_UNIT * (clock?.scale ?: scale)
    protected val previous = mutableMapOf<String, Any>()
    protected val visible = mutableSetOf<String>()
    protected var packets = 0L
    protected var bundles = 0L
    private val hoverMarker = 170 + ((scale - 0.5) * 100 + 0.5).toInt()

    abstract val anchor: StageAnchor?
    abstract fun start()
    abstract fun repairView()
    abstract fun refreshClock(age: Int)
    abstract fun flush(full: Boolean)
    abstract fun destroy(online: Boolean)
    abstract fun itemTooltip(snapshot: StackSnapshot): List<net.kyori.adventure.text.Component>
    protected abstract fun glyph(key: String, g: Glyph)
    protected abstract fun avatar(box: Box, key: String, depth: Double, chest: String?, look: Appearance)
    protected abstract fun treeItem(key: String, bounds: Rect, material: String, depth: Double, visual: Visual?, clip: StageClip?)

    protected data class Item(val bounds: Rect, val visual: Any, val depth: Double, val clip: StageClip?)
    protected data class Figure(val box: Box, val depth: Double, val look: Appearance, val chest: String?)

    protected val groups=mutableMapOf<String,MutableSet<String>>()
    protected var drawing: MutableSet<String>? = null
    var opacity=1.0
    val packetCount get() = packets
    abstract fun stats(): String
    private var replaced: Set<String>? = null
    protected abstract fun discard(key: String)

    protected var interpolateGroup = false
        private set
    fun beginGroup(key: String, alpha: Double, partial: Boolean, interpolate: Boolean = false) {
        interpolateGroup = interpolate
        opacity = alpha
        replaced = if (partial) groups[key] else null
        drawing = mutableSetOf<String>().also { groups[key] = it }
    }

    fun endGroup() {
        val current = checkNotNull(drawing)
        val prior = replaced
        drawing = null
        interpolateGroup = false
        replaced = null
        opacity = 1.0
        // A text label can disappear without a layout change. A sparse flush
        // cannot prune the entire scene, so retire just this group's orphans.
        prior?.forEach { if (it !in current) discard(it) }
    }
    fun retain(key:String) { groups[key]?.let { visible.addAll(it) } }
    fun prune(keys:Set<String>) { groups.keys.retainAll(keys) }

    fun backdrop() {
        if (local) glyph("backdrop", Glyph(" ", 0, 0xff0f0c1a.toInt(), 240.0, 135.0, 120.0, 40.0, 7.5))
    }

    fun scrim(key: String, color: Int, alpha: Double, depth: Double) {
        val coverage = (alpha * if (local) 160 else 255).toInt().coerceAtLeast(1)
        // Oversize the quad to keep its edges outside the screen even on ultrawide clients.
        glyph(key, Glyph(" ", 0, (color and 0xffffff) or (coverage shl 24), 240.0, 135.0, 600.0, 150.0, depth))
    }

    protected data class Glyph(
        val value: String, val rgb: Int, val background: Int,
        val px: Double, val py: Double, val sx: Double, val sy: Double, val z: Double,
        val font: String? = null, val opacity: Int = 255, val bold: Boolean = false,
        val backgroundVisible: Boolean = true, val component: Any? = null, val lineWidth: Int = 2048,
        val clip: StageClip? = null, val translate: Boolean = false,
    )

    /** Use the viewing client’s glyph metrics when projecting a display quad. */
    protected fun transform(g: Glyph) = metrics.transform(
        g.px, g.py, g.sx, g.sy, g.z, unit, background = g.background != 0,
        backgroundOnly = g.background != 0 && g.component == null, clip = g.clip,
    )

    fun panel(key: String, box: Box, rgb: Int, z: Double = 6.1, feedback: LocalHover = LocalHover.NONE, surface: String = "raised",
              bounds: Rect? = null) {
        val depth = z
        val alpha = when {
            local && opacity>=1.0 && surface=="inset" && feedback != LocalHover.NONE -> 168
            local && opacity>=1.0 && surface=="inset" -> 161
            local && opacity>=1.0 && surface=="flat" -> 162
            local && opacity>=1.0 && surface=="pressed" -> 163
            local && opacity>=1.0 && surface=="disabled" -> 164
            local && opacity>=1.0 && surface=="frame" -> 165
            local && feedback == LocalHover.OUTLINE -> 167
            local && feedback == LocalHover.FACE -> hoverMarker
            opacity >= 1 -> 255
            else -> (opacity * if(local) 160 else 255).toInt().coerceAtLeast(1)
        }
        val visible = Rect(box.x.toDouble(), box.y.toDouble(), box.w.toDouble(), box.h.toDouble())
        // Keep the real edges that are close enough to affect the visible part of the border.
        val geometry = if (bounds != null && local && surface != "flat") {
            bounds.intersect(Rect(visible.x - 16, visible.y - 16, visible.w + 32, visible.h + 32))
        } else null
        val clip = geometry?.let { StageClip.forBox(it, box, unit * depth) }
        val rect = if (clip != null) requireNotNull(geometry) else visible
        // A single default space occupies four pixels plus the TextDisplay background margin.
        glyph(key, Glyph(" ", 0, rgb or (alpha shl 24), rect.x + rect.w / 2, rect.y + rect.h / 2,
            rect.w / 5, rect.h / 10, depth, clip = clip))
    }

    fun label(key: String, text: String, x: Double, y: Double, rgb: Int, size: Double = 1.0, z: Double = 5.6, font: String? = null, bold: Boolean = false) {
        glyph(key, Glyph(text, rgb, 0, x, y, size, size, z, font, textOpacity(), bold))
    }

    fun translatedLabel(key: String, translationKey: String, x: Double, y: Double, rgb: Int, size: Double, z: Double, font: String?, bold: Boolean) {
        glyph(key, Glyph(translationKey, rgb, 0, x, y, size, size, z, font, textOpacity(), bold, translate = true))
    }

    fun tooltipText(text: Any, x: Double, lastLineY: Double, size: Double, lineWidth: Int,
                    key: String = "hint.text", custom: Boolean = false) {
        val depth = 1.82
        // Alpha marks the tooltip quad. Green and blue carry the projected glyph size
        // in world units so the shader can add padding at the same scale as the text.
        val glyphUnit = (size * depth * unit * 65536 + 0.5).toInt().coerceIn(1, 65535)
        // Red stores the fade independently of the marker and the glyph projection scale.
        val fade = (opacity * 255).toInt().coerceIn(1,255)
        val background = if (custom) 0 else if (local) 0xa6000000.toInt() or (fade shl 16) or glyphUnit
            else ((opacity * 240).toInt() shl 24) or 0x100611
        glyph(key, Glyph("", 0xffffff, background, x, lastLineY, size, size, depth,
            component = text, lineWidth = lineWidth, opacity = textOpacity()))
    }

    fun caret(box: Rect, depth: Double, alpha: Double, shown: Boolean) {
        // The existing flat fill style uses alpha 162 in the enhanced renderer.
        val coverage = when {
            alpha < 1.0 -> (alpha * if (local) 160 else 255).toInt().coerceAtLeast(1)
            local -> 162
            else -> 255
        }
        val background = (coverage shl 24) or 0xffffff
        glyph("input-caret", Glyph(" ", 0, background, box.x + box.w / 2, box.y + box.h / 2,
            box.w / 5, box.h / 10, depth, backgroundVisible = shown))
    }

    // Values 247..249 carry bitmap clipping; never generate them for ordinary glyphs.
    private fun textOpacity(): Int {
        val alpha = if (opacity >= 1.0) 255 else (opacity * 246).toInt().coerceAtLeast(4)
        return if (mergedBackground && alpha == 166) 165 else alpha
    }

    fun image(key: String, box: Rect, clip: Rect, piece: Piece, depth: Double) {
        // BitmapProvider measures the rightmost non-transparent column, not the full image.
        val sx = box.w * piece.height / (8.0 * piece.width)
        val center = box.x + piece.advance * sx / 2.0
        val (opacity,rgb)=crop(box,box.intersect(clip) ?: return)
        glyph(key, Glyph(piece.symbol, rgb, 0, center, box.y+box.h/2, sx, box.h/8.0, depth, piece.font, opacity=if(opacity==255) textOpacity() else opacity))
    }

    fun cursor(pointer: Pointer, text: Boolean, hand: Boolean = false, target: Box? = null) {
        if (local) {
            // Encode the candidate rectangle once, never the mouse position.
            val stamp = when { text -> 0xfffd0fc6.toInt(); hand -> 0xfffd0fc7.toInt(); else -> 0xfffd0fc5.toInt() }
            val region = if ((hand || text) && target != null)
                StageClip.forBox(Rect(-1.0,-1.0,482.0,272.0),target,unit*1.45) else null
            glyph("cursor", Glyph(" ", 0, stamp, 240.0, 135.0, 16.0 / 5, 18.0 / 10, 1.45, clip=region))
            return
        }
        val symbol = when { text -> "Ⅰ"; hand -> "✦"; else -> "◥" }
        label("cursor-shadow", symbol, pointer.x + 0.5, pointer.y + 0.6, 0x101010, 1.19, 1.5)
        label("cursor", symbol, pointer.x, pointer.y, 0xffffff, 1.07, 1.48)
    }

    fun paint(commands: List<DrawCommand>) {
        for (command in commands) when (command) {
            is DrawCommand.Panel -> panel(command.key,command.box,command.rgb,command.depth,
                command.feedback,command.surface,command.bounds)
            is DrawCommand.Text -> {
                if (command.runs.isNotEmpty()) {
                    val content = richLine(command.runs,command.rgb,command.font,command.bold)
                    glyph(command.key,Glyph("",command.rgb,0,command.x,command.y,command.size,command.size,
                        command.depth,opacity=textOpacity(),component=content,lineWidth=8192))
                } else if (command.translate) translatedLabel(command.key,command.text,command.x,command.y,command.rgb,
                    command.size,command.depth,command.font,command.bold)
                else label(command.key,command.text,command.x,command.y,command.rgb,
                    command.size,command.depth,command.font,command.bold)
            }
            is DrawCommand.Bitmap -> image(command.key,command.box,command.clip,command.piece,command.depth)
            is DrawCommand.Item -> treeItem(command.key,command.bounds,command.material,command.depth,
                command.visual,command.clip)
            is DrawCommand.Avatar -> avatar(command.box,command.key,command.depth,command.chest,command.look)
        }
    }

}
