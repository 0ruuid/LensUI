package com.hiusers.mc.lensui.core

import com.hiusers.mc.lensui.LensOverlayKind
import com.hiusers.mc.lensui.LensPlacement
import java.io.File

internal object TreeParser {
    private val id = Regex("[a-z][a-z0-9_-]{0,47}")
    private val columnName = Regex("[a-zA-Z_][a-zA-Z0-9_.-]{0,63}")
    private val common = "visibleIf enabledIf variants sounds hint blockInput id type x y w h anchor pivot z grow tooltip tooltipItem actionContext selectOnEmit layoutTransition stateTransition contentTransition tooltipTransition enter leave sharedKey keyframes replayOn visible enabled hover press loop states surface on condition denied cooldown"
    private val caption = "text font size color align bold translate"
    private fun keys(k: Kind) = when(k) {
        Kind.STACK -> "background children padding clip fitContent action"
        Kind.PANEL -> "background children padding clip action"
        Kind.FLEX -> "background children padding clip gap direction fitContent"
        Kind.GRID -> "background children padding clip gap columns rows items template filter searchFields match sort sortType descending"
        Kind.SCROLL -> "background children padding gap direction items template filter searchFields match sort sortType descending rowHeight itemWidth smoothTicks snapToItems onEnd scrollbar fitContent resetOn"
        Kind.CANVAS -> "background items template capacity minZoom maxZoom focusOn focusAnchor onReset"
        Kind.TEXT -> "$caption outline wrap maxLines lineHeight valign overflow runs"
        Kind.BUTTON -> "$caption action background"
        Kind.INPUT -> "$caption placeholder background onInput debounceTicks"
        Kind.CHECKBOX -> "$caption checked background"
        Kind.SLIDER -> "min max value step color background meter"
        Kind.ICON -> "src action text color size font"
        Kind.IMAGE, Kind.NINE, Kind.ITEM -> "src action"
        Kind.PLAYER -> "action chest skin model equipment inheritEquipment"
        Kind.TOOLTIP -> "$caption target background"
    }
    private class Fields(val data: Map<*,*>, val path: String) {
        fun check(keys: String) {
            val allowed=keys.split(' ')
            for (key in data.keys) require(key in allowed) { "$path: unexpected field '$key'" }
        }
        fun bad(k: String): Nothing = throw IllegalArgumentException("$path.$k invalid or missing")
        fun str(k: String, default: String?=null, limit: Int=96): String {
            if (k !in data) return default ?: bad(k)
            return (data[k] as? String)?.takeIf { it.length<=limit && it.none { c-> c.isISOControl() || c=='§' } } ?: bad(k)
        }
        fun asset(k: String) = str(k, limit=97).takeIf { s -> s.split(':').let { it.size<=2 && it.all(id::matches) } } ?: bad(k)
        fun name(k: String) = str(k).takeIf(id::matches) ?: bad(k)
        fun int(k: String, default: Int, range: IntRange=-2048..2048) = if(k !in data) default else (data[k] as? Int)?.takeIf { it in range } ?: bad(k)
        fun num(k: String, default: Double, range: ClosedFloatingPointRange<Double>) = if(k !in data) default else (data[k] as? Number)?.toDouble()?.takeIf { it in range } ?: bad(k)
        fun bool(k: String) = if(k !in data) false else data[k] as? Boolean ?: bad(k)
        fun ratio(k:String): Double? {
            val raw=data[k] as? String ?: return null
            if (!raw.endsWith('%')) bad(k)
            return raw.dropLast(1).toIntOrNull()?.takeIf { it in 1..100 }?.div(100.0) ?: bad(k)
        }
        fun point(k: String): Point {
            if(k !in data) return Point()
            val pair=data[k] as? List<*> ?: bad(k)
            if(pair.size!=2) bad(k)
            fun unit(i:Int)=(pair[i] as? Number)?.toDouble()?.takeIf { it in 0.0..1.0 } ?: bad(k)
            return Point(unit(0),unit(1))
        }
        fun rgb(k:String): Int? {
            if(k !in data) return null
            val hex=str(k).removePrefix("#")
            return if(hex.matches(Regex("[0-9a-fA-F]{6}"))) hex.toInt(16) else bad(k)
        }
        fun list(k:String) = if(k !in data) emptyList<Any>() else data[k] as? List<*> ?: bad(k)
        fun appearance(): Appearance {
            val skin = if ("skin" in data) str("skin").takeIf {
                binding.matches(it) || skinName.matches(it) || skinUuid.matches(it) || packSkin.matches(it)
            } ?: bad("skin") else null
            val model = if ("model" in data) str("model").takeIf { it in setOf("wide","slim") } ?: bad("model") else null
            if (model != null && (skin == null || !packSkin.matches(skin))) bad("model")
            val equipment = if ("equipment" !in data) emptyMap() else {
                val raw = data["equipment"] as? Map<*,*> ?: bad("equipment")
                raw.entries.associate { (slot,value) ->
                    if (slot !is String || slot !in gearKeys || value !is String ||
                        !(materialName.matches(value) || binding.matches(value))) bad("equipment.$slot")
                    slot to value
                }
            }
            return Appearance(skin, model, "inheritEquipment" !in data || bool("inheritEquipment"), equipment)
        }
        fun styles():Map<String,Int> {
            if ("states" !in data) return emptyMap()
            val states=Fields(data["states"] as? Map<*,*> ?: bad("states"),"$path.states")
            states.check("normal hover pressed selected disabled focus")
            return states.data.keys.associate { key -> key as String to requireNotNull(states.rgb(key)) }
        }
        fun condition(k: String, default: Boolean = true): String {
            if (k !in data) return default.toString()
            val v = data[k]
            if (v is Boolean) return v.toString()
            if (v is String && binding.matches(v.removePrefix("!"))) return v
            bad(k)
        }
        fun transitions(parent: Transitions): Transitions {
            fun read(k: String, inherited: Transition? = null): Transition? {
                if (k !in data) return inherited
                if (data[k] == false) return null
                val input = Fields(data[k] as? Map<*, *> ?: bad(k), "$path.$k")
                val visual = k == "enter" || k == "leave" || k == "contentTransition"
                input.check(if (visual) "ticks easing preset distance fromAlpha" else "ticks easing")
                val easing = input.str("easing", "out")
                if (easing !in setOf("linear","in","out","in-out")) input.bad("easing")
                val preset = input.str("preset","fade")
                if (preset !in setOf("fade","slide-up","slide-down","slide-left","slide-right","scale","expand","collapse")) input.bad("preset")
                return Transition(input.int("ticks",4,1..40), easing, preset, input.int("distance",6,0..480),
                    input.num("fromAlpha", if (k == "contentTransition") 0.72 else 0.0, 0.0..1.0))
            }
            return Transitions(read("layoutTransition",parent.layout), read("enter"), read("leave"),
                read("contentTransition",parent.content), read("stateTransition",parent.state),
                read("tooltipTransition",parent.tooltip), if ("sharedKey" in data) name("sharedKey") else null)
        }
        fun motion(k: String): Motion {
            if (k !in data) return Motion()
            val frames=list(k)
            if(frames.size !in 2..32) bad(k)
            var last = Frame(-1,0.0,0.0,1.0,"linear")
            return Motion(frames.mapIndexed { i,raw ->
                val v=Fields(raw as? Map<*,*> ?: bad(k),"$path.$k[$i]")
                v.check(if(k=="transition") "tick x y alpha easing" else "tick x y scale alpha easing")
                val tick=v.int("tick",-1,0..600)
                if(tick<=last.tick || i==0 && tick!=0) v.bad("tick")
                val easing=v.str("easing","linear")
                if(easing !in setOf("linear","in","out","in-out")) v.bad("easing")
                Frame(tick,v.num("x",last.x,-960.0..960.0),v.num("y",last.y,-540.0..540.0),
                    v.num("scale",last.scale,0.1..2.0),easing,v.num("alpha",last.alpha,0.0..1.0)).also { last=it }
            })
        }
    }
    private fun Fields.scrollSpec(type: Kind, repeat: RepeatSpec?, design: Design): ScrollSpec {
        if (type != Kind.SCROLL) return ScrollSpec()
        val style = if ("scrollbar" !in data) ScrollbarStyle(thumb = design.accent) else {
            val raw = data["scrollbar"] as? Map<*,*> ?: bad("scrollbar")
            val bar = Fields(raw, "$path.scrollbar")
            bar.check("width thumb track autoHideTicks")
            ScrollbarStyle(
                width = bar.int("width", 1, 0..12),
                thumb = if ("thumb" in bar.data) requireNotNull(bar.rgb("thumb")) else design.accent,
                track = bar.rgb("track"),
                autoHideTicks = bar.int("autoHideTicks", 0, 0..200)
            )
        }
        val onEnd = if ("onEnd" !in data) null else {
            require(repeat != null) { "$path.onEnd only applies to dynamic scroll" }
            val value = str("onEnd")
            value.takeIf { Regex("emit:[a-z][a-z0-9_-]{0,47}").matches(it) } ?: bad("onEnd")
        }
        val resetOn = if ("resetOn" in data) binding.matchEntire(str("resetOn"))?.groupValues?.get(1) ?: bad("resetOn") else null
        return ScrollSpec(int("smoothTicks", 0, 0..12), bool("snapToItems"), onEnd, style, resetOn)
    }
    private fun validStateValue(default: Any?, raw: String) =
        raw.isNotEmpty() && ':' !in raw && '$' !in raw && validState(default,raw)

