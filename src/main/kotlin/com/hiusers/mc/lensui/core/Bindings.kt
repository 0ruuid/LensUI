package com.hiusers.mc.lensui.core

internal typealias Row = Map<String, String>
internal val binding = Regex("""\$\{([a-zA-Z0-9_.-]+)}""")
private val identifier = Regex("[a-zA-Z_][a-zA-Z0-9_.-]{0,63}")
private val rowKey = Regex("[a-zA-Z0-9_-]{1,64}")

/** Take a snapshot of data at the API boundary. There is deliberately no expression evaluator. */
internal class Dataset private constructor(val fields: Row, val lists: Map<String,List<Row>>) {
    companion object {
        fun read(source: Map<*,*>, snapshot: (Any) -> Visual? = { null }): Dataset {
            val objects = linkedMapOf<String,Visual>()
            val fields = VisualRow(objects)
            val lists = linkedMapOf<String,List<Row>>()
            fun key(v: Any?) = (v as? String)?.takeIf(identifier::matches) ?: error("Invalid data key: $v")
            fun scalar(k: String, v: Any?, target: MutableMap<String,Visual>): String {
                if (v != null && v !is Number && v !is Boolean && v !is String) {
                    val visual = snapshot(v) ?: error("$k: unsupported data type")
                    target[k] = visual
                    return visual.label
                }
                require(v is Number || v is Boolean || v is String) { "Data must contain scalar values" }
                return v.toString().also { s -> require(s.length <= 1024 && s.none { it.isISOControl() || it=='§' }) { "Invalid data value" } }
            }
            for ((k,value) in source) {
                val name=key(k)
                if (value !is List<*>) { fields[name]=scalar(name,value,objects); continue }
                require(value.size<=10000) { "$name: maximum 10000 rows" }
                val seen=hashSetOf<String>()
                lists[name]=value.mapIndexed { index,item ->
                    require(item is Map<*,*> && item.size<=64) { "$name[$index]: expected row map" }
                    val visuals = mutableMapOf<String,Visual>()
                    val row = linkedMapOf<String,String>()
                    for ((field, cell) in item) {
                        val column = key(field)
                        row[column] = scalar(column, cell, visuals)
                    }
                    require("id" !in visuals) { "$name[$index]: id must be a scalar" }
                    val id=row["id"]
                    require(id!=null && rowKey.matches(id) && seen.add(id)) { "$name[$index]: missing, invalid or duplicate id" }
                    if (visuals.isEmpty()) row else VisualRow(visuals).apply { putAll(row) }
                }
            }
            return Dataset(fields,lists)
        }
    }
    fun withOrigin(origin: Row): Dataset {
        if (origin.isEmpty()) return this
        val row = VisualRow(origin.visuals().mapKeys { "row." + it.key })
        origin.forEach { (key,value) -> row["row.$key"] = value }
        return merge(Dataset(row, emptyMap()))
    }
    fun withRows(name: String, rows: List<Row>) = Dataset(fields,lists + (name to rows))
    fun merge(patch: Dataset): Dataset {
        val snapshots = (fields.visuals() - patch.fields.keys - patch.lists.keys) + patch.fields.visuals()
        val merged = VisualRow(snapshots).apply { putAll(fields); keys.removeAll(patch.lists.keys); putAll(patch.fields) }
        return Dataset(merged, (lists - patch.fields.keys) + patch.lists)
    }
}

internal data class Match(val column: String, val dataKey: String)
internal data class RepeatSpec(val source: String, val template: Node, val rows: Int, val rowHeight: Int,
                               val filter: String?, val sort: String?, val descending: Boolean, val match: Match?,
                               val reverseField: String?, val searchFields: Set<String> = emptySet(),
                               val sortType: SortType = SortType.AUTO)
internal data class Window(val rows: List<Row>, val offset: Int, val pages: Int, val index: Int, val totalRows: Int)

