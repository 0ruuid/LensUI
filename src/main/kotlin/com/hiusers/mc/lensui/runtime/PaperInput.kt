package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.LensPlugin.bridge
import com.hiusers.mc.lensui.platform.MinecraftTarget
import com.hiusers.mc.lensui.platform.TextDisplayMetrics
import com.hiusers.mc.lensui.core.*
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelDuplexHandler
import io.netty.channel.ChannelPromise
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemUseAnimation
import net.minecraft.world.item.component.Consumable
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.*
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.entity.Player

/** The native transport is not linked on Spigot-mapped or pre-input-packet servers. */
internal class PaperInput(player: Player, config: TreeScreen, private val target: MinecraftTarget?, metrics: TextDisplayMetrics) : InputPort(player,config) {
    private val owner = (player as CraftPlayer).handle
    private val ownerId = owner.id
    private val connection = owner.connection
    private val pipeline = connection.connection.channel.pipeline()
    override val stage = PaperStage(owner,config.scale,target,config.localSensitivity,metrics)
    // Paper 26.2: the first entity metadata byte holds shared flags; bit 5 hides the arm.
    // This only changes the viewing client's copy. Never edit the player's server-side flags.
    private val flags = EntityDataAccessor(0, EntityDataSerializers.BYTE)
    private var lastFlags: Byte? = null
    // A client-only, invisible long use supplies the vanilla RELEASE_USE_ITEM edge.
    // Never insert it in the real inventory or call the server's use-item handler.
    private val panHandle = if (local && config.nodes.any { it.type == Kind.CANVAS }) if (target != null && target.protocol < 768) ItemStack(Items.SHIELD) else ItemStack(Items.PAPER).apply {
        bridge.panModel(this)
        set(DataComponents.CONSUMABLE,Consumable.builder().consumeSeconds(3600f)
            .animation(ItemUseAnimation.NONE).hasConsumeParticles(false).build())
    } else ItemStack.EMPTY
    @Volatile private var offhand = ItemStack.EMPTY
    override fun maskOffhand() {
        offhand = if (!panHandle.isEmpty && config.repeaters.getValue(pageId).any { it.type == Kind.CANVAS })
            panHandle else ItemStack.EMPTY
        connection.send(ClientboundSetPlayerInventoryPacket(40,offhand))
    }

