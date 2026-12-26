package com.hiusers.mc.lensui.core

import com.hiusers.mc.lensui.LensPagePolicy
import com.hiusers.mc.lensui.LensPaging

internal data class PageDeclaration(val policy: LensPagePolicy, val search: String?) {
    companion object {
        fun parse(raw: Any?, pages: Map<String,Node>): Map<String,PageDeclaration> {
            if (raw == null) return emptyMap()
            require(raw is Map<*,*> && raw.size <= 16) { "Invalid sources" }
            val allowed = setOf("type","pageSize","prefetch","debounce","timeout","cachePages","cacheBytes","mode","search")
            return raw.entries.associate { (name,spec) ->
                require(name is String && name.matches(Regex("[a-z][a-z0-9_-]{0,47}")) &&
                    spec is Map<*,*> && spec["type"] == "paged" && spec.keys.all { it in allowed }) { "Invalid sources.$name" }
                fun number(key: String, fallback: Int) = if (key !in spec) fallback else
                    spec[key] as? Int ?: error("sources.$name.$key must be an integer")
                val mode = LensPaging.values().singleOrNull { it.name.lowercase() == (spec["mode"] ?: "cursor") }
                    ?: error("sources.$name.mode must be cursor or offset")
                val policy = LensPagePolicy(number("pageSize",32),number("prefetch",8),number("debounce",250).toLong(),
                    number("timeout",8000).toLong(),number("cachePages",5),mode,number("cacheBytes",2097152).toLong())
                val group = pages.values.map { it.walk() }.singleOrNull { nodes -> nodes.any { it.repeat?.source == name } }
                    ?: error("sources.$name needs its own viewport")
                val node = group.singleOrNull { it.repeat?.source == name }
                require(node != null && node.type in setOf(Kind.SCROLL,Kind.GRID) && !node.fitContent &&
                    node.scrollSpec.onEnd == null) { "sources.$name requires one bounded scroll or grid without onEnd" }
                if (node.type==Kind.GRID) require(policy.pageSize%(node.columns*node.repeat!!.rows)==0) {
                    "sources.$name.pageSize must be a multiple of grid capacity"
                }
                val search = spec["search"]
                require(search == null || search is String && group.any { it.id == search && it.type == Kind.INPUT } &&
                    node.repeat?.filter.let { it == null || it == search }) { "sources.$name.search must reference an input on the same page" }
                name to PageDeclaration(policy,search)
            }
        }
    }
}
