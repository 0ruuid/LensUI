package com.hiusers.mc.lensui.core

import java.util.IdentityHashMap

/** Lowers instances to ordinary nodes before asset linking, parsing and binding indexing.
 * Slot bodies retain the caller's props and asset namespace, but have instance-local IDs. */
internal class ComponentCompiler(private val library: ComponentLibrary) {
    private val origins = IdentityHashMap<Document, ComponentLibrary>()
    fun origin(node: Document): ComponentLibrary = origins[node] ?: library

    private class Slot(val children: List<*>, val caller: Scope)
    private data class Scope(
        val owner: ComponentLibrary, val local: Boolean = true,
        val prefix: String = "", val ids: Map<String, String> = emptyMap(),
        val props: Document = emptyMap(), val slots: Map<String, Slot> = emptyMap(),
        val stack: List<String> = emptyList(),
        val contracts: Map<String,DynamicProp> = emptyMap()
    )
    private var budget = 0
    private var work = 0
    private var local = emptyMap<String, ComponentDefinition>()
    private var classic = emptyMap<String, Any>()

    fun compile(screen: Document): Document {
        val definitions = screen.section("components")
        require(definitions.size <= 256 && definitions.keys.all { it.matches(componentId) && it !in library.exports }) {
            "Duplicate or excessive component definitions"
        }
        classic = definitions.filterValues { "root" !in it.document("component") }
        local = (definitions - classic.keys).mapValues { (id, raw) ->
            ComponentDefinition(id, raw.document(id))
        }
        val scope = Scope(library)
        val result = (screen - "components").toMutableMap()
        result["pages"] = screen.section("pages").mapValues { (id, root) ->
            expand(root.document(id),scope,"pages.$id",1)
        }
        for (kind in listOf("modals","popovers")) if (kind in screen) {
            result[kind] = screen.section(kind).mapValues { (id, raw) ->
                val overlay = raw.document(id)
                overlay + ("content" to expand(overlay["content"].document(id),scope,"$kind.$id",1))
            }
        }
        return result
    }

    private fun expand(raw: Document, scope: Scope, path: String, depth: Int): Document {
        require(depth <= 12 && ++work <= 2048) { "$path: tree budget exceeded" }
        val name = raw["id"] as? String ?: error("$path: missing id")
        val id = scope.prefix + name
        require(id.matches(componentId)) { "$path: invalid or oversized id $id" }
        val use = raw["use"]
        if (use != null) {
            require(use is String && use.split(':').let { it.size <= 2 && it.all(componentId::matches) }) {
                "$path: invalid component reference $use"
            }
            val owner = scope.owner.owner(use)
            val unqualified = scope.local && ':' !in use
            val inline = if (unqualified) local[use] else null
            val alias = if (unqualified) classic[use] else null
            val def = inline ?: owner.exports[use.substringAfter(':')]
            require(def != null || alias != null) { "$path: unknown component $use" }
            val key = def?.name ?: use
            require(key !in scope.stack && scope.stack.size < 12) {
                "$path: component cycle or nesting limit: ${(scope.stack + key).joinToString(" -> ")}"
            }
            val base = def?.root ?: alias.document(use)
            val args = if (def == null) emptyMap() else def.arguments(raw.section("props").mapValues { (_, v) ->
                scalar(v, "props", scope)
            })
            val slots = if (def == null) emptyMap() else {
                val provided = raw.section("slots").toMutableMap()
                if ("children" in raw) {
                    require("default" !in provided) { "$path: duplicate default slot" }
                    provided["default"] = raw.getValue("children")
                }
                require(def.slots.keys.containsAll(provided.keys)) { "$path: unknown slot ${provided.keys - def.slots.keys}" }
                def.slots.mapValues { (slot, spec) ->
                    val children = (provided[slot] ?: emptyList<Any>()) as? List<*> ?: error("$path.$slot: expected array")
                    require(children.isNotEmpty() || spec.document(slot)["required"] != true) { "$path: missing slot $slot" }
                    Slot(children, scope)
                }
            }
            val overrides = if (def == null) raw - "use" else {
                require(raw.keys.all { it in instanceKeys }) { "$path: unsupported instance fields ${raw.keys - instanceKeys}" }
                (raw - setOf("use","props","slots","children")).mapValues { (k,v) -> scalar(v,k,scope) }
            }
            val merged = base + overrides + ("id" to id)
            val ids = collectIds(merged, "$id-").toMutableMap()
            (base["id"] as? String)?.let { ids[it] = id }
            val contracts = def?.props?.mapValues { (name, value) ->
                val property = value.document(name)
                val fallback = property["default"]?.toString()?.takeUnless(binding::matches)
                DynamicProp(property["type"] as String, fallback)
            }.orEmpty()
            val inner = Scope(owner, inline != null || alias != null, "$id-", ids, args, slots, scope.stack + key, contracts)
            return if ("use" in base) expand(merged,inner.copy(prefix=""),path,depth)
                else node(merged,inner,path,depth)
        }
        return node(raw + ("id" to id),scope,path,depth)
    }