    private val channelBridge = object : ChannelDuplexHandler() {
        override fun write(ctx: ChannelHandlerContext, msg: Any, promise: ChannelPromise) {
            // A grant can trigger a full inventory resync while this viewer is in the stage.
            // Replace only their outgoing hand slots; leave server stacks and editor windows intact.
            val outgoing = if (closed || !local) msg else when (msg) {
                // Preserve the local lock across unrelated ability/velocity resyncs.
                // Only the session's own client is masked; restore uses current server state.
                is ClientboundPlayerAbilitiesPacket -> FreeLook.stationary(msg)
                is ClientboundGameEventPacket -> when (msg.event) {
                    ClientboundGameEventPacket.START_RAINING, ClientboundGameEventPacket.STOP_RAINING,
                    ClientboundGameEventPacket.RAIN_LEVEL_CHANGE ->
                        ClientboundGameEventPacket(ClientboundGameEventPacket.RAIN_LEVEL_CHANGE,0f)
                    ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE -> ClientboundGameEventPacket(msg.event,0f)
                    else -> msg
                }
                is ClientboundSetEntityMotionPacket -> if (bridge.motionId(msg) == ownerId)
                    ClientboundSetEntityMotionPacket(ownerId, net.minecraft.world.phys.Vec3.ZERO) else msg
                is ClientboundSetTimePacket -> stage.rewriteTime(msg)
                is ClientboundContainerSetContentPacket -> bridge.mask(msg,offhand)
                is ClientboundContainerSetSlotPacket -> if (msg.containerId == 0 && msg.slot in 36..45)
                    ClientboundContainerSetSlotPacket(0, msg.stateId, msg.slot, if (msg.slot == 45) offhand else ItemStack.EMPTY) else msg
                is ClientboundSetPlayerInventoryPacket -> if (msg.slot in 0..8 || msg.slot == 40)
                    ClientboundSetPlayerInventoryPacket(msg.slot, if (msg.slot == 40) offhand else ItemStack.EMPTY) else msg
                else -> msg
            }
            ctx.write(outgoing, promise)
        }

        override fun channelRead(ctx: ChannelHandlerContext, msg: Any) {
            if (closed) { ctx.fireChannelRead(msg); return }
            if (local) when (msg) {
                is ServerboundAcceptTeleportationPacket -> if (bridge.teleportId(msg) == anchor?.teleportId) return
                is ServerboundPlayerCommandPacket -> {
                    if (target != null && target.protocol < 768 && msg.action.name == "PRESS_SHIFT_KEY") offer(Signal.Exit)
                    return
                }
            }
            if (bridge.isAttack(msg)) return
            val editor = window
            val consume = when (msg) {
                is ServerboundMovePlayerPacket.Rot,
                is ServerboundSetCarriedItemPacket, is ServerboundPlayerInputPacket,
                is ServerboundPlayerActionPacket -> true
                is ServerboundMovePlayerPacket -> {
                    if (local && !msg.hasRotation() && !msg.hasPosition()) return
                    local
                }
                is ServerboundPlayerAbilitiesPacket -> local
                is ServerboundContainerClickPacket -> bridge.container(msg) == 0 || (bridge.container(msg) == editor && editor >= 0)
                is ServerboundContainerClosePacket -> msg.containerId == editor && editor >= 0
                is ServerboundRenameItemPacket -> editor >= 0
                is ServerboundUseItemPacket, is ServerboundUseItemOnPacket -> true
                is ServerboundInteractPacket -> return
                is ServerboundSetCreativeModeSlotPacket -> true
                else -> bridge.isSwing(msg)
            }
            if (!consume) ctx.fireChannelRead(msg) else decode(msg)
        }
    }

    private fun decode(msg: Any) {
        when (msg) {
            is ServerboundMovePlayerPacket -> {
                if (msg.hasPosition() && anchor?.contains(msg.getX(0.0),msg.getY(0.0),msg.getZ(0.0)) == false) offer(Signal.Repair)
                if (msg.hasRotation()) offer(Signal.Look(msg.getYRot(0f),msg.getXRot(0f)))
            }
            is ServerboundPlayerAbilitiesPacket -> offer(Signal.Repair)
            is ServerboundContainerClickPacket -> offer(Signal.Window(bridge.container(msg),true))
            is ServerboundContainerClosePacket -> offer(Signal.Window(msg.containerId,false))
            is ServerboundSetCreativeModeSlotPacket -> offer(Signal.Window(0,true))
            is ServerboundRenameItemPacket -> offer(Signal.Rename(msg.name))
            is ServerboundUseItemOnPacket -> acknowledge(bridge.sequence(msg))
            is ServerboundUseItemPacket -> {
                acknowledge(bridge.sequence(msg))
                if (bridge.offhand(msg) && !offhand.isEmpty) {
                    val look = if (target != null && target.protocol >= 767) Signal.Look(bridge.yaw(msg),bridge.pitch(msg)) else null
                    offer(Signal.Use(look))
                }
            }
            is ServerboundPlayerInputPacket -> offer(Signal.Keys(msg.input().shift(),msg.input().jump()))
            is ServerboundPlayerActionPacket -> {
                acknowledge(msg.sequence)
                when (msg.action) {
                    ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM -> offer(Signal.Release)
                    ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND -> offer(Signal.Exit)
                    ServerboundPlayerActionPacket.Action.DROP_ITEM, ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS -> offer(Signal.Drop)
                    else -> Unit
                }
            }
            is ServerboundSetCarriedItemPacket -> offer(Signal.Slot(msg.slot))
            else -> if (bridge.mainHandClick(msg)) offer(Signal.Click)
        }
    }