    fun read(file: File): String {
        require(file.length() in 1..524288) { "${file.name}: size must be 1..524288" }
        return file.readText()
    }
    fun load(file: File) = load(read(file))
    fun load(text: String): Map<*,*> = ScreenJson.parse(text)
    fun parse(source: Map<*,*>): TreeScreen {
        val raw = if ("components" in source) ComponentCompiler(ComponentLibrary("",emptyMap()))
            .compile(source.document("screen")) else source
        val base = parseLayout(raw,"default",emptyMap())
        val variants = Breakpoint.compile(raw["breakpoints"]) { name, patches ->
            parseLayout(raw,name,patches,base.defaults)
        }
        return if (variants.isEmpty()) base else base.copy(breakpoints=variants)
    }

    private fun parseLayout(raw: Map<*,*>, layoutId: String, patches: Map<String,Document>, shared: Dataset? = null): TreeScreen {
        val unmatched = patches.keys.toMutableSet()
        val root=Fields(raw,"screen")
        root.check("format initial pages transition scale sensitivity localSensitivity data sources components theme exit scripts on requiresPack fullscreen font modals popovers overlayLimit clientInterpolation breakpoints state sounds")
        val state = raw.document("screen").section("state")
        require(state.size <= 64 && state.all { (key, value) ->
            id.matches(key) && (value is Number || value is Boolean ||
                value is String && value.length <= 128 && value.none { it.isISOControl() })
        }) { "Invalid state declaration" }
        val scripts = ScreenScripts.parse(raw)
        require(root.str("format")=="lensui/v1") { "expected format: lensui/v1" }
        val pages=raw["pages"] as? Map<*,*> ?: root.bad("pages")
        if (pages.size !in 1..16 || pages.keys.any { it !is String || !id.matches(it) }) root.bad("pages")
        val design=Design(raw)
        val defaultFont = if ("font" in raw) root.asset("font") else null
        val defaults = shared ?: Dataset.read(if ("data" in raw) raw["data"] as? Map<*,*> ?: root.bad("data") else emptyMap<String,Any>())
        fun declarations(key: String): Map<*, *> {
            if (key !in raw) return emptyMap<String, Any>()
            val defs = raw[key] as? Map<*, *> ?: root.bad(key)
            if (defs.size > 16 || defs.keys.any { it !is String || !id.matches(it) }) root.bad(key)
            return defs
        }
        val modals = declarations("modals")
        val popovers = declarations("popovers")
        require(modals.keys.none { it in popovers }) { "Duplicate overlay ID" }
        var overlay = false
        val names=mutableSetOf<String>()
        fun node(v:Any?,path:String,depth:Int,viewportHeight:Int?=null,inFlow:Boolean=false,parent:Transitions=Transitions()):Node {
            val original = v.document(path)
            val nodeId = original["id"] as? String ?: error("$path: missing id")
            val patch = patches[nodeId]
            val fields = if (patch == null) original else {
                require(unmatched.remove(nodeId)) { "$layoutId: ambiguous override for $nodeId" }
                val updated = original + patch
                if (original is TypedNode) original.rewrite(updated) else updated
            }
            val f=Fields(fields,path)
            with(f) {
                val key=name("id")
                require(names.add(key)) { "$path: duplicate id $key" }
                require(depth<=12 && names.size<=512) { "$path: tree budget exceeded" }
                val kind = str("type")
                val type = Kind.values().firstOrNull { it.name.lowercase() == kind } ?: bad("type")
                check("$common ${keys(type)}")
                val transitions = transitions(parent)
                val direction=str("direction",if(type==Kind.SCROLL) "column" else "row")
                if(direction !in listOf("row","column")) bad("direction")
                val fit=bool("fitContent")
                val column=direction=="column"
                if (fit) {
                    require(inFlow && "h" !in data && "grow" !in data) { "$path: fitContent needs a vertical scroll flow without h or grow" }
                    if (type==Kind.FLEX && !column) bad("direction")
                    if (type==Kind.SCROLL && (!column || "items" !in data ||
                        listOf("smoothTicks","snapToItems","onEnd","scrollbar","resetOn").any { it in data })) bad("fitContent")
                }
                val scrollFlow=type==Kind.SCROLL && column && "items" !in data
                val childViewport=if (scrollFlow) (data["h"] as? Int)?.takeIf { it > 0 } ?: viewportHeight else viewportHeight
                val children=list("children").mapIndexed { i,c -> node(c,"$path.$key[$i]",depth+1,childViewport,scrollFlow || fit,transitions) }
                if (fit && type==Kind.FLEX) require(children.filterNot { it.type==Kind.TOOLTIP }.all { it.h!=null || it.fitContent }) {
                    "$path: fitted column children need h or fitContent"
                }
                val canvas = if (type != Kind.CANVAS) null else {
                    if ("items" !in data) bad("items")
                    CanvasSpec(int("capacity",64,1..160),num("minZoom",.28,.1..1.0),num("maxZoom",2.4,1.0..4.0),
                        if ("focusOn" in data) str("focusOn").takeIf(binding::matches) ?: bad("focusOn") else null,
                        if ("focusAnchor" in data) point("focusAnchor") else Point(.5,.5),
                        if ("onReset" in data) str("onReset").takeIf { it.startsWith("emit:") && id.matches(it.drop(5)) }?.drop(5)
                            ?: bad("onReset") else null)
                }
                val repeat=if ("items" in data) {
                    require(children.isEmpty()) { "$path: cannot mix items and children" }
                    if ("sortType" in data && "sort" !in data) bad("sortType")
                    if ("searchFields" in data && ("filter" !in data || list("searchFields").size !in 1..64 || list("searchFields").distinct().size != list("searchFields").size)) bad("searchFields")
                    val source=str("items").removePrefix("\${").removeSuffix("}")
                    require(source.matches(Regex("[a-zA-Z_][a-zA-Z0-9_.-]{0,63}"))) { "$path: invalid items" }
                    val template=node(data["template"],"$path.template",depth+1,parent=transitions)
                    val parts=template.walk()
                    require(parts.none { it.repeat!=null || it.type in setOf(Kind.INPUT,Kind.CHECKBOX,Kind.SLIDER,Kind.PLAYER,Kind.TOOLTIP) }) { "$path: templates are display and action only" }
                    val rows=int("rows",1,1..32)
                    val height = when {
                        type == Kind.SCROLL && direction == "row" -> {
                            if ("rowHeight" in data) bad("rowHeight")
                            int("itemWidth", 20, 8..480)
                        }
                        type == Kind.SCROLL -> {
                            if ("itemWidth" in data) bad("itemWidth")
                            int("rowHeight", 20, 8..270)
                        }
                        else -> int("rowHeight", 20, 8..270)
                    }
                    val viewportWidth = (data["w"] as? Int)?.takeIf { it > 0 }
                    val viewportHeight = (data["h"] as? Int)?.takeIf { it > 0 }
                    val cells=if (canvas!=null) canvas.capacity else if (type==Kind.GRID) rows*int("columns",1,1..32)
                        else scrollCapacity(column, height, viewportWidth, if (fit) childViewport else viewportHeight)
                    require(cells*parts.size <= (if (canvas == null) 120 else 160)) { "$path: template exceeds viewport budget" }
                    val match = if ("match" !in data) null else {
                        val entry = (data["match"] as? Map<*,*>)?.entries?.singleOrNull() ?: bad("match")
                        val column = (entry.key as? String)?.takeIf(id::matches) ?: bad("match")
                        val token = (entry.value as? String)?.let { binding.matchEntire(it) } ?: bad("match")
                        val key = token.groupValues[1].takeIf(id::matches) ?: bad("match")
                        Match(column,key)
                    }
                    val directionFlag = condition("descending", false)
                    val reverseField = if ('$' in directionFlag) {
                        val key = binding.matchEntire(directionFlag.removePrefix("!"))!!.groupValues[1]
                        if ("sort" !in data || !key.startsWith("field.")) bad("descending")
                        key.removePrefix("field.")
                    } else null
                    RepeatSpec(source,template,rows,height, if("filter" in data) name("filter") else null,
                        if("sort" in data) name("sort") else null,
                        directionFlag == "true" || directionFlag.startsWith("!"),match,reverseField,
                        list("searchFields").map { (it as? String)?.takeIf(columnName::matches) ?: bad("searchFields") }.toSet(),
                        SortType.values().singleOrNull { it.name.lowercase() == str("sortType","auto") } ?: bad("sortType"))
                } else {
                    for (extra in listOf("template","filter","searchFields","match","sort","sortType","descending","rows","rowHeight","itemWidth")) if(extra in data) bad(extra)
                    null
                }
                val scrollSpec=scrollSpec(type,repeat,design)
                val action=if("action" in data) str("action",limit=108) else null
                if (action == "dismiss" && !overlay) bad("action")
                if (action != null && action !in setOf("close","select","back","dismiss")) {
                    val argument = action.substringAfter(':', "")
                    if (action.startsWith("set:")) {
                        val field = argument.substringBefore(':')
                        val value = argument.substringAfter(':',"")
                        if (!validStateValue(state[field],value)) bad("action")
                    } else if (action.startsWith("scroll-to:")) {
                        val parts = argument.split('/')
                        if (parts.size!=2 || !parts.all(id::matches)) bad("action")
                    } else if (!id.matches(argument)) bad("action")
                    when (action.substringBefore(':')) {
                        "toggle" -> if (state[argument] !is Boolean) bad("action")
                        "set" -> Unit
                        "modal" -> if (argument !in modals) bad("action")
                        "popover" -> if (argument !in popovers) bad("action")
                        "resolve" -> if (!overlay) bad("action")
                        "page", "replace", "reset" -> if (argument !in pages) bad("action")
                        "canvas-zoom", "canvas-home", "canvas-fit", "canvas-in", "canvas-out", "canvas-map", "canvas-actual",
                        "next", "prev", "clear", "focus", "retry", "emit", "kether", "scroll-to" -> Unit
                        else -> bad("action")
                    }
                }
                if(type==Kind.BUTTON && action==null) bad("action")
                val replayOn = if ("replayOn" in data) {
                    if ("keyframes" !in data || bool("loop")) bad("replayOn")
                    binding.matchEntire(str("replayOn"))?.groupValues?.get(1) ?: bad("replayOn")
                } else null
                val selectOnEmit = if ("selectOnEmit" in data) {
                    if (action?.startsWith("emit:") != true) bad("selectOnEmit")
                    bool("selectOnEmit")
                } else null
                val actionContext = if ("actionContext" in data) {
                    if (action?.substringBefore(':') !in setOf("emit","kether","modal","popover","resolve")) bad("actionContext")
                    str("actionContext", limit=128).takeIf(binding::matches) ?: bad("actionContext")
                } else null
                val src=when(type) {
                    Kind.ICON -> str("src").takeIf(binding::matches) ?: asset("src")
                    Kind.IMAGE,Kind.NINE -> asset("src")
                    Kind.PLAYER -> if ("chest" in data) str("chest").takeIf { it in setOf("IRON_CHESTPLATE","GOLDEN_CHESTPLATE","NETHERITE_CHESTPLATE","CHAINMAIL_CHESTPLATE") } ?: bad("chest") else null
                    Kind.ITEM -> str("src").takeIf { binding.matches(it) || materialName.matches(it) } ?: bad("src")
                    else -> null
                }
                val min=int("min",0,-1000000..1000000); val max=int("max",100,-1000000..1000000)
                val step=int("step",1,1..2000000); val value=int("value",min,-1000000..1000000)
                if(max<=min || (max-min)%step!=0 || value !in min..max || (value-min)%step!=0) bad("value")
                val advanced = type == Kind.TEXT && (listOf("runs","wrap","maxLines","lineHeight","valign","overflow").any { it in data } ||
                    (data["text"] as? String)?.let { it.length > 96 || '\n' in it } == true)
                val flow = if (!advanced) null else {
                    val runs = parseRuns(data["runs"],"$path.runs")
                    if (runs.isNotEmpty() && "text" in data || bool("translate") || "outline" in data) bad("runs")
                    val vertical = str("valign","center")
                    val overflow = str("overflow","ellipsis")
                    if (vertical !in setOf("top","center","bottom")) bad("valign")
                    if (overflow !in setOf("clip","ellipsis")) bad("overflow")
                    val wrap = bool("wrap")
                    val explicitLines = (runs.sumOf { run -> run.text.count { it == '\n' } } +
                        (data["text"] as? String).orEmpty().count { it == '\n' } + 1).coerceAtMost(24)
                    TextFlow(wrap,int("maxLines",if (wrap) maxOf(8,explicitLines) else explicitLines,1..24),int("lineHeight",11,9..40),
                        vertical,overflow=="ellipsis",runs)
                }
                val text = if (advanced) plainText(data["text"] ?: "",path) else str("text","",if(type==Kind.INPUT) 50 else 96)
                if(type in listOf(Kind.TEXT,Kind.BUTTON,Kind.TOOLTIP) && text.isBlank() && flow?.runs.isNullOrEmpty()) bad("text")
                val variants = Variant.parse(data["variants"],"$path.variants")
                if (variants.any { it.text != null } && (type !in setOf(Kind.BUTTON,Kind.TEXT,Kind.CHECKBOX) ||
                    !flow?.runs.isNullOrEmpty())) bad("variants")
                val hint = Hint.parse(data["hint"],"$path.hint")
                if (hint?.compareItem != null && "tooltipItem" !in data) bad("hint.compareItem")
                if (hint != null && "tooltip" !in data && "tooltipItem" !in data &&
                    hint.title.isNullOrBlank() && hint.lines.isEmpty()) bad("hint")
                val align = str("align", "center")
                if (align !in listOf("left", "center", "right")) bad("align")
                val surface = str("surface", if (type == Kind.INPUT || type == Kind.SCROLL) "inset" else "raised")
                if (surface !in listOf("raised", "inset", "flat")) bad("surface")
                val boundColor = (data["color"] as? String)?.takeIf(binding::matches)
                return Node(
                    flow = flow, hint = hint, variants = variants,
                    visibleIf = data["visibleIf"]?.let { Predicate.parse(it,"$path.visibleIf") },
                    enabledIf = data["enabledIf"]?.let { Predicate.parse(it,"$path.enabledIf") },
                    sounds = SoundCue.parse(data["sounds"],"$path.sounds"),
                    propRules = (data as? TypedNode)?.rules.orEmpty(),
                    id = key, type = type, children = children, align = align, bold = bool("bold"), surface = surface,
                    x = int("x", 0), y = int("y", 0),
                    w = if (ratio("w")!=null) null else int("w", 0, 1..2048).takeIf { it > 0 },
                    h = if (ratio("h")!=null) null else int("h", 0, 1..2048).takeIf { it > 0 },
                    anchor = point("anchor"), pivot = point("pivot"), z = int("z", 0),
                    clip = bool("clip"), gap = int("gap", 0, 0..480), padding = int("padding", 0, 0..240),
                    column = direction == "column", columns = int("columns", 1, 1..32),
                    grow = num("grow", 0.0, 0.0..100.0), text = text,
                    font = if ("font" in data) asset("font") else defaultFont,
                    size = num("size", 1.0, 0.5..4.0), colorBinding = boundColor, color = if (boundColor == null) rgb("color") else null, outline = rgb("outline"), background = rgb("background"),
                    appearance = if (type==Kind.PLAYER) appearance() else null,
                    src = src, tooltip = if ("tooltip" in data) str("tooltip") else null,
                    tooltipItem = if ("tooltipItem" in data) str("tooltipItem").takeIf(binding::matches) ?: bad("tooltipItem") else null,
                    target = if (type == Kind.TOOLTIP) name("target") else null,
                    action = action, actionContext = actionContext, behavior = scripts.behavior(data,type,action,path), placeholder = str("placeholder", ""),
                    min = min, max = max, step = step, value = value,
                    checked = bool("checked"), motion = motion("keyframes"), replayOn = replayOn, repeat = repeat,
                    visibleWhen = condition("visible"), enabledWhen = condition("enabled"),
                    hover = motion("hover"), press = motion("press"), loop = bool("loop"),
                    widthRatio = ratio("w"), heightRatio = ratio("h"), styles = styles(),
                    meter = data["meter"]?.let { v ->
                        if (v is Number) v.toString() else str("meter").takeIf(binding::matches) ?: bad("meter")
                    },
                    translate = bool("translate"),
                    blockInput = bool("blockInput"), canvas = canvas, scrollSpec = scrollSpec, selectOnEmit = selectOnEmit, fitContent = fit, transitions = transitions
                )
            }
        }
        val trees=pages.entries.associate { (key,tree) -> key as String to node(design.expand(tree,"pages.$key"),"pages.$key",1) }
        val initial=root.name("initial")
        if(initial !in trees) root.bad("initial")
        val fullscreen = root.bool("fullscreen")
        if (fullscreen && "scale" in raw) root.bad("scale")
        val scale = if (fullscreen) FULLSCREEN_SCALE else root.num("scale",1.0,0.5..1.3)
        val base=TreeScreen(trees, initial, root.motion("transition"), scale,
            root.num("sensitivity",5.0,1.0..16.0), root.int("localSensitivity",10,7..16),
            defaults, root.motion("exit"), scripts, design.accent, root.bool("requiresPack") || fullscreen, fullscreen,
            PageDeclaration.parse(raw["sources"],trees),
            layoutId = layoutId, stateDefaults = state, sounds = SoundCue.parse(raw["sounds"],"sounds"),
            clientInterpolation = "clientInterpolation" !in raw || root.bool("clientInterpolation"))
        overlay = true
        val specs = linkedMapOf<String, OverlaySpec>()
        fun parseOverlays(entries: Map<*, *>, kind: LensOverlayKind) {
            for ((key, definition) in entries) {
                val name = key as String
                val path = "${kind.name.lowercase()}s.$name"
                val f = Fields(definition as? Map<*, *> ?: root.bad(path), path)
                val popover = kind == LensOverlayKind.POPOVER
                f.check("content dismissOnOutside enter leave onConfirm " +
                    if (popover) "anchor placement offset" else "backdrop")
                names.clear()
                val content = node(design.expand(f.data["content"], "$path.content"), "$path.content", 1)
                require(content.w in 1..480 && content.h in 1..270 && content.type.container &&
                    content.anchor == Point() && content.pivot == Point() && content.x == 0 && content.y == 0 &&
                    content.visibleIf == null && content.visibleWhen == "true") { "$path: use a fixed-size container; position it via the overlay" }
                val color = f.str("backdrop", if (popover) "#00000000" else "#88000000")
                if (!color.matches(Regex("#[0-9a-fA-F]{8}"))) f.bad("backdrop")
                val position = f.str("placement", "bottom-start")
                val placement = LensPlacement.values().singleOrNull { it.name.lowercase().replace('_','-') == position }
                    ?: f.bad("placement")
                val offset = if ("offset" in f.data) f.list("offset") else listOf(0, 4)
                if (offset.size != 2 || offset[0] !is Int || offset[1] !is Int ||
                    offset[0] as Int !in -480..480 || offset[1] as Int !in -270..270) f.bad("offset")
                val confirm = if ("onConfirm" in f.data) f.str("onConfirm") else null
                if (confirm != null && (!confirm.startsWith("emit:") || !id.matches(confirm.drop(5)))) f.bad("onConfirm")
                val enter = if ("enter" in f.data) f.motion("enter") else OverlaySpec.enter()
                val leave = if ("leave" in f.data) f.motion("leave") else OverlaySpec.leave()
                val child = base.copy(pages = mapOf(name to content), initial = name, transition = enter,
                    exit = leave, sources = emptyMap(), fullscreen = false)
                validate(child)
                specs[name] = OverlaySpec(name, kind, child, if ("dismissOnOutside" in f.data) f.bool("dismissOnOutside") else popover,
                    color.drop(1).toLong(16).toInt(), if ("anchor" in f.data) f.name("anchor") else null,
                    placement, offset[0] as Int, offset[1] as Int, confirm?.drop(5))
            }
        }
        parseOverlays(modals, LensOverlayKind.MODAL)
        parseOverlays(popovers, LensOverlayKind.POPOVER)
        val limit = root.int("overlayLimit",3,1..3)
        val screen = if (specs.isEmpty() && limit == 3) base else base.copy(overlays = specs, overlayLimit = limit)
        for (tree in trees.values + specs.values.map { it.root }) {
            val nodes = tree.walk()
            for (trigger in nodes) {
                val action = trigger.action ?: continue
                if (!action.startsWith("popover:")) continue
                val anchor = specs.getValue(action.substringAfter(':')).anchor ?: continue
                require(nodes.any { it.id == anchor && it.type != Kind.TOOLTIP }) {
                    "${trigger.id}: invalid popover anchor $anchor"
                }
            }
        }
        require(unmatched.isEmpty()) { "$layoutId: unknown override targets $unmatched" }
        validate(screen)
        return screen
    }

