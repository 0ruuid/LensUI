package com.hiusers.mc.lensui.core

/** Runtime bindings use the same scalar wire format as rows, placeholders and Kether.
 * Never execute a fallback as another expression. Invalid booleans fail closed. */
internal data class DynamicProp(val type: String, val fallback: String?) {
    fun valid(value: String): Boolean = when (type) {
        "number" -> number.matches(value) && value.toDoubleOrNull()?.isFinite() == true
        "boolean" -> value == "true" || value == "false"
        "item" -> materialName.matches(value)
        "color" -> color.matches(value)
        else -> value.isNotEmpty() || fallback == null
    }

    fun safeValue(): String = if (type == "boolean") "false" else fallback ?: when (type) {
        "number" -> "0"
        "item" -> "AIR"
        "color" -> "#ffffff"
        else -> ""
    }

    companion object {
        private val number = Regex("""-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?""")
        private val color = Regex("#?[0-9a-fA-F]{6}")
    }
}

/** Sidecar kept through asset qualification and ID expansion. It cannot be
 * injected through JSON keys and is never exposed as user data or an action. */
internal class TypedNode(private val content: Document, val rules: Map<String, DynamicProp>) :
    Map<String, Any> by content {
    override fun equals(other: Any?) = content == other
    override fun hashCode() = content.hashCode()
    override fun toString() = content.toString()

    fun rewrite(fields: Document) = TypedNode(fields, rules)
}
