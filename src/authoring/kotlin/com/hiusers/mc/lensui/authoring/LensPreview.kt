package com.hiusers.mc.lensui.authoring

import com.hiusers.mc.lensui.assets.*
import com.hiusers.mc.lensui.core.*
import java.io.File
import java.util.Base64

/** Read-only layout report. No Bukkit, script evaluation or remote resources. Only embed the bundled OFL font. */
internal class LensPreview(private val art: Art, private val source: (String) -> ByteArray) {
    constructor(art: Art, folder: File) : this(art, { folder.resolve(it).readBytes() })
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun hex(rgb: Int) = "#%06x".format(rgb)
    private val audit = VisualAudit()
    private val images = linkedMapOf<String, String>()

    fun write(screen: TreeScreen, output: File, offsets: Map<String,Int> = emptyMap()): Int {
        audit.clear()
        images.clear()
        val pages = (listOf(screen) + screen.breakpoints.map { it.screen }).joinToString("") { render(it,offsets) }
        val warnings = audit.warnings
        val resources = images.entries.mapIndexed { i, (_, data) -> "--img$i:url(data:image/png;base64,$data);" }.joinToString("")
        val pixel = if (screen.allNodes.none { it.font == PixelFont.ID }) "" else {
            val encoded = Base64.getEncoder().encodeToString(PixelFont.bytes)
            "@font-face{font-family:LensPixel;src:url(data:font/ttf;base64,$encoded) format('truetype')}"
        }
        val diagnostics = warnings.joinToString("") { "<li>${esc(it)}</li>" }
        output.parentFile.mkdirs()
        output.writeText("""<!doctype html><html lang="zh-CN"><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src data:">
            <title>LensUI · ${esc(output.nameWithoutExtension)}</title><style>
            $pixel
            :root{$resources} body{margin:32px auto;padding:0 16px;max-width:960px;background:#13141a;color:#f4f2ec;font:15px/1.6 system-ui}
            h1{font-size:24px}h2{font:600 17px monospace;color:#d6c4ff;margin-top:32px}li{color:#ffbc89}
            .canvas{position:relative;overflow:hidden;background:#22242d;aspect-ratio:16/9;container-type:inline-size}
            .layer{position:absolute;box-sizing:border-box;overflow:hidden;display:flex;align-items:center;white-space:pre;image-rendering:pixelated}
            .scrollbar{position:absolute;box-sizing:border-box;pointer-events:none;border-radius:.2cqw}
            .raised{box-shadow:inset 0 .28cqw #ffffff30,inset 0 -.55cqw #0004;outline:.16cqw solid #16161b}
            .inset{box-shadow:inset 0 .45cqw #0004}.ghost{border:1px dashed #918b9d;color:#98919e;background:#8882;justify-content:center;font:1.5cqw monospace}
            </style><body><h1>${esc(output.nameWithoutExtension)} · 布局检查</h1>
            480 × 270 · 默认数据 · ${warnings.size} 条提示。浏览器近似预览，不运行 Kether；虚线框为模型占位。悬停查看组件 ID。
            <ul>$diagnostics</ul>$pages</body></html>""".trimIndent())
        audit.write(output,screen)
        println("Preview: $output (${warnings.size} warnings)")
        warnings.forEach { println("  $it") }
        return warnings.size
    }

