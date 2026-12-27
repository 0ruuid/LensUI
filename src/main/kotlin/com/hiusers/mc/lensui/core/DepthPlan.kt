package com.hiusers.mc.lensui.core

/** Reserve the same depths for siblings even if an earlier grid has a short page or is filtered.
 * The slot index of a repeated node is its viewport row, never a data index or an entity id. */
internal class DepthPlan(root: Node, private val reserved: Double = 0.0) {
    private val slots = mutableMapOf<String, MutableList<Int>>()
    private val players = mutableSetOf<Int>()
    private var count = 0
    var cost = 0
        private set
    val size get() = count
    val span get() = count * 0.019 + 2 * players.size * clearance(count, players.size)
    private fun clearance(size: Int, figures: Int) = if (figures == 0) 0.0
        else minOf(0.78, (3.76 - reserved - 0.019 * size).coerceAtLeast(0.0) / (2 * figures))
    private val planned: DoubleArray

    init {
        reserve(root, null)
        planned = if (count <= MAX_SLOTS) compute(count, players.size) { it in players } else DoubleArray(0)
    }

    private fun reserve(n: Node, viewportHeight: Int?) {
        if (count > MAX_SLOTS || n.type == Kind.TOOLTIP) return
        slots.getOrPut(n.id) { mutableListOf() }.add(count)
        if (n.type == Kind.PLAYER) players.add(count)
        cost += if (n.type == Kind.NINE) 9 else 1
        count++
        val spec = n.repeat
        if (spec != null) {
            val capacity = repeatCapacity(n, spec, viewportHeight)
            repeat(capacity) { reserve(spec.template, viewportHeight) }
        } else {
            val height = n.viewportHeight(viewportHeight)
            for (i in n.paintOrder) reserve(n.flowChildren[i], height)
        }
    }

    fun slot(source: Node, viewportIndex: Int): Int = slots[source.id]?.getOrNull(viewportIndex) ?: -1

    fun resolve(layers: List<Placed>): DoubleArray {
        if (planned.isNotEmpty() && layers.all { it.depthSlot >= 0 }) {
            return DoubleArray(layers.size) { planned[layers[it].depthSlot] }
        }
        // Large conditional trees and zoomed-out scroll regions may only fit after clipping.
        return compute(layers.size, layers.count { it.node.type == Kind.PLAYER }) { layers[it].node.type == Kind.PLAYER }
    }

    private inline fun compute(size: Int, figures: Int, isPlayer: (Int) -> Boolean): DoubleArray {
        val clearance = clearance(size, figures)
        var z = 5.78
        return DoubleArray(size) { i ->
            val inset = if (isPlayer(i)) clearance else 0.0
            val current = z - inset
            z -= 0.019 + 2 * inset
            current
        }
    }

    companion object { const val MAX_SLOTS = 200 }
}
