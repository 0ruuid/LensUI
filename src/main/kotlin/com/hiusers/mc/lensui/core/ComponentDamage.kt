package com.hiusers.mc.lensui.core

/** Layer indices are valid only within one layout. Never carry them across a
 * reflow, clip change, or virtual slot reassignment. */
internal enum class DirtyFlag {
    LAYOUT, TRANSFORM, CONTENT, STYLE, VISIBILITY, INTERACTION, CHILDREN;
    val mask get() = 1 shl ordinal
}

internal class ComponentDamage {
    private val layers = linkedMapOf<Int, Int>()
    private var structural = DirtyFlag.LAYOUT.mask
    val full get() = structural != 0
    val indices get() = layers.keys
    val pending get() = full || layers.isNotEmpty()

    fun rebuild(flag: DirtyFlag) {
        structural = structural or flag.mask
    }

    fun mark(index: Int, flag: DirtyFlag) {
        if (!full) layers[index] = (layers[index] ?: 0) or flag.mask
    }

    fun has(index: Int, flag: DirtyFlag) = ((layers[index] ?: 0) or structural) and flag.mask != 0

    fun clear() {
        structural = 0
        layers.clear()
    }
}