    private fun render(screen: TreeScreen, offsets: Map<String,Int>): String {
        val variants = if (screen.sources.isEmpty()) listOf("default") else
            listOf("ready","initial_loading","empty","failed","appending","refreshing","end","search","busy","disabled")
        // Exercise individual reachable state changes rather than a combinatorial product.
        val probes = linkedSetOf<Pair<String,String>>()
        for (node in screen.nodes) {
            val action = node.action ?: continue
            val key = action.substringAfter(':').substringBefore(':')
            when (action.substringBefore(':')) {
                "toggle" -> probes += key to (!screen.stateDefaults.getValue(key).toString().toBoolean()).toString()
                "set" -> probes += key to action.substringAfterLast(':')
            }
        }
        val cases = variants.map { it to null } + probes.take(12).map { variants.first() to it }
        return screen.pages.keys.joinToString("") { page ->
          cases.joinToString("") { (variant,probe) ->
            val data = Bindings(screen, "Player")
            if (probe != null) data.state[probe.first] = probe.second
            for ((name,declaration) in screen.sources) {
                val prefix = "load.$name."
                val empty = variant in listOf("initial_loading","empty","failed")
                val mock = screen.defaults.lists[name].orEmpty()
                if (empty) data.update(Dataset.read(mapOf(name to emptyList<Row>())))
                val state = if (variant in setOf("end","search","busy","disabled")) "ready" else variant
                data.status[prefix+"state"]=state
                for (key in listOf("ready","initial_loading","empty","failed","appending","refreshing")) {
                    data.status[prefix+key]=(key==state).toString()
                }
                data.status[prefix+"retryable"]=(state=="failed").toString()
                data.status[prefix+"skeleton"]=(state=="initial_loading").toString()
                data.status[prefix+"initial"]=(state=="initial_loading").toString()
                data.status[prefix+"loading"]=(state in setOf("initial_loading","appending","refreshing")).toString()
                data.status[prefix+"end"]=(variant=="end").toString()
                data.status[prefix+"hasNext"]=(!empty && variant!="end").toString()
                data.status[prefix+"loadedCount"]=(if (empty) 0 else mock.size).toString()
                data.status[prefix+"totalCount"]=if (empty) "0" else mock.size.toString()
                if (variant=="search") declaration.search?.let { data.values[it]=mock.firstOrNull()?.get("name").orEmpty() }
            }
            val actions = screen.allNodes.mapNotNull { it.action?.takeIf { a -> a.startsWith("emit:") } } +
                screen.overlays.values.mapNotNull { it.confirm?.let { id -> "emit:$id" } }
            actions.distinct().forEach {
                data.status["action."+it.drop(5)+".busy"]=(variant=="busy").toString()
                if (variant == "busy") for (rows in data.dataset.lists.values) {
                    val id = rows.firstOrNull()?.get("id") ?: continue
                    data.status[ActionJobs.rowKey(page, id, it.drop(5)) + "rowBusy"] = "true"
                }
            }
            val scene = listOfNotNull(screen.layoutId.takeUnless { it == "default" },page,
                variant.takeUnless { it == "default" },probe?.let { "state.${it.first}=${it.second}" }).joinToString(" · ")
            val layout = Layout(screen, page, screen.durations.getValue(page), offsets, bindings=data,
                outside={ audit.report("outside",scene,it,"完全超出可见区域") })
            audit.inspect(layout,scene)
            val layers = layout.layers.joinToString("") { p ->
                layer(if (variant=="disabled") p.copy(node=p.node.copy(enabled=false)) else p, scene, screen.accent)
            }
            val bars = layout.scrollbars.entries.mapNotNull { (id, bar) ->
                val node = layout.layers.firstOrNull { it.node.id == id }?.node ?: return@mapNotNull null
                scrollbar(bar, node.scrollSpec.scrollbar)
            }.joinToString("")
            val label=esc(scene)
            val base = "<section><h2>$label</h2><div class=canvas>$layers$bars</div></section>"
            if (variant == variants.first() && probe == null && screen.overlays.isNotEmpty())
                base + previews(screen, layout, data, page, scene, layers + bars)
            else base
          }
        }
    }

