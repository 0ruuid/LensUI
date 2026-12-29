package com.hiusers.mc.lensui.core

internal typealias Document = Map<String, Any>

@Suppress("UNCHECKED_CAST")
internal fun Any?.document(path: String): Document =
    this as? Document ?: error("$path: expected an object")

internal fun Document.section(key: String): Document =
    if (key in this) getValue(key).document(key) else emptyMap()

private val localId = Regex("[a-z][a-z0-9_-]{0,47}")
private val propName = Regex("[A-Za-z_][A-Za-z0-9_-]{0,47}")
private val rgb = Regex("#?[a-fA-F0-9]{6}")
private val samples = mapOf("number" to 1, "boolean" to true, "string" to "Text",
    "item" to "STONE", "color" to "#ffffff")

/** Author-time contract. Dynamic bindings are forwarded as expressions, never evaluated here. */
internal class ComponentDefinition(val name: String, raw: Document) {
    val root = raw["root"].document("$name.root")
    val props = raw.section("props")
    val slots = raw.section("slots")
    val preview = raw.section("preview")

    init {
        require(raw.keys.all { it in setOf("description","root","props","slots","preview") } &&
            ("description" !in raw || raw["description"] is String)) { "$name: invalid component definition" }
        require(preview.keys.all { it in setOf("props","slots","data") }) { "$name: invalid preview" }
        require(props.size <= 64 && slots.size <= 32) { "$name: too many parameters" }
        for ((key, value) in props) {
            val field = value.document("$name.props.$key")
            require(propName.matches(key) && field["type"] in samples.keys &&
                field.keys.all { it in setOf("type","required","default","description") } &&
                ("description" !in field || field["description"] is String) &&
                ("required" !in field || field["required"] is Boolean) &&
                !(field["required"] == true && "default" in field)) { "$name: invalid prop $key" }
            field["default"]?.let { checkType(key, field, it) }
        }
        val markers = mutableSetOf<String>()
        fun inspect(n: Document) {
            if (n["type"] == "slot") {
                val key = n["name"] ?: "default"
                require(key is String && key in slots && markers.add(key)) { "$name: undeclared or duplicate slot $key" }
            }
            for (c in (n["children"] as? List<*>).orEmpty()) inspect(c.document(name))
            for (group in n.section("slots").values) {
                for (c in (group as? List<*>).orEmpty()) inspect(c.document(name))
            }
            n["template"]?.let { inspect(it.document(name)) }
        }
        inspect(root)
        require(markers == slots.keys) { "$name: unused slots ${slots.keys - markers}" }
        for ((key, value) in slots) {
            val spec = value.document("$name.slots.$key")
            require(localId.matches(key) && spec.keys.all { it in setOf("description","required") } &&
                ("description" !in spec || spec["description"] is String) &&
                ("required" !in spec || spec["required"] is Boolean)) { "$name: invalid slot $key" }
        }
    }

    private fun checkType(key: String, field: Document, value: Any) {
        val valid = when (field["type"]) {
            "string" -> value is String
            "boolean" -> value is Boolean
            "number" -> value is Number && value.toDouble().isFinite()
            "item" -> value is String && materialName.matches(value)
            "color" -> value is String && rgb.matches(value)
            else -> false
        }
        require((value !is String || value.length <= 1024) &&
            (valid || value is String && binding.matches(value))) {
            "$name.props.$key: expected ${field["type"]}"
        }
    }

    fun arguments(given: Document, example: Boolean = false): Document {
        require(props.keys.containsAll(given.keys)) { "$name: unknown props ${given.keys - props.keys}" }
        return props.mapValues { (key, value) ->
            val field = value.document(key)
            val input = given[key] ?: field["default"] ?: when {
                example -> samples.getValue(field["type"] as String)
                field["required"] == true -> error("$name: missing prop $key")
                field["type"] == "string" -> ""
                field["type"] == "boolean" -> false
                field["type"] == "number" -> 0
                else -> error("$name: $key requires a value or default")
            }
            checkType(key, field, input)
            input
        }
    }

    fun example(): Document {
        val required = slots.filterValues { it.document(name)["required"] == true }.mapValues { (key, _) ->
            listOf(mapOf("id" to key, "type" to "stack"))
        }
        val children = listOf(mapOf("id" to "sample", "use" to name.substringAfter(':'),
            "props" to arguments(preview.section("props"), true), "slots" to (required + preview.section("slots"))))
        return mapOf("format" to "lensui/v1", "initial" to "demo", "data" to preview.section("data"),
            "pages" to mapOf("demo" to mapOf("type" to "stack","id" to "preview","children" to children)))
    }
}

/** Only files in components/ are exported. Imports are direct, never a global search. */
internal class ComponentLibrary(
    val id: String, files: Map<String, Document>, val theme: Document = emptyMap(),
    val imports: Map<String, ComponentLibrary> = emptyMap()
) {
    val exports = files.mapValues { (key, raw) -> ComponentDefinition("$id:$key", raw) }
    fun owner(use: String): ComponentLibrary {
        val namespace = use.substringBefore(':', id)
        return if (namespace == id) this else imports[namespace] ?: error("$id: undeclared component dependency $namespace")
    }
}
