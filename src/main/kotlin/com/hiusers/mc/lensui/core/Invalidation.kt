package com.hiusers.mc.lensui.core

/** Highest required work wins. A transform never reuses a hit map from another frame. */
internal enum class Work { NONE, PAINT, INTERACTION, TRANSFORM, LAYOUT, STRUCTURE }

internal data class UpdatePlan(
    val work: Work,
    val targets: Set<BindingIndex.Target> = emptySet(),
    val boundary: String? = null,
    val dataChanged: Boolean = true
)

/** Shared per page. Only the caller owns mutable session state. */
internal class Invalidation(private val index: BindingIndex) {
    fun fields(data: Dataset, patch: Dataset, structural: Set<String>, busy: Boolean): UpdatePlan {
        if (patch.lists.isNotEmpty()) return UpdatePlan(Work.STRUCTURE)
        val old = data.fields
        val keys = patch.fields.keys.filterTo(linkedSetOf()) {
            old[it] != patch.fields[it] || old.visuals()[it] != patch.fields.visuals()[it]
        }
        if (keys.isEmpty()) return UpdatePlan(Work.NONE, dataChanged = false)
        if (keys.any { it in structural || it in data.lists }) return UpdatePlan(Work.STRUCTURE)
        val affected = index.affected(keys)
        if (affected == null) {
            val boundary = if (busy) null else index.boundary(keys)
            return UpdatePlan(Work.LAYOUT, boundary = boundary)
        }
        if (affected.isEmpty()) return UpdatePlan(Work.NONE)
        if (busy) return UpdatePlan(Work.LAYOUT)
        val interactive = affected.any { it.source.type.control || it.source.action != null }
        return UpdatePlan(if (interactive) Work.INTERACTION else Work.PAINT, affected)
    }

    fun rows(changed: Set<String>, contentOnly: Boolean, busy: Boolean) = when {
        changed.isEmpty() -> Work.NONE
        !contentOnly || busy -> Work.STRUCTURE
        else -> Work.INTERACTION
    }

    fun frame(layoutChanged: Boolean, motion: Boolean, style: Boolean) = when {
        layoutChanged -> Work.LAYOUT
        motion -> Work.TRANSFORM
        style -> Work.PAINT
        else -> Work.NONE
    }
}