    private fun previews(screen: TreeScreen, layout: Layout, data: Bindings, page: String, scene: String, base: String): String {
        val rendered = mutableSetOf<String>()
        val output = StringBuilder()
        fun render(spec: OverlaySpec, parent: Layout, bindings: Bindings, under: String, path: String, depth: Int) {
            if (depth > screen.overlayLimit || spec.id in rendered) return
            val action = spec.kind.name.lowercase() + ":" + spec.id
            val origin = parent.layers.firstOrNull { it.node.action == action }
            val target = if (spec.kind.name == "POPOVER")
                spec.anchor?.let { parent.placed(it) } ?: origin ?: return else null
            rendered += spec.id
            val box = overlayBox(spec, target?.box)
            val row = origin?.node?.let { bindings.row(it.id,it.itemId) }.orEmpty()
            val child = bindings.child(spec.screen, Dataset.read(emptyMap<String, Any>()), row)
            val label = "$path / ${spec.id}"
            val view = Layout(spec.screen,spec.id,600,emptyMap(),bindings=child,layerBox=box,
                outside={ audit.report("outside",label,it,"完全超出可见区域") })
            val alpha = (spec.backdrop ushr 24) / 255.0
            val color = hex(spec.backdrop and 0xffffff)
            audit.inspect(view,label)
            val content = under + "<div style='position:absolute;inset:0;background:$color;opacity:$alpha'></div>" +
                view.layers.joinToString("") { layer(it, label, screen.accent) } +
                view.scrollbars.entries.joinToString("") { (id, bar) ->
                    scrollbar(bar,requireNotNull(view.node(id)).scrollSpec.scrollbar)
                }
            output.append("<section><h2>${esc(label)}</h2><div class=canvas>$content</div></section>")
            for (placed in view.layers) {
                val next = placed.node.action ?: continue
                if (next.substringBefore(':') in setOf("modal","popover"))
                    screen.overlays[next.substringAfter(':')]?.let { render(it,view,child,content,label,depth+1) }
            }
        }
        for (spec in screen.overlays.values) {
            if (layout.layers.any { it.node.action == spec.kind.name.lowercase() + ":" + spec.id })
                render(spec, layout, data, base, scene, 1)
        }
        if (page == screen.initial) for (spec in screen.overlays.values) {
            if (screen.allNodes.none { it.action == spec.kind.name.lowercase() + ":" + spec.id })
                render(spec,layout,data,base,scene,1)
        }
        return output.toString()
    }