    override fun updateArm(hidden: Boolean) {
        val actual = owner.entityData.get(flags)
        if (hidden && actual == lastFlags) return
        lastFlags = actual
        val value = if (hidden) (actual.toInt() or 0x20).toByte() else actual
        connection.send(ClientboundSetEntityDataPacket(owner.id, listOf(SynchedEntityData.DataValue.create(flags, value))))
    }

    override fun maskHands() {
        if (local) {
            // The free-look stage still has a vanilla hotbar. Hide its item icons only
            // in this client's inventory. The avatar reads the original server stacks.
            for (slot in 0..8) connection.send(ClientboundSetPlayerInventoryPacket(slot, ItemStack.EMPTY))
        } else connection.send(ClientboundSetPlayerInventoryPacket(lastSlot, ItemStack.EMPTY))
        maskOffhand()
    }

    override fun attach() { pipeline.addBefore("packet_handler", "lensui-$id", channelBridge) }
    override fun detach() {
        closed = true
        if (pipeline.context(channelBridge) != null) pipeline.remove(channelBridge)
    }
    override fun acknowledgeBlock(sequence: Int) { connection.send(ClientboundBlockChangedAckPacket(sequence)) }

    override fun beginEditor(value: String) {
        val slots = MutableList(39) { ItemStack.EMPTY }
        slots[0] = ItemStack(Items.PAPER).apply { set(DataComponents.CUSTOM_NAME, Component.literal(value)) }
        slots[2] = ItemStack(Items.EMERALD).apply { set(DataComponents.CUSTOM_NAME, Component.literal("应用输入")) }
        window = owner.nextContainerCounter()
        stage.beginEditor(
            ClientboundOpenScreenPacket(window, MenuType.ANVIL, Component.literal("输入 · 点槽位应用 / Esc 取消")),
            bridge.content(window, 0, slots, ItemStack.EMPTY)
        )
    }

    override fun endEditor(window: Int, apply: Boolean, pointer: Pointer) {
        stage.endEditor(if (apply) ClientboundContainerClosePacket(window) else null,pointer)
    }
    override fun closeEditor(window: Int) { connection.send(ClientboundContainerClosePacket(window)) }

    override fun rotate(edge: EdgeCorrection, pointer: Pointer) {
        val (yaw,pitch) = edge
        connection.send(if (bridge.relativeRotation) bridge.rotate(yaw ?: 0f,pitch ?: 0f,yaw == null,pitch == null)
            else bridge.rotate(yaw ?: pointer.viewYaw,pitch ?: pointer.viewPitch))
    }

    override fun resetLook(reset: Boolean) {
        if (bridge.relativeRotation || reset) connection.send(bridge.rotate(0f,0f,!reset,!reset))
    }

    override fun changeSlot() {
        if (!local) connection.send(ClientboundSetPlayerInventoryPacket(lastSlot,owner.inventory.getItem(lastSlot).copy()))
    }

    override fun restoreHands() {
        val slots = if (local) 0..8 else lastSlot..lastSlot
        for (slot in slots) connection.send(ClientboundSetPlayerInventoryPacket(slot,owner.inventory.getItem(slot).copy()))
        connection.send(ClientboundSetPlayerInventoryPacket(40,owner.offhandItem.copy()))
        connection.send(ClientboundSetHeldSlotPacket(player.inventory.heldItemSlot))
    }

    override fun restoreRotation() {
        if (local) connection.internalTeleport(net.minecraft.world.entity.PositionMoveRotation(
            owner.position(), net.minecraft.world.phys.Vec3.ZERO, owner.yRot, owner.xRot), emptySet())
        else connection.send(bridge.rotate(owner.yRot,owner.xRot))
    }
}
