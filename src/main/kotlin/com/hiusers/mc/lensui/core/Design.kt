package com.hiusers.mc.lensui.core

/** Expand trusted authoring tokens only. API values are never interpreted as markup or action names. */
internal class Design(raw: Map<*,*>) {
    private val theme = mapping(raw,"theme")
    // The accent drives the built-in selection strip, scroll thumb and active controls too.
    val accent = (theme["accent"] as? String)?.removePrefix("#")
        ?.takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }?.toInt(16) ?: 0xffbb3a
    private var expanded = 0
    private fun mapping(raw: Map<*,*>, key: String): Map<*,*> = if (key !in raw) emptyMap<String,Any>()
        else raw[key] as? Map<*,*> ?: error("$key must be a mapping")
    fun expand(raw: Any?, path: String, depth: Int=0, prefix: String=""): Map<String,Any> {
        require(raw is Map<*,*> && depth<=12 && ++expanded<=512) { "$path: invalid or recursive component" }
        val result=linkedMapOf<String,Any>()
        for ((k,v) in raw) {
            require(k is String && v != null) { "$path: invalid field $k" }
            result[k]=if (v is String && v.startsWith('@')) theme[v.drop(1)] ?: error("$path: unknown token $v") else v
        }
        if ("states" in result) result["states"]=mapping(result,"states").mapValues { (_,v) ->
            if(v is String && v.startsWith('@')) theme[v.drop(1)] ?: error("$path: unknown token $v") else v
        }
        if ("scrollbar" in result) result["scrollbar"]=mapping(result,"scrollbar").mapValues { (key,v) ->
            if (key in setOf("thumb", "track") && v is String && v.startsWith('@'))
                theme[v.drop(1)] ?: error("$path: unknown token $v")
            else v
        }
        val id = result["id"] as? String ?: error("$path: missing id")
        result["id"]=prefix+id
        if ("children" in result) {
            val children=result["children"] as? List<*> ?: error("$path.children must be an array")
            result["children"]=children.mapIndexed { i,c-> expand(c,"$path[$i]",depth+1,prefix) }
        }
        if ("template" in result) result["template"]=expand(result["template"],"$path.template",depth+1,"$prefix$id-")
        return if (raw is TypedNode) raw.rewrite(result) else result
    }
}
