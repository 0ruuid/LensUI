package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.assets.Art
import com.hiusers.mc.lensui.core.*
import kotlin.math.roundToInt

/** Maps a resolved node to logical drawing commands. It needs no player, connection or display entities. */
internal class ComponentPainter(private val screen: TreeScreen, private val user: String,
                                private val art: Art, private val local: Boolean) {
    val colors = StateColors()
    private fun font(n: Node) = n.font?.takeIf { local }?.let { "lensui:${it.replace(':','/')}" }

    fun draw(p: Placed, z: Double, hover: Boolean, editing: Boolean, selected: Boolean,
             pressed: Boolean, value: String?, bar: Scrollbar?, allowLocalHover: Boolean = false): ComponentDraw {
        val output = DrawCommands()
        val n=p.node; val b=p.box; val id="node.${p.paintKey}"
        val accent=screen.accent
        val feedback = when {
            !local || !allowLocalHover || selected || pressed || editing -> LocalHover.NONE
            n.transitions.state != null || "hover" in n.styles -> LocalHover.OUTLINE
            else -> LocalHover.FACE
        }
        val size=n.size*p.zoom
        val variant=when {
            !n.enabled -> "disabled"
            editing -> "focus"
            pressed -> "pressed"
            selected -> "selected"
            hover -> "hover"
            else -> "normal"
        }
        val lightControl=n.type==Kind.BUTTON || n.type==Kind.CHECKBOX
        val button = lightControl && n.surface=="raised"
        val normal = n.styles["normal"] ?: n.background ?: when {
            lightControl -> 0xd0d1d4
            n.type==Kind.INPUT || n.type==Kind.SLIDER -> 0x222225
            else -> 0x4b4b51
        }
        val wanted=n.styles[variant] ?: when {
            !n.enabled -> if(button) 0xb7b8bc else 0x8e8e92
            editing -> 0x353236
            pressed && button -> normal
            selected && n.styles["selected"]!=null -> n.styles.getValue("selected")
            pressed -> n.styles["hover"] ?: normal
            selected -> accent
            hover && (n.type.control || n.action!=null) && feedback != LocalHover.FACE -> if(lightControl) 0xf2f2f3 else 0x66666f
            else -> normal
        }
        val bg = n.transitions.state?.takeIf { !p.retired && !editing &&
            (lightControl || n.type == Kind.PANEL || n.background != null) }
            ?.let { colors.sample(p.identity, wanted, it) } ?: wanted
        val ink=when {
            !n.enabled -> 0x55565b
            n.color!=null -> n.color
            lightControl && ((bg shr 16)+((bg shr 8) and 255)*2+(bg and 255))>470 -> 0x202024
            else -> 0xffffff
        }
        val surface=when {
            button && !n.enabled -> "disabled"
            (button || n.type == Kind.PANEL && n.action != null && n.surface == "raised") && variant=="pressed" -> "pressed"
            n.type.container && n.surface=="raised" && n.action==null -> "frame"
            else -> n.surface
        }
        val fontId=n.font.takeIf { local }
        val panelBounds = p.bounds.takeUnless { p.whole }
        fun advance(cp:Int)=art.advance(fontId,cp)+(if(n.bold) 1 else 0)
        fun label(text:String, color:Int=ink) {
            val centerY=p.bounds.y+p.bounds.h/2 + when {
                !button -> 0.0
                surface=="pressed" -> 1.0
                surface=="disabled" -> -0.75
                else -> -1.25
            }
            if(centerY-4.5*size < b.y || centerY+4.5*size > b.y+b.h) return
            val padding = 2
            val width=((p.bounds.w-padding*2)/size).toInt()
            val value=fitLabel(text,width,advance=::advance)
            val half=value.codePoints().toArray().sumOf { advance(it) }*size/2
            val centerX=when(n.align) {
                "left" -> p.bounds.x+padding+half
                "right" -> p.bounds.x+p.bounds.w-padding-half
                else -> p.bounds.x+p.bounds.w/2
            }
            if(p.whole) {
                n.outline?.let { rim ->
                    // Four small offsets keep the glyph's original advance and baseline.
                    // No outline on clipped labels: partial glyphs must not escape a scissor.
                    val offset = .65*size
                    for (i in 0..3) {
                        val x = centerX + if (i and 1 == 0) -offset else offset
                        val y = centerY + if (i and 2 == 0) -offset else offset
                        if (n.translate) output.translatedLabel("$id.edge$i",n.text,x,y,rim,size,z-.006,font(n),n.bold)
                        else output.label("$id.edge$i",value,x,y,rim,size,z-.006,font(n),bold=n.bold)
                    }
                }
                if (n.translate) output.translatedLabel("$id.text", n.text, centerX, centerY, color, size, z-.012, font(n), n.bold)
                else output.label("$id.text",value,centerX,centerY,color,size,z-.012,font(n),bold=n.bold)
            } else {
                // Clip at glyph boundaries, retaining the original alignment, never split a surrogate pair.
                val codes=value.codePoints().toArray()
                val widths=codes.map { advance(it)*size }
                var x=centerX-widths.sum()/2
                var left=0.0; var right=0.0
                val visible=StringBuilder()
                for(i in codes.indices) {
                    val end=x+widths[i]
                    if(x>=b.x && end<=b.x+b.w) {
                        if(visible.isEmpty()) left=x
                        visible.appendCodePoint(codes[i]); right=end
                    }
                    x=end
                }
                if(visible.isNotEmpty()) output.label("$id.text",visible.toString(),(left+right)/2,centerY,color,size,z-.012,font(n),bold=n.bold)
            }
        }
        when(n.type) {
            Kind.STACK,Kind.FLEX,Kind.GRID,Kind.SCROLL,Kind.CANVAS,Kind.PANEL -> {
                if(n.background!=null || n.type==Kind.PANEL) output.panel(id,b,bg,z,feedback=feedback,surface=surface,bounds=panelBounds)
                if(n.type==Kind.PANEL && selected && b.w>4) {
                    output.panel("$id.selection",Box(b.x,b.y,3,b.h,b.overscan),accent,z-.009,surface="flat")
                }
                bar?.let {
                    val trackColor = n.scrollSpec.scrollbar.track
                    if (trackColor != null) {
                        output.panel("$id.track",it.track,trackColor,it.depth+0.004)
                    }
                    output.panel("$id.bar",it.box,n.scrollSpec.scrollbar.thumb,it.depth)
                }
            }
            Kind.TEXT -> if (n.flow == null) label(n.text.replace("{player}",user)) else {
                val paragraph = Typesetter.layout(n,p.bounds,p.zoom,user,p.visible) { art.advance(fontId,it) }
                paragraph.lines.forEachIndexed { i, line ->
                    output.line("$id.line$i",line,ink,size,z-.012,font(n),n.bold)
                }
            }
            Kind.BUTTON -> {
                output.panel(id,b,bg,z,feedback=feedback,surface=surface,bounds=panelBounds)
                label(n.text)
            }
            Kind.INPUT -> {
                val value=requireNotNull(value)
                output.panel(id,b,bg,z,feedback=feedback,surface=surface,bounds=panelBounds)
                val placeholder = !editing && value.isEmpty()
                val geometry = inputGeometry(if (placeholder) n.placeholder else value, p.bounds, p.visible,
                    size, n.align, tail = !placeholder, advance = ::advance)
                geometry.label?.let {
                    output.label("$id.text", it.text, it.x, it.y, if (placeholder) 0xbebec5 else ink,
                        size, z-.012, font(n), bold = n.bold)
                }
                return output.finish(geometry.caret?.takeIf { editing && n.enabled }?.let { Caret(it, z-.014, p.alpha) })
            }
            Kind.CHECKBOX -> {
                output.panel(id,b,bg,z,feedback=feedback,surface=surface,bounds=panelBounds)
                val checked=value.toBoolean()
                if (n.align!="left" || !p.whole || b.w<38 || b.h<14) {
                    label((if(checked) "☑  " else "☐  ")+n.text,ink)
                } else {
                    label(fitLabel(n.text,((b.w-28)/size).toInt()),ink)
                    val edge=minOf(16,b.h-2)
                    val mark=Box(b.x+b.w-edge,b.y+(b.h-edge)/2,edge,edge,b.overscan)
                    output.panel("$id.check",mark,if(checked) accent else 0x27282b,z-.004,surface="inset")
                    if (checked) output.label("$id.tick","✔",mark.cx,mark.cy,0x151518,1.0,z-.011,bold=true)
                }
            }
            Kind.SLIDER -> {
                if(!p.whole) return output.finish()
                val value=if(n.meter!=null) n.value else requireNotNull(value).toInt()
                val fraction=(value-n.min).toDouble()/(n.max-n.min)
                val height=if(n.meter!=null) b.h else minOf(b.h,7)
                val track=Box(b.x,b.y+(b.h-height)/2,b.w,height,b.overscan)
                val knobWidth=minOf(10,b.w)
                val pos=((b.w-knobWidth)*fraction).roundToInt()
                val fill=if(n.meter!=null) (b.w*fraction).roundToInt() else pos+knobWidth/2
                output.panel(id,track,n.background ?: 0x212225,z,surface="inset")
                if(fill>0) output.panel("$id.fill",track.copy(w=fill),n.color ?: accent,z-.004,surface="flat")
                if(n.meter!=null) { label(value.toString(),0xffffff); return output.finish() }
                val h=minOf(17,b.h)
                val knob=Box(b.x+pos,b.y+(b.h-h)/2,knobWidth,h,b.overscan)
                output.panel("$id.knob",knob,if(hover) 0xffffff else 0xd0d1d4,z-.008)
            }
            Kind.PLAYER -> if(p.whole) {
                val look = requireNotNull(n.appearance)
                val skin = look.skin
                val missing = if (skin != null && packSkin.matches(skin)) {
                    val sprite = art.sprites["skin:" + skin.substringAfter(':')]
                    sprite == null || sprite.width != 64 || sprite.height != 64 || sprite.border != 0
                } else false
                output.avatar(b,id,z,n.src,if (missing) look.copy(skin=null) else look)
            }
            Kind.ITEM -> {
                val depth = z - .009
                val clip = if (!p.whole && local) p.itemClip(screen.scale, depth) else null
                if (!p.whole && clip == null) return output.finish()
                if (selected || (hover && n.surface != "flat")) {
                    output.panel("$id.base", b, if (selected) accent else 0x81818a, z, bounds = panelBounds)
                }
                val geometry = if (clip != null) p.bounds else Rect(b.x.toDouble(), b.y.toDouble(), b.w.toDouble(), b.h.toDouble())
                output.treeItem(id,geometry,n.src!!,depth,n.visual,clip)
            }
            Kind.ICON,Kind.IMAGE,Kind.NINE -> {
                val sprite = art.sprites[n.src] ?: return output.finish()
                if (n.type != Kind.NINE && sprite.border != 0) return output.finish()
                if(local) sprite.slices(p.bounds,p.zoom).forEachIndexed { i,(box,piece) ->
                    output.image("$id.$i",box,p.visible,piece,z)
                } else if(n.type==Kind.NINE) output.panel(id,b,when(n.src) { "title" -> 0xd0d1d4; "well" -> 0x303136; else -> 0x48494e },z) else label("✦",accent)
                p.mapMarker?.let { m ->
                    val edges = listOf(m.copy(h=1),m.copy(y=m.y+m.h-1,h=1),m.copy(w=1),m.copy(x=m.x+m.w-1,w=1))
                    edges.forEachIndexed { i,edge -> output.panel("$id.edge$i",edge,0xfff4d6,z-.004,surface="flat") }
                }
                p.caption(::advance)?.let { (label, size) ->
                    output.panel("$id.caption",label,0x18191f,z-.003,surface="flat")
                    output.label("$id.name",n.text,label.cx,label.cy,if (hover) accent else ink,size,z-.009,font(n))
                }
            }
            Kind.TOOLTIP -> Unit
        }
        return output.finish()
    }
}
