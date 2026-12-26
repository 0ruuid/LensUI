package com.hiusers.mc.lensui.official

import com.hiusers.mc.lensui.core.Dataset
import com.hiusers.mc.lensui.core.vanillaAdvance

/** Only the command demo owns points. API consumers use their own authoritative balances and effects. */
internal class SkillDemo(data: Dataset, private val advance: (Int) -> Int = ::vanillaAdvance) {
    private val graph = data.lists.getValue("graph")
    private val nodes = graph.filterNot { it["passive"].toBoolean() }.associateBy { it.getValue("id") }
    private val learned = nodes.filterValues { it["known"].toBoolean() }.keys.toMutableSet()
    var points = data.fields.getValue("points").toInt(); private set
    var focus = ""; private set
    private var revision = 0
    private enum class Action { ROOT, BLOCKED, REFUND, PARENT, POOR, LEARN }

    init {
        require(points in 0..1000000)
        val seen = mutableSetOf<String>()
        for ((id,node) in nodes) {
            val parent = node.getValue("parent")
            require(parent.isEmpty() && id in learned || parent in seen && (id !in learned || parent in learned)) {
                "Skills must follow their prerequisites: $id"
            }
            require(node.getValue("cost").toInt() in 0..10000)
            seen += id
        }
    }
    private fun action(id: String): Action {
        val node = nodes.getValue(id)
        val parent = node.getValue("parent")
        return when {
            parent.isEmpty() -> Action.ROOT
            id in learned && nodes.any { (child,row) -> child in learned && row["parent"] == id } -> Action.BLOCKED
            id in learned -> Action.REFUND
            parent !in learned -> Action.PARENT
            points < node.getValue("cost").toInt() -> Action.POOR
            else -> Action.LEARN
        }
    }
    fun inspect(id: String): Map<String,Any> {
        if (id.isNotEmpty() && id !in nodes) return emptyMap()
        focus = id
        return render()
    }
    fun apply(): Map<String,Any> {
        val node = nodes[focus] ?: return emptyMap()
        val cost = node.getValue("cost").toInt()
        when (action(focus)) {
            Action.REFUND -> { learned.remove(focus); points += cost }
            Action.LEARN -> { learned.add(focus); points -= cost }
            Action.PARENT -> return inspect(node.getValue("parent"))
            else -> return emptyMap()
        }
        return render()
    }
    private fun render(): Map<String,Any> {
        val trace = mutableSetOf<String>()
        var next = focus
        while (next.isNotEmpty() && trace.add(next)) next = nodes.getValue(next).getValue("parent")
        val rows = graph.map { row ->
            val id = row["to"] ?: row.getValue("id")
            val parent = nodes.getValue(id)["parent"]
            val lit = id in learned
            val key = when {
                "to" in row -> if (lit) "lit" else "dim"
                lit -> "learned"
                parent in learned -> "available"
                else -> "locked"
            }
            val visible = focus.isEmpty() || id in trace || parent == focus
            row + mapOf("src" to row.getValue(key),
                "tint" to if (lit) "#ffd059" else if (parent in learned) "#e7e8ed" else "#a0a1ad",
                "opacity" to if (visible) "1" else ".4")
        }
        val result = mutableMapOf<String,Any>("graph" to rows,"focus" to focus,"points" to points,"revision" to ++revision)
        val node = nodes[focus] ?: return result
        val cost = node.getValue("cost")
        val action = action(focus)
        val status = when {
            focus in learned -> "已学习"
            action == Action.PARENT -> "未解锁"
            else -> "可学习"
        }
        result["status"] = node.getValue("branch")+" / "+status
        result["title"] = node.getValue("name")
        result["picture"] = node.getValue("icon")
        result["command"] = when (action) {
            Action.ROOT -> "起始技能"
            Action.BLOCKED -> "已有后续技能"
            Action.REFUND -> "退还 $cost 点"
            Action.PARENT -> "定位前置技能"
            Action.POOR -> "技能点不足"
            Action.LEARN -> "学习  ·  $cost 点"
        }
        result["canAct"] = action == Action.REFUND || action == Action.LEARN || action == Action.PARENT
        result["requirement"] = nodes[node["parent"]]?.let { "前置："+it.getValue("name") } ?: "各条路线的起点"
        val lines = wrap(node.getValue("effect"))
        repeat(3) { result["line$it"] = lines.getOrNull(it).orEmpty() }
        return result
    }
    private fun wrap(effect: String): List<String> {
        val result = mutableListOf<String>()
        var rest = effect
        while (rest.isNotEmpty()) {
            var width = 0
            var end = 0
            while (end < rest.length) {
                val cp = rest.codePointAt(end)
                width += advance(cp)
                if (width > 122) break
                end += Character.charCount(cp)
            }
            if (end < rest.length) {
                val comma = rest.lastIndexOf('，',end-1)
                if (comma >= 4) end = comma+1
                else while (end > 2 && rest[end] in "0123456789% 。") end--
            }
            result += rest.take(end).trim()
            rest = rest.drop(end).trim()
        }
        return result
    }
}
