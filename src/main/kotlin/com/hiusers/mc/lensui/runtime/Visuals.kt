@file:Suppress("DEPRECATION")
package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.core.*
import com.mojang.authlib.GameProfile
import net.kyori.adventure.text.Component
import net.minecraft.core.ClientAsset
import com.hiusers.mc.lensui.LensPlugin.bridge
import net.minecraft.world.entity.player.PlayerModelType
import net.minecraft.world.entity.player.PlayerSkin
import net.minecraft.world.item.ItemStack as NativeItem
import net.minecraft.world.item.component.ResolvableProfile
import org.bukkit.craftbukkit.inventory.CraftItemStack
import org.bukkit.inventory.ItemStack
import org.bukkit.profile.PlayerProfile
import java.util.Optional
import java.util.UUID

/** Compare full stack contents, not just material or wrapper identity. */
internal class StackSnapshot(item: ItemStack) : Visual {
    override val label = item.type.name
    val bukkit = item.clone()
    val stack get() = CraftItemStack.asNMSCopy(bukkit)
    override fun equals(other: Any?) = this === other || other is StackSnapshot && bukkit == other.bukkit
    override fun hashCode() = bukkit.hashCode()
}
internal class ProfileSnapshot(profile: PlayerProfile) : Visual {
    override val label = profile.name ?: profile.uniqueId?.toString().orEmpty()
    val bukkit = profile.clone()
    val skin: ResolvableProfile get() = when (val copy = bukkit) {
        is com.destroystokyo.paper.profile.CraftPlayerProfile -> copy.buildResolvableProfile()
        is org.bukkit.craftbukkit.profile.CraftPlayerProfile -> copy.buildResolvableProfile()
        else -> error("Expected a Bukkit or Paper player profile")
    }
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

internal fun Appearance.resolveSkin(owner: GameProfile, local: Boolean): ResolvableProfile {
    (profile as? ProfileSnapshot)?.let { return it.skin }
    val key = skin.orEmpty()
    if (local && packSkin.matches(key)) {
        val id = bridge.identifier("lensui:generated/skin/${key.substringAfter(':')}/0")
        val texture = ClientAsset.ResourceTexture::class.java.getConstructor(id.javaClass).newInstance(id)
        val shape = if (model == "slim") PlayerModelType.SLIM else PlayerModelType.WIDE
        val patch = PlayerSkin.Patch.create(Optional.of(texture), Optional.empty(), Optional.empty(), Optional.of(shape))
        return ResolvableProfile.Static(ResolvableProfile.createResolved(owner).unpack(), patch)
    }
    return when {
        skinUuid.matches(key) -> ResolvableProfile.createUnresolved(UUID.fromString(key))
        skinName.matches(key) -> ResolvableProfile.createUnresolved(key)
        owner.properties().containsKey("textures") -> ResolvableProfile.createResolved(owner)
        else -> ResolvableProfile.createUnresolved(owner.name())
    }
}
