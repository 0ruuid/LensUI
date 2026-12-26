@file:Suppress("DEPRECATION")
package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.core.*
import net.kyori.adventure.text.Component
import org.bukkit.inventory.ItemStack
import org.bukkit.profile.PlayerProfile

/** Compare full stack contents, not just material or wrapper identity. */
internal class StackSnapshot(item: ItemStack) : Visual {
    override val label = item.type.name
    val bukkit = item.clone()
    override fun equals(other: Any?) = this === other || other is StackSnapshot && bukkit == other.bukkit
    override fun hashCode() = bukkit.hashCode()
}
internal class ProfileSnapshot(profile: PlayerProfile) : Visual {
    override val label = profile.name ?: profile.uniqueId?.toString().orEmpty()
    val bukkit = profile.clone()
}
internal data class TextSnapshot(val component: Component) : Visual {
    override val label = ""
}

internal fun snapshots(source: Map<*,*>) = Dataset.read(source) {
    when (it) {
        is ItemStack -> StackSnapshot(it)
        is PlayerProfile -> ProfileSnapshot(it)
        is Component -> TextSnapshot(it)
        else -> null
    }
}