    private fun layer(p: Placed, page: String, accent: Int): String {
        val n = p.node; val b = p.box
        val family = if (n.font == PixelFont.ID) "LensPixel,system-ui" else "system-ui"
        val boxStyle = "left:${b.x/4.8}%;top:${b.y/2.7}%;width:${b.w/4.8}%;height:${b.h/2.7}%;"
        val clippedBitmap = n.type.bitmap && !p.whole
        val style = StringBuilder(if (clippedBitmap) {
            val r = p.bounds
            "left:${(r.x-b.x)/4.8}cqw;top:${(r.y-b.y)/4.8}cqw;width:${r.w/4.8}cqw;height:${r.h/4.8}cqw;"
        } else boxStyle).append("opacity:${p.alpha};")
        var surface = ""
        var content = ""
        val light = n.type == Kind.BUTTON || n.type == Kind.CHECKBOX
        val normal = n.styles["normal"] ?: n.background ?: if (light) 0xd0d1d4 else if (n.type.control) 0x222225 else 0x4b4b51
        val bg = if (n.enabled) normal else n.styles["disabled"] ?: 0xb7b8bc
        if (n.type == Kind.PANEL || n.type.container && n.background != null || light || n.type == Kind.INPUT) {
            style.append("background:${hex(bg)};"); surface = n.surface
        }
        when {
            n.type.bitmap -> {
                val id = requireNotNull(n.src)
                val border = art.sprites[id]?.border ?: return ""
                images.getOrPut(id) {
                    val name = id.replace(':','.') + (if (border > 0) ".$border" else "") + ".png"
                    Base64.getEncoder().encodeToString(source(name))
                }
                val url = "var(--img${images.keys.indexOf(id)})"
                if (n.type == Kind.NINE) style.append("border:${border*p.zoom/4.8}cqw solid transparent;border-image:$url $border fill stretch;")
                else style.append("background:$url center/100% 100% no-repeat;")
            }
            n.type == Kind.PLAYER || n.type == Kind.ITEM -> {
                surface = "ghost"
                val label = n.src ?: "PLAYER"
                content = if (n.type == Kind.ITEM && b.w < label.length * 5) "◆" else esc(label)
            }
            n.type == Kind.SLIDER -> {
                val percent = 100.0 * (n.value - n.min) / (n.max - n.min)
                val height = if (n.meter != null) "100%" else "1.4cqw"
                style.append("background:linear-gradient(to right,${hex(n.color ?: accent)} $percent%,${hex(bg)} $percent%) center/100% $height no-repeat;")
            }
            n.type == Kind.TEXT && n.flow != null -> {
                val size = n.size*p.zoom
                val paragraph = Typesetter.layout(n,p.bounds,p.zoom,"Player",p.visible) { art.advance(n.font,it) }
                if (paragraph.clipped) audit.report("truncated",page,n.id,"文字可能被截断")
                return paragraph.lines.joinToString("") { line ->
                    val runs = line.runs.joinToString("") { run ->
                        val ink = hex(run.color ?: n.color ?: 0xffffff)
                        val weight = if (run.bold ?: n.bold) 700 else 400
                        """<span style="color:$ink;font-weight:$weight">${esc(run.text)}</span>"""
                    }
                    """<div class="layer" title="${esc(n.id)}" style="left:${line.x/4.8}%;top:${line.y/2.7}%;transform:translate(-50%,-50%);opacity:${p.alpha};font:${10*size/4.8}cqw/1 $family;white-space:pre">$runs</div>"""
                }
            }
            n.type == Kind.TEXT || n.type.control -> {
                val size = n.size * p.zoom
                val label = when (n.type) {
                    Kind.INPUT -> n.text.ifEmpty { n.placeholder }
                    Kind.CHECKBOX -> (if (n.checked) "☑ " else "☐ ") + n.text
                    else -> n.text.replace("{player}", "Player")
                }
                val padding = if (n.type == Kind.INPUT) 8 else 2
                val fitted = fitLabel(label, ((p.bounds.w-2*padding)/size).toInt()) { art.advance(n.font,it) + if (n.bold) 1 else 0 }
                if (fitted != label || p.bounds.h < 9*size) audit.report("truncated",page,n.id,"文字可能被截断")
                content = esc(fitted)
                val ink = when {
                    !n.enabled -> 0x55565b
                    n.type == Kind.INPUT && n.text.isEmpty() -> 0xbebec5
                    n.color != null -> n.color
                    light && (bg shr 16)+((bg shr 8) and 255)*2+(bg and 255)>470 -> 0x202024
                    else -> 0xffffff
                }
                if (p.whole && n.outline != null) {
                    val radius = .65*size/4.8
                    val shadow = (0..3).joinToString(",") { i ->
                        val x = if (i and 1 == 0) -radius else radius
                        val y = if (i and 2 == 0) -radius else radius
                        "${x}cqw ${y}cqw ${hex(n.outline)}"
                    }
                    style.append("text-shadow:$shadow;")
                }
                val align = when(n.align) { "left" -> "flex-start"; "right" -> "flex-end"; else -> "center" }
                style.append("justify-content:$align;color:${hex(ink)};padding:0 ${padding/4.8}cqw;font:${if(n.bold) 700 else 400} ${10*size/4.8}cqw/1 $family;")
            }
            else -> if (n.background == null && n.type != Kind.PANEL) return ""
        }
        val layer = "<div class=\"layer $surface\" title=\"${esc(n.id)}\" style=\"$style\">$content</div>"
        fun css(b: Box) = "left:${b.x/4.8}%;top:${b.y/2.7}%;width:${b.w/4.8}%;height:${b.h/2.7}%;"
        val marker = p.mapMarker?.let {
            """<div class="layer" style="${css(it)}border:1px solid #fff4d6"></div>"""
        }.orEmpty()
        val caption = p.caption { art.advance(n.font,it) }?.let { (box,size) ->
            """<div class="layer" style="${css(box)}background:#18191f;opacity:${p.alpha};color:${hex(n.color ?: 0xffffff)};font-family:$family;font-size:${10*size/4.8}cqw;justify-content:center">${esc(n.text)}</div>"""
        }.orEmpty()
        return if (clippedBitmap) "<div class=\"layer\" style=\"$boxStyle\">$layer</div>" else layer+marker+caption
    }

    private fun scrollbar(bar: Scrollbar, style: ScrollbarStyle): String {
        fun css(b: Box) = "left:${b.x/4.8}%;top:${b.y/2.7}%;width:${b.w/4.8}%;height:${b.h/2.7}%;"
        val track = style.track?.let(::hex) ?: "#00000038"
        return "<div class=\"scrollbar\" style=\"${css(bar.track)}background:$track;\"></div>" +
            "<div class=\"scrollbar\" style=\"${css(bar.box)}background:${hex(style.thumb)};\"></div>"
    }
}
