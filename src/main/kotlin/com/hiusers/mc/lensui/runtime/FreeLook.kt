package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.core.StageAnchor
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.*
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.PositionMoveRotation
import net.minecraft.world.entity.Relative
import net.minecraft.world.entity.player.Abilities
import net.minecraft.world.phys.Vec3

/** Private, stationary first-person viewpoint. No passenger head-yaw interpolation.
 * Never change server-side flight permissions, gravity, velocity or world position. */
internal class FreeLook(private val owner: ServerPlayer, origin: Vec3) {
    // Paper 26.2 Entity.DATA_NO_GRAVITY. Only the viewer receives this override.
    private val gravity = EntityDataAccessor(5, EntityDataSerializers.BOOLEAN)
    private val feet = origin.subtract(0.0, owner.eyeHeight.toDouble(), 0.0)
    val anchor = StageAnchor(feet.x, feet.y, feet.z)

    private fun gravityPacket(disabled: Boolean) = ClientboundSetEntityDataPacket(owner.id,
        listOf(SynchedEntityData.DataValue.create(gravity, disabled)))

    companion object {
        // Air acceleration ignores walking speed. Use the zero-speed flight path
        // without allowing the client to toggle flight by double tapping jump.
        fun stationary(packet: ClientboundPlayerAbilitiesPacket) =
            ClientboundPlayerAbilitiesPacket(Abilities().apply {
                invulnerable = packet.isInvulnerable
                instabuild = packet.canInstabuild()
                walkingSpeed = packet.walkingSpeed
                flying = true
                mayfly = false
                flyingSpeed = 0f
            })
    }

    fun lock(frame: MutableList<Packet<in ClientGamePacketListener>>, preserveLook: Boolean) {
        frame += gravityPacket(true)
        frame += stationary(ClientboundPlayerAbilitiesPacket(owner.abilities))
        frame += ClientboundPlayerPositionPacket(anchor.teleportId,
            PositionMoveRotation(feet, Vec3.ZERO, 0f, 0f),
            if (preserveLook) Relative.ROTATION else emptySet())
    }

    fun restore(frame: MutableList<Packet<in ClientGamePacketListener>>) {
        frame += gravityPacket(owner.isNoGravity)
        frame += ClientboundPlayerAbilitiesPacket(owner.abilities)
    }
}
