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
    fun merge(patch: Dataset): Dataset {
        val snapshots = (fields.visuals() - patch.fields.keys - patch.lists.keys) + patch.fields.visuals()
        val merged = VisualRow(snapshots).apply { putAll(fields); keys.removeAll(patch.lists.keys); putAll(patch.fields) }
        return Dataset(merged, (lists - patch.fields.keys) + patch.lists)
    }
}

internal data class Match(val column: String, val dataKey: String)
internal data class RepeatSpec(val source: String, val template: Node, val rows: Int, val rowHeight: Int,
                               val filter: String?, val sort: String?, val descending: Boolean, val match: Match?,
                               val reverseField: String?)
internal data class Window(val rows: List<Row>, val offset: Int, val pages: Int, val index: Int, val totalRows: Int)

internal class Bindings(val screen: TreeScreen, private val user: String = "", data: Dataset = screen.defaults,
                        private val placeholder: (String) -> String = { "" }) {
    var dataset = data; private set
    val values = mutableMapOf<String,String>()
    val pages = mutableMapOf<String,Int>()
    val choices = mutableMapOf<String,String>()
    private data class Query(val needle: String, val exact: String, val descending: Boolean)
    private val filters = mutableMapOf<String,Pair<Query,List<Row>>>()
    private val picked = mutableMapOf<String,Row>()
    private val byId=mutableMapOf<String,Map<String,Row>>()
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
    fun update(patch: Dataset): Set<String> {
        val previous = dataset
        dataset = dataset.merge(patch)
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
            pages.remove(node.id); filters.remove(node.id); byId.remove(node.id)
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
        if(key==null) { filters.clear(); byId.clear(); placeholders.clear(); return }
        placeholders.remove(key.removePrefix("papi.").let { "papi.$it" })
        for(n in screen.nodes) if(n.id==key || n.repeat?.source==key) {
            filters.remove(n.id); byId.remove(n.id)
        }
    }
    fun invalidate(list: String) { pages.remove(list); choices.remove(current) }

    /** Return the complete filtered/sorted list, not only the current virtual window. */
    fun rows(n: Node): List<Row> {
        val r = requireNotNull(n.repeat)
        val needle = values[r.filter].orEmpty().trim().lowercase()
        val query = Query(needle, dataset.fields[r.match?.dataKey].orEmpty(),
            r.descending xor (r.reverseField != null && values[r.reverseField].toBoolean()))
        val cached = filters[n.id]
        if (cached?.first == query) return cached.second
        val all = dataset.lists[r.source].orEmpty()
        val matching = if (needle.isEmpty() && query.exact.isEmpty()) all else all.filter { row ->
            (query.exact.isEmpty() || row[r.match?.column] == query.exact) &&
                (needle.isEmpty() || row.values.any { it.contains(needle,true) })
        }
        val order = r.sort?.let { key ->
            val cmp=compareBy<Row> { it[key]?.toDoubleOrNull() }.thenBy { it[key].orEmpty() }
            matching.sortedWith(if (query.descending) cmp.reversed() else cmp)
        } ?: matching
        byId.remove(n.id)
        filters[n.id]=query to order
        return order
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
    fun prepare(page: String) {
        current=page; slots.clear(); previews.clear(); picked.clear(); selected=emptyMap()
        for (n in screen.repeaters.getValue(page)) {
            val w=window(n)
            val prefix=n.id+"."
            slots[prefix+"count"]=w.totalRows.toString()
            slots[prefix+"page"]=(w.index+1).toString(); slots[prefix+"pages"]=w.pages.toString()
            slots[prefix+"prev"]=(w.index>0).toString(); slots[prefix+"next"]=(w.index+1<w.pages).toString()
            slots[prefix+"empty"]=w.rows.isEmpty().toString()
            val key=selectedKey.orEmpty()
            val own=key.startsWith(n.id+"/")
            if (own) {
                val id=key.substringAfter('/').substringBefore('/')
                selected = if(n.type==Kind.SCROLL) {
                    byId.getOrPut(n.id) { w.rows.associateBy { it.getValue("id") } }[id].orEmpty()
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
                else byId.getOrPut(owner.id) { rows.associateBy { it.getValue("id") } }[node.itemId].orEmpty()
            }
        }
        put("event",event); put("page",current); put("component",node?.id.orEmpty())
        put("itemId",row["id"].orEmpty()); put("selectedId",selectedId.orEmpty())
        put("value",this@Bindings.values[node?.id].orEmpty()); put("viewer",user)
        dataset.fields.forEach { (k,v) -> put("data_$k",v) }
        status.forEach { (k,v) -> put("ui_${k.replace('.','_')}",v) }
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
            byId.getOrPut(owner.id) {
                dataset.lists[owner.repeat!!.source].orEmpty().associateBy { it.getValue("id") }
            }[id].orEmpty()
        }
    }
    private fun value(key: String, row: Row): String = when {
        key == "player" -> user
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
    fun expand(text: String, row: Row = emptyMap()): String = if ('$' !in text) text else
        binding.replace(text) { value(it.groupValues[1],row) }.take(256)
    fun condition(expression: String, row: Row): Boolean {
        val inverted=expression.startsWith('!')
        val test=expand(expression.removePrefix("!"),row)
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
    fun resolve(n: Node, row: Row, prefix: String): Node {
        if (prefix.isEmpty() && !n.bound) return n
        return n.copy(id=prefix+n.id, text=expand(n.text,row), tooltip=n.tooltip?.let { expand(it,row) },
            tooltipVisual=visual(n.tooltip,row), tooltipStack=visual(n.tooltipItem,row),
            visual=if (n.type == Kind.ITEM) visual(n.src,row) else null,
            appearance=n.appearance?.let { a ->
                a.copy(skin=a.skin?.let { expand(it,row) }, profile=visual(a.skin,row),
                    equipment=a.equipment.mapValues { expand(it.value,row) },
                    stacks=buildMap { for ((k,v) in a.equipment) visual(v,row)?.let { put(k,it) } })
            },
            actionContext=n.actionContext?.let { expand(it,row) },
            src=n.src?.let { expand(it,row) }, placeholder=expand(n.placeholder,row),
            enabled=condition(n.enabledWhen,row), itemId=row["id"],
            value=n.meter?.let { expand(it,row).toDoubleOrNull()?.takeIf(Double::isFinite)?.let(n::snap) } ?: n.value)
    }
}