    private fun validate(screen: TreeScreen) {
        for((page,tree) in screen.pages) {
            val nodes=tree.walk()
            for (key in screen.bindingIndexes.getValue(page).stateKeys) {
                require(key in screen.stateDefaults) { "$page: undeclared state $key" }
            }
            require(tree.type.container && nodes.size<=128 && nodes.count { it.type==Kind.PLAYER }<=4 &&
                nodes.sumOf { it.displayCost }<=200) { "$page: container root and page budget required" }
            val byId=nodes.associateBy { it.id }
            for (n in nodes) {
                val action=n.action.orEmpty()
                val target=byId[action.substringAfter(':')]
                if (action.startsWith("canvas-")) require(target?.type == Kind.CANVAS) { "${n.id}: invalid canvas target" }
                when (action.substringBefore(':')) {
                    "next", "prev" -> require(target?.type == Kind.SCROLL && !target.fitContent || (target?.repeat!=null && target.type==Kind.GRID)) { "${n.id}: invalid grid or scroll action" }
                    "scroll-to" -> {
                        val scroll = byId[action.substringAfter(':').substringBefore('/')]
                        val child = action.substringAfter('/')
                        require(scroll?.type==Kind.SCROLL && scroll.repeat==null && scroll.flowChildren.any { it.id==child }) {
                            "${n.id}: scroll-to requires a direct child of a static scroll"
                        }
                    }
                    "focus", "clear" -> require(target?.type==Kind.INPUT) { "${n.id}: invalid input action" }
                }
                n.repeat?.reverseField?.let { field ->
                    require(byId[field]?.type == Kind.CHECKBOX) { "${n.id}: descending must reference a checkbox on this page" }
                }
                n.repeat?.filter?.let { require(byId[it]?.type==Kind.INPUT) { "${n.id}: filter must reference an input" } }
            }
            val targets=nodes.filter { it.type!=Kind.TOOLTIP }.map { it.id }.toSet()
            val tips=nodes.mapNotNull { it.target }
            require(tips.all { it in targets } && tips.distinct().size==tips.size) { "$page: invalid tooltip target" }
            fun guardScale(n: Node, parent: Double) {
                val zoom = listOf(n.motion,n.hover,n.press).fold(parent) { acc, m -> acc * maxOf(1.0,m.frames.maxOfOrNull { it.scale } ?: 1.0) }
                require(zoom <= 4.0) { "${n.id}: cumulative scale exceeds 4" }
                n.repeat?.template?.let { guardScale(it,zoom * (n.canvas?.maxZoom ?: 1.0)) }
                n.children.forEach { guardScale(it,zoom) }
            }
            guardScale(tree,1.0)
            Layout(screen,page,600,emptyMap(),validating=true)
        }
    }
}
