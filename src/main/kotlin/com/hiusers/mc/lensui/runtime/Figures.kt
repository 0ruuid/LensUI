package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.LensPlugin.bridge
import com.hiusers.mc.lensui.core.Appearance
import com.hiusers.mc.lensui.core.skinName
import com.hiusers.mc.lensui.core.skinUuid
import net.minecraft.network.syncher.SynchedEntityData
import org.bukkit.Bukkit
import org.bukkit.craftbukkit.entity.CraftPlayer
import java.util.UUID
import com.mojang.authlib.GameProfile
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.*
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.decoration.Mannequin
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.Vec3
import java.util.EnumSet

/** Keep the Mannequin class out of Stage's verified methods on pre-1.21.9 servers. */
internal object MannequinFigure {
    @Suppress("UNCHECKED_CAST")
    fun prepare(existing: Entity?, level: ServerLevel, owner: ServerPlayer, look: Appearance,
                local: Boolean, pos: Vec3, moved: Boolean, changed: Boolean): Entity {
        val figure = existing as? Mannequin ?: Mannequin(bridge.mannequin as EntityType<Mannequin>,level).apply {
            setNoGravity(true)
            setImmovable(true)
            setHideDescription(true)
        }
        if (moved) {
            bridge.place(figure,pos,163f)
            figure.yHeadRot = 170f
            figure.setYBodyRot(163f)
        }
        if (changed) figure.setProfile(look.resolveSkin(owner.gameProfile,local))
        return figure
    }
}

/** Only the id and position of the proxy are used. Never instantiate or register a server player. */
internal object PlayerFigure {
    fun spawn(owner: ServerPlayer, proxy: Entity, look: Appearance, pos: Vec3,
              frame: MutableList<Packet<in ClientGamePacketListener>>) {
        val snapshot = (look.profile as? ProfileSnapshot)?.skin
        val skin = look.skin.orEmpty()
        val online = when {
            skinUuid.matches(skin) -> Bukkit.getPlayer(UUID.fromString(skin))
            skinName.matches(skin) -> Bukkit.getPlayerExact(skin)
            else -> null
        } as? CraftPlayer
        val source = if (snapshot == null) (online?.handle ?: owner).gameProfile else {
            val method = if (bridge.target.mannequin) "partialProfile" else "gameProfile"
            snapshot.javaClass.getMethod(method).invoke(snapshot) as GameProfile
        }
        // Keep a distinct identity for each figure but preserve the UUID hash used for
        // vanilla fallback skins (offline servers may have no signed textures).
        val seed = online?.uniqueId ?: owner.uuid
        val mask = proxy.uuid.mostSignificantBits
        proxy.uuid = UUID(seed.mostSignificantBits xor mask, seed.leastSignificantBits xor mask)
        val profile = if (bridge.target.mannequin) GameProfile(proxy.uuid," ",source.properties())
        else GameProfile(proxy.uuid," ").also {
            val properties = GameProfile::class.java.getMethod("getProperties")
            val map = properties.invoke(it) as com.mojang.authlib.properties.PropertyMap
            map.putAll(properties.invoke(source) as com.mojang.authlib.properties.PropertyMap)
        }
        val info = if (bridge.target.protocol == 768) {
            ClientboundPlayerInfoUpdatePacket.Entry::class.java.constructors.single { it.parameterCount == 8 }
                .newInstance(proxy.uuid,profile,false,0,GameType.SURVIVAL,null,0,null) as ClientboundPlayerInfoUpdatePacket.Entry
        } else ClientboundPlayerInfoUpdatePacket.Entry(proxy.uuid,profile,false,0,GameType.SURVIVAL,null,true,0,null)
        frame += ClientboundPlayerInfoUpdatePacket(EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER),info)
        bridge.place(proxy,pos,163f)
        frame += ClientboundAddEntityPacket(proxy.id,proxy.uuid,pos.x,pos.y,pos.z,0f,163f,bridge.player,0,Vec3.ZERO,170.0)
        // Via translates the old player spawn without a head angle.
        frame += ClientboundRotateHeadPacket(proxy,(170 * 256 / 360).toByte())
        val layers = SynchedEntityData.DataValue.create(ServerPlayer.DATA_PLAYER_MODE_CUSTOMISATION, 0x7f.toByte())
        frame += ClientboundSetEntityDataPacket(proxy.id, listOf(layers))
    }
}