internal class Bindings(val screen: TreeScreen, private val user: String = "", data: Dataset = screen.defaults,
                        private val placeholder: (String) -> String = { "" }) {
    var dataset = data; private set
    fun child(child: TreeScreen, data: Dataset, row: Row): Bindings {
        // No shared mutable RowStore or implicit access to the parent's large lists.
        return Bindings(child, user, child.defaults.withOrigin(row).merge(data), placeholder)
    }
    val state = screen.stateDefaults.mapValues { it.value.toString() }.toMutableMap()
    val values = mutableMapOf<String,String>()
    val pages = mutableMapOf<String,Int>()
    val choices = mutableMapOf<String,String>()
    val remote = mutableSetOf<String>()
    val pageStatuses=mutableMapOf<String,com.hiusers.mc.lensui.LensPageStatus>()
    val remoteEdges = mutableMapOf<String,Pair<Boolean,Boolean>>()
    var turnRemote: ((String, Int) -> Boolean)? = null
    private val stores = mutableMapOf<String,RowStore>()
    private val versions = mutableMapOf<String,Long>()
    private val filters = mutableMapOf<String,Pair<RowQuery,RowStore.View>>()
    private val picked = mutableMapOf<String,Row>()
    fun revision(name: String) = versions[name] ?: 0L
    fun store(name: String) = stores.getOrPut(name) { RowStore(dataset.lists[name].orEmpty()) }
    fun row(component: String, id: String?) = screen.repeaters[current]?.firstOrNull {
        it.id == component.substringBefore('/')
    }?.repeat?.let { spec -> id?.let { store(spec.source).get(it) } } ?: selected.takeIf { it["id"] == id }.orEmpty()
    var changedRows = 0L; private set
    fun stats() = "prop_fallbacks=$propFallbacks rows_changed=$changedRows sorts=${stores.values.sumOf { it.sorts }} filters=${stores.values.sumOf { it.scans }}"

    private val slots = mutableMapOf<String,String>()
    private val previews = mutableMapOf<String,Visual>()
    val status = mutableMapOf<String,String>()
    private val placeholders = mutableMapOf<String,String>()
    private val scrollResets = mutableSetOf<String>()
    private val scrollRearms = mutableSetOf<String>()
    var editing: String? = null
    private var current = screen.initial
    private var selected: Row = emptyMap()
    val selectedId get() = selected["id"]
    val selectedKey get() = choices[current]
    init {
        for (n in screen.nodes) when (n.type) {
            Kind.INPUT -> values[n.id] = n.text
            Kind.SLIDER -> values[n.id] = n.value.toString()
            Kind.CHECKBOX -> values[n.id] = n.checked.toString()
            else -> Unit
        }
    }
    /** The page index already excluded list sources, match keys and scroll reset keys. */
    fun mergeFields(patch: Dataset) {
        dataset = dataset.merge(patch)
    }

    fun update(patch: Dataset): Set<String> {
        val previous = dataset
        dataset = dataset.merge(patch)
        for (name in patch.lists.keys + patch.fields.keys.intersect(previous.lists.keys)) {
            stores.remove(name)
            versions[name] = revision(name)+1
        }
        val changed = mutableSetOf<String>()
        for (node in screen.scrollContexts) {
            val key = node.scrollSpec.resetOn
            if (previous.fields[key] != dataset.fields[key]) {
                changed += node.id
                scrollResets += node.id
            }
        }
        for ((page, nodes) in screen.repeaters) for (node in nodes) {
            val spec = requireNotNull(node.repeat)
            val key = spec.match?.dataKey
            val changedGroup = key != null && previous.fields[key] != dataset.fields[key]
            if (!changedGroup && spec.source !in patch.lists && spec.source !in patch.fields) continue
            changed.add(node.id)
            if (changedGroup || previous.lists[spec.source] == null) scrollResets += node.id
            val nextIds = dataset.lists[spec.source].orEmpty().asSequence().mapNotNull { it["id"] }.toHashSet()
            previous.lists[spec.source]?.let { oldRows ->
                val oldIds = oldRows.asSequence().mapNotNull { it["id"] }.toSet()
                when {
                    oldIds.isNotEmpty() && oldIds.none { it in nextIds } -> scrollResets += node.id
                    oldIds.isEmpty() && nextIds.isNotEmpty() -> scrollResets += node.id
                    oldIds != nextIds -> scrollRearms += node.id
                }
            }
            pages.remove(node.id); filters.remove(node.id)
            // Never keep a selection (or an old price) when the group or selected row changes.
            val choice = choices[page] ?: continue
            if (!choice.startsWith(node.id + "/")) continue
            val rowId = choice.substringAfter('/').substringBefore('/')
            fun find(data: Dataset) = data.lists[spec.source]?.firstOrNull { it["id"] == rowId }
            val old = find(previous); val next = find(dataset)
            if (changedGroup || old != next || old?.visuals() != next?.visuals()) choices.remove(page)
        }
        return changed
    }

    /** Regions whose logical context changed and must not restore an old scroll anchor. */
    fun takeScrollResets(): Set<String> = scrollResets.toSet().also { scrollResets.clear() }
    fun takeScrollRearms(): Set<String> = scrollRearms.toSet().also { scrollRearms.clear() }
    fun refresh(key: String? = null) {
        if(key==null) { filters.clear(); placeholders.clear(); return }
        placeholders.remove(key.removePrefix("papi.").let { "papi.$it" })
        for(n in screen.nodes) if(n.id==key || n.repeat?.source==key) {
            filters.remove(n.id)
        }
    }
    fun invalidate(list: String) { pages.remove(list); choices.remove(current) }

    fun rows(n: Node): RowStore.View {
        val r = requireNotNull(n.repeat)
        val rows = store(r.source)
        if (r.source in remote) return rows.all
        val query = RowQuery(values[r.filter].orEmpty().trim().lowercase(), dataset.fields[r.match?.dataKey].orEmpty(),
            r.descending xor (r.reverseField != null && values[r.reverseField].toBoolean()))
        val cached = filters[n.id]
        if (cached?.first == query) return cached.second
        return rows.view(r,query).also { filters[n.id] = query to it }
    }

    private fun needsQuery(n: Node, delta: RowChange): Boolean {
        val spec=n.repeat ?: return false
        if (delta.structural || n.type==Kind.CANVAS) return true
        if (spec.source in remote) return false
        val search=!filters[n.id]?.first?.needle.isNullOrEmpty()
        return spec.sort in delta.fields || spec.match?.column in delta.fields ||
            search && (spec.searchFields.isEmpty() || spec.searchFields.any { it in delta.fields })
    }

    // Preflight against the final replacement snapshot without touching live rows.
    fun validateReplacement(patch: Dataset, edits: List<RowEdit>) {
        for ((name,ops) in edits.groupBy { it.source }) {
            require(name !in patch.fields)
            val target = patch.lists[name]?.let(::RowStore) ?: store(name)
            target.plan(ops)
        }
    }

    var contentOnly = false; private set
    fun edit(edits: List<RowEdit>, visible: Set<String>): Set<String> {
        contentOnly = true
        val plans = edits.groupBy { it.source }.mapValues { (name,ops) ->
            require(name !in dataset.fields) { "$name is not a list" }
            store(name).plan(ops)
        }
        val dirty = mutableSetOf<String>()
        for ((name,apply) in plans) {
            val delta = apply()
            if (delta.ids.isEmpty()) continue
            changedRows += delta.ids.size
            versions[name] = revision(name)+1
            dataset = dataset.withRows(name,store(name).all)
            for ((page, nodes) in screen.repeaters) for (n in nodes) {
                val spec = n.repeat ?: continue
                if (spec.source != name) continue
                val queryChanged = needsQuery(n,delta)
                if (queryChanged) filters.remove(n.id)
                if (delta.structural) scrollRearms += n.id
                val choice = choices[page]?.takeIf { it.startsWith(n.id+"/") }
                val selectedChanged = choice?.substringAfter('/')?.substringBefore('/') in delta.ids
                val previewChanged = n.id in screen.bindingIndexes.getValue(page).previews && !queryChanged && window(n).rows.firstOrNull()?.get("id") in delta.ids
                if (queryChanged || selectedChanged || previewChanged) contentOnly=false
                if (selectedChanged && (queryChanged || store(name).get(choice!!.substringAfter('/').substringBefore('/')) == null))
                    choices.remove(page)
                if (queryChanged || selectedChanged || previewChanged || delta.ids.any { "${n.id}/$it" in visible })
                    dirty += n.id
            }
        }
        return dirty
    }

    fun window(n: Node): Window {
        val r = requireNotNull(n.repeat)
        val results = rows(n)
        val count = if (n.type==Kind.GRID) n.columns*r.rows else maxOf(1,results.size)
        val total = maxOf(1,(results.size+count-1)/count)
        val index = (pages[n.id] ?: 0).coerceIn(0,total-1)
        val offset = index*count
        return Window(results.subList(offset,minOf(offset+count,results.size)),offset,total,index,results.size)
    }
    fun prepare(page: String, offsets: Map<String, Int> = emptyMap()) {
        current=page; slots.clear(); previews.clear(); picked.clear(); selected=emptyMap()
        for (n in screen.repeaters.getValue(page)) {
            val w=window(n)
            val prefix=n.id+"."
            slots[prefix+"count"]=w.totalRows.toString()
            slots[prefix+"page"]=(w.index+1).toString(); slots[prefix+"pages"]=w.pages.toString()
            slots[prefix+"prev"]=(w.index>0).toString(); slots[prefix+"next"]=(w.index+1<w.pages).toString()
            if (n.type == Kind.SCROLL && !n.fitContent) {
                val pitch = n.repeat!!.rowHeight + n.gap
                val local = ((offsets[n.id] ?: 0).toLong() + n.gap) / pitch
                val first = if (w.totalRows == 0) 0L else (pageStatuses[n.id]?.offset ?: 0L) +
                    local.coerceIn(0L,w.totalRows-1L) + 1L
                slots[prefix+"firstVisible"] = first.toString()
            }
            if (n.type==Kind.GRID) pageStatuses[n.id]?.let { status ->
                val capacity = n.columns*n.repeat!!.rows
                slots[prefix+"page"] = (status.offset/capacity + w.index + 1).toString()
                slots[prefix+"pages"] = status.totalCount?.let { ((it-1).coerceAtLeast(0)/capacity+1).toString() }.orEmpty()
                slots[prefix+"count"] = status.totalCount?.toString().orEmpty()
            }
            remoteEdges[n.id]?.let { (previous,next) ->
                slots[prefix+"prev"] = (previous || w.index>0).toString()
                slots[prefix+"next"] = (next || w.index+1<w.pages).toString()
            }
            slots[prefix+"empty"]=w.rows.isEmpty().toString()
            val key=selectedKey.orEmpty()
            val own=key.startsWith(n.id+"/")
            if (own) {
                val id=key.substringAfter('/').substringBefore('/')
                selected = if(n.type==Kind.SCROLL) {
                    rows(n).find(id).orEmpty()
                } else w.rows.firstOrNull { it["id"] == id }.orEmpty()
                if (selected.isEmpty()) choices.remove(current)
            }
            val preview=if(own && selected.isNotEmpty()) selected else w.rows.firstOrNull()
            preview?.visuals()?.forEach { (field,visual) -> previews[prefix+"preview."+field]=visual }
            preview?.forEach { (field,value) -> slots[prefix+"preview."+field]=value }
        }
    }
    /** Only plain values are exposed. Names cannot overwrite built-in script variables. */
    fun variables(node: Node?, event: String): Map<String, Any> = buildMap {
        val row = if (node?.itemId==null) selected else {
            val owner = screen.repeaters.getValue(current).find { it.id==node.id.substringBefore('/') }
            if (owner==null) emptyMap() else {
                val rows=window(owner).rows
                if(owner.type==Kind.GRID) rows.firstOrNull { it["id"]==node.itemId }.orEmpty()
                else this@Bindings.rows(owner).find(node.itemId).orEmpty()
            }
        }
        put("event",event); put("page",current); put("component",node?.id.orEmpty())
        put("itemId",row["id"].orEmpty()); put("selectedId",selectedId.orEmpty())
        put("value",this@Bindings.values[node?.id].orEmpty()); put("viewer",user)
        dataset.fields.forEach { (k,v) -> put("data_$k",v) }
        state.forEach { (k,v) -> put("state_$k",v) }
        status.forEach { (k,v) -> if (!k.startsWith("@")) put("ui_${k.replace('.','_')}",v) }
        this@Bindings.values.forEach { (k,v) -> put("field_$k",v) }
        row.forEach { (k,v) -> put("item_$k",v) }
        selected.forEach { (k,v) -> put("selected_$k",v) }
    }
    // Resolve by stable row ID against the latest list; never carry a stale object to another page.
    private fun pickedRow(key: String): Row {
        val page = key.removePrefix("picked.").substringBefore('.')
        if (page == current) return selected
        return picked.getOrPut(page) {
            val choice = choices[page] ?: return@getOrPut emptyMap()
            val owner = screen.repeaters[page]?.firstOrNull { choice.startsWith(it.id+"/") } ?: return@getOrPut emptyMap()
            val id = choice.substringAfter('/').substringBefore('/')
            store(owner.repeat!!.source).get(id).orEmpty()
        }
    }
    private fun value(key: String, row: Row): String = when {
        key.startsWith("action.") && (key.endsWith(".rowBusy") || key.endsWith(".rowFailed")) -> {
            val action = key.removePrefix("action.").substringBeforeLast('.')
            row["id"]?.let { status[ActionJobs.rowKey(current, it, action) + key.substringAfterLast('.')] } ?: "false"
        }
        key == "page.busy" -> status["@page/$current/busy"] ?: "false"
        key == "player" -> user
        key == "viewport.layout" -> screen.layoutId
        key.startsWith("state.") -> state[key.drop(6)].orEmpty()
        key == "selected" -> selectedKey?.let { "true" } ?: "false"
        key.startsWith("choice.") -> {
            val path=key.substringAfter('.')
            val choice=choices[path.substringBefore('.')]
            if('.' in path) (choice==path.substringAfter('.')).toString() else choice.orEmpty()
        }
        key.startsWith("active.") -> (selectedKey==key.substringAfter('.')).toString()
        key.startsWith("picked.") -> pickedRow(key)[key.substringAfter('.').substringAfter('.')].orEmpty()
        key.startsWith("selected.") -> selected[key.substringAfter('.')].orEmpty()
        key.startsWith("item.") -> row[key.substringAfter('.')].orEmpty()
        key.startsWith("input.") && key.endsWith(".editing") ->
            (editing == key.removePrefix("input.").removeSuffix(".editing")).toString()
        key.startsWith("input.") && key.endsWith(".active") -> {
            val id = key.removePrefix("input.").removeSuffix(".active")
            (id in screen.inputs && (editing == id || !values[id].isNullOrEmpty())).toString()
        }
        key.startsWith("field.") -> values[key.substringAfter('.')].orEmpty()
        key.startsWith("papi.") -> placeholders.getOrPut(key) { placeholder(key.substringAfter('.')).take(256) }
        else -> status[key] ?: slots[key] ?: dataset.fields[key].orEmpty()
    }
    var propFallbacks = 0L
        private set

    fun expand(text: String, row: Row = emptyMap(), source: Node? = null): String = if ('$' !in text) text else
        binding.replace(text) {
            val key = it.groupValues[1]
            val actual = value(key,row)
            val rule = source?.propRules?.get(key)
            if (rule == null || rule.valid(actual)) actual else {
                propFallbacks++
                rule.safeValue()
            }
        }.take(256)

    private fun matches(rule: Predicate?, n: Node, row: Row): Boolean {
        if (rule == null) return true
        var valid = true
        val result = rule.test { token ->
            val match = binding.matchEntire(token)
            if (match == null) token else {
                val key = match.groupValues[1]
                val actual = value(key,row)
                if (n.propRules[key]?.valid(actual) == false) { propFallbacks++; valid = false }
                actual
            }
        }
        return valid && result
    }
    fun visible(n: Node, row: Row) = condition(n.visibleWhen,row,n) && matches(n.visibleIf,n,row)
    fun condition(expression: String, row: Row, source: Node? = null): Boolean {
        val inverted=expression.startsWith('!')
        val token = expression.removePrefix("!")
        if (source != null && source.propRules.isNotEmpty()) {
            val key = binding.matchEntire(token)?.groupValues?.get(1)
            val rule = key?.let(source.propRules::get)
            if (key != null && rule != null) {
                val actual = value(key,row)
                // Negation must not turn invalid input into permission to click.
                if (!rule.valid(actual)) {
                    propFallbacks++
                    return false
                }
                if (rule.type == "boolean") return inverted xor (actual == "true")
            }
        }
        val test=expand(token,row,source)
        if (expression.removePrefix("!").startsWith("\${field.") && screen.inputs.contains(expression.substringAfter("field.").dropLast(1))) {
            return inverted xor test.isNotEmpty()
        }
        return inverted xor (test.isNotBlank() && !test.equals("false",true) && test!="0")
    }
    private fun visual(expr: String?, row: Row): Visual? {
        val key = expr?.let { binding.matchEntire(it)?.groupValues?.get(1) } ?: return null
        return when {
            key.startsWith("item.") -> row.visuals()[key.drop(5)]
            key.startsWith("picked.") -> pickedRow(key).visuals()[key.substringAfter('.').substringAfter('.')]
            key.startsWith("selected.") -> selected.visuals()[key.drop(9)]
            key in slots -> previews[key]
            else -> dataset.fields.visuals()[key]
        }
    }
    fun color(n: Node, row: Row = emptyMap()): Int? {
        val binding = n.colorBinding ?: return n.color
        val hex = expand(binding,row,n).removePrefix("#")
        return if (hex.length == 6 && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })
            hex.toInt(16) else n.color
    }

    fun resolve(n: Node, row: Row, prefix: String): Node {
        if (prefix.isEmpty() && !n.bound) return n
        val variant = n.variants.firstOrNull { matches(it.condition,n,row) }
        fun bind(text: String) = if ('$' in text) expand(text,row,n) else text
        fun runs(input: List<TextRun>) = input.map { it.copy(text=bind(it.text)) }
        return n.copy(id=prefix+n.id, text=bind(variant?.text ?: n.text), tooltip=n.tooltip?.let(::bind),
            flow=n.flow?.let { it.copy(runs=runs(it.runs)) },
            hint=n.hint?.let { it.copy(title=it.title?.let(::bind), lines=runs(it.lines),
                compareTitle=bind(it.compareTitle), comparison=visual(it.compareItem,row),
                material=n.tooltipItem?.let(::bind),compareMaterial=it.compareItem?.let(::bind)) },
            color=variant?.color ?: color(n,row), background=variant?.background ?: n.background,
            tooltipVisual=visual(n.tooltip,row), tooltipStack=visual(n.tooltipItem,row),
            visual=if (n.type == Kind.ITEM) visual(n.src,row) else null,
            appearance=n.appearance?.let { a ->
                a.copy(skin=a.skin?.let { expand(it,row,n) }, profile=visual(a.skin,row),
                    equipment=a.equipment.mapValues { expand(it.value,row,n) },
                    stacks=buildMap { for ((k,v) in a.equipment) visual(v,row)?.let { put(k,it) } })
            },
            actionContext=n.actionContext?.let { expand(it,row,n) },
            src=n.src?.let { expand(it,row,n) }, placeholder=expand(n.placeholder,row,n),
            enabled=condition(n.enabledWhen,row,n) && matches(n.enabledIf,n,row), itemId=row["id"],
            value=n.meter?.let { expand(it,row,n).toDoubleOrNull()?.takeIf(Double::isFinite)?.let(n::snap) } ?: n.value)
    }
}