    private fun node(raw: Document, scope: Scope, path: String, depth: Int): Document {
        require(++budget <= 512) { "$path: tree budget exceeded" }
        val out = linkedMapOf<String, Any>()
        val rules = mutableMapOf<String,DynamicProp>()
        for ((key, value) in raw) {
            out[key] = when (key) {
                "children" -> children(value,scope,path,depth)
                // Design will prefix the whole template with the final list ID once.
                "template" -> expand(value.document(path),scope.copy(prefix=""),"$path.template",depth+1)
                else -> scalar(value,key,scope,rules)
            }
        }
        val result = if (rules.isEmpty()) out else TypedNode(out,rules.toMap())
        if (!scope.local) origins[result] = scope.owner
        return result
    }

    private fun children(value: Any, scope: Scope, path: String, depth: Int): List<Document> = buildList {
        require(value is List<*>) { "$path.children: expected array" }
        value.forEachIndexed { i, child ->
            val at = "$path.children[$i]"
            val raw = child.document(at)
            if (raw["type"] != "slot") {
                add(expand(raw,scope,at,depth+1))
            } else {
                require(++work <= 2048 && raw.keys.all { it in setOf("type","name","children") }) { "$at: invalid slot" }
                val name = raw["name"] ?: "default"
                val slot = scope.slots[name] ?: error("$at: undeclared slot $name")
                if (slot.children.isEmpty()) {
                    if ("children" in raw) addAll(children(raw.getValue("children"),scope,at,depth))
                } else {
                    val ids = collectIds(mapOf("children" to slot.children),scope.prefix)
                    addAll(children(slot.children,slot.caller.copy(prefix=scope.prefix,ids=slot.caller.ids + ids),at,depth))
                }
            }
        }
    }

    private fun collectIds(root: Document, prefix: String): Map<String,String> = buildMap {
        fun collect(n: Document) {
            for (child in (n["children"] as? List<*>).orEmpty()) {
                val c = child.document("child")
                (c["id"] as? String)?.let { put(it, prefix + it) }
                if ("use" !in c) collect(c)
            }
        }
        collect(root)
    }

    private fun scalar(v: Any, key: String, scope: Scope, rules: MutableMap<String,DynamicProp>? = null): Any {
        if (v is List<*> && key in setOf("runs","variants","visibleIf","enabledIf","hint"))
            return v.map { scalar(requireNotNull(it),key,scope,rules) }
        if (v is Map<*, *>) return v.document(key).mapValues { (_, value) -> scalar(value,key,scope,rules) }
        if (v !is String) return v
        if (v.startsWith('@') && !scope.local)
            return scope.owner.theme[v.drop(1)] ?: error("${scope.owner.id}: unknown token $v")
        if (key == "target" || key == "filter") return scope.ids[v] ?: v
        if (key == "action") {
            val kind = v.substringBefore(':')
            if (kind in localActions || kind.startsWith("canvas-"))
                return kind + ":" + v.substringAfter(':').split('/').joinToString("/") { scope.ids[it] ?: it }
        }
        if ('$' !in v || scope.stack.isEmpty() && scope.ids.isEmpty()) return v
        fun substitute(match: MatchResult): Any {
            val token = match.groupValues[1]
            if (token.startsWith("props.") && scope.stack.isNotEmpty()) {
                require(key in propFields) { "Props cannot supply $key" }
                val name = token.drop(6)
                val argument = scope.props[name] ?: error("Unknown $token in ${scope.stack.last()}")
                val field = (argument as? String)?.let(binding::matchEntire)?.groupValues?.get(1)
                if (field != null && rules != null) {
                    val rule = scope.contracts.getValue(name)
                    require(rules.getOrPut(field) { rule } == rule) {
                        "Conflicting component prop contracts for $field in ${scope.stack.last()}"
                    }
                }
                return argument
            }
            val parts = token.split('.').toMutableList()
            val at = when {
                parts.first() in setOf("state","viewport") -> return match.value
                parts.first() in setOf("field","input","active") -> 1
                parts.getOrNull(1) in listFields -> 0
                else -> return match.value
            }
            val local = parts.getOrNull(at)?.let(scope.ids::get) ?: return match.value
            parts[at] = local
            return "\${" + parts.joinToString(".") + "}"
        }
        val whole = binding.matchEntire(v)
        if (whole != null) {
            val value = substitute(whole)
            return if (key in stringFields) value.toString() else value
        }
        // Cap interpolation while appending, not after an adversarial template has expanded.
        require(v.length <= 4096) { "Component expression is too long" }
        return buildString {
            var start = 0
            for (m in binding.findAll(v)) {
                val replacement = substitute(m).toString()
                require(length + replacement.length <= 4096) { "Component interpolation is too long" }
                append(v, start, m.range.first)
                append(replacement)
                start = m.range.last + 1
            }
            append(v, start, v.length)
        }
    }

    companion object {
        private val componentId = Regex("[a-z][a-z0-9_-]{0,47}")
        private val localActions = setOf("focus","clear","prev","next","scroll-to")
        private val listFields = setOf("count","page","pages","next","prev","empty","firstVisible","preview","zoom","multiplier","dragging")
        private val instanceKeys = setOf("visibleIf","enabledIf","sounds","hint","id","use","children","props","slots","x","y","w","h","z","anchor","pivot","grow","visible","enabled")
        private val stringFields = setOf("text","placeholder","tooltip")
        private val propFields = stringFields + setOf("runs","variants","visibleIf","enabledIf","hint","props","src","skin","equipment","font","color","background","outline",
            "states","visible","enabled","meter","value","checked","x","y","w","h","size","bold","padding","gap","actionContext","tooltipItem")
    }
}
