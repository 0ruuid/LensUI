package com.hiusers.mc.lensui.runtime

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.*
import com.github.retrooper.packetevents.protocol.entity.data.EntityData
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes.BYTE
import com.github.retrooper.packetevents.protocol.item.ItemStack
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Client
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server
import com.github.retrooper.packetevents.protocol.player.DiggingAction
import com.github.retrooper.packetevents.protocol.player.InteractionHand
import com.github.retrooper.packetevents.util.Vector3d
import com.github.retrooper.packetevents.wrapper.play.client.*
import com.github.retrooper.packetevents.wrapper.play.server.*
import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.platform.MinecraftTarget
import io.github.retrooper.packetevents.util.SpigotConversionUtil
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.entity.Player

internal class ClassicInput(player: Player,config: TreeScreen,target: MinecraftTarget?) : InputPort(player,config) {
    override val stage = ClassicStage(player,config,target)
    private val user = stage.user
    private val events = PacketEvents.getAPI().eventManager
    private val ownerId = player.entityId
    private val shield = ItemStack.builder().type(ItemTypes.SHIELD).amount(1).build()
    @Volatile private var offhand = ItemStack.EMPTY
    private var armHidden = false
    private val listener = object : PacketListenerAbstract(PacketListenerPriority.HIGH) {
        override fun onPacketReceive(event: PacketReceiveEvent) {
            if (closed || event.user !== user || event.isCancelled) return
            when (event.packetType) {
                Client.TELEPORT_CONFIRM -> if (WrapperPlayClientTeleportConfirm(event).teleportId != stage.anchor.teleportId) return
                Client.PLAYER_POSITION,Client.PLAYER_POSITION_AND_ROTATION,Client.PLAYER_ROTATION,Client.PLAYER_FLYING -> {
                    val move = WrapperPlayClientPlayerFlying(event)
                    val pos = move.location
                    if (move.hasPositionChanged() && !stage.anchor.contains(pos.x,pos.y,pos.z)) offer(Signal.Repair)
                    if (move.hasRotationChanged()) offer(Signal.Look(pos.yaw,pos.pitch))
                }
                Client.ANIMATION -> if (WrapperPlayClientAnimation(event).hand == InteractionHand.MAIN_HAND) offer(Signal.Click)
                Client.PLAYER_ABILITIES -> offer(Signal.Repair)
                Client.HELD_ITEM_CHANGE -> offer(Signal.Slot(WrapperPlayClientHeldItemChange(event).slot))
                Client.ENTITY_ACTION -> if (WrapperPlayClientEntityAction(event).action ==
                    WrapperPlayClientEntityAction.Action.START_SNEAKING) offer(Signal.Exit)
                Client.USE_ITEM -> {
                    val use = WrapperPlayClientUseItem(event)
                    acknowledge(use.sequence)
                    if (use.hand == InteractionHand.OFF_HAND && !offhand.isEmpty) offer(Signal.Use(null))
                }
                Client.PLAYER_BLOCK_PLACEMENT -> acknowledge(WrapperPlayClientPlayerBlockPlacement(event).sequence)
                Client.PLAYER_DIGGING -> {
                    val dig = WrapperPlayClientPlayerDigging(event)
                    acknowledge(dig.sequence)
                    when (dig.action) {
                        DiggingAction.RELEASE_USE_ITEM -> offer(Signal.Release)
                        DiggingAction.SWAP_ITEM_WITH_OFFHAND -> offer(Signal.Exit)
                        DiggingAction.DROP_ITEM,DiggingAction.DROP_ITEM_STACK -> offer(Signal.Drop)
                        else -> Unit
                    }
                }
                Client.NAME_ITEM -> if (window >= 0) offer(Signal.Rename(WrapperPlayClientNameItem(event).itemName)) else return
                Client.CLICK_WINDOW -> {
                    val id = WrapperPlayClientClickWindow(event).windowId
                    if (id != 0 && id != window) return
                    offer(Signal.Window(id,true))
                }
                Client.CLOSE_WINDOW -> {
                    val id = WrapperPlayClientCloseWindow(event).windowId
                    if (id != window) return
                    offer(Signal.Window(id,false))
                }
                Client.CREATIVE_INVENTORY_ACTION -> offer(Signal.Window(0,true))
                Client.INTERACT_ENTITY -> Unit
                else -> return
            }
            event.isCancelled = true
        }

        override fun onPacketSend(event: PacketSendEvent) {
            if (closed || event.user !== user || event.isCancelled) return
            when (event.packetType) {
                Server.TIME_UPDATE -> stage.marker?.let { WrapperPlayServerTimeUpdate(event).worldAge = it }
                Server.ENTITY_VELOCITY -> if (WrapperPlayServerEntityVelocity(event).entityId == ownerId) event.isCancelled = true
                Server.PLAYER_ABILITIES -> WrapperPlayServerPlayerAbilities(event).apply {
                    isFlying = true
                    isFlightAllowed = false
                    flySpeed = 0f
                }
                Server.SET_SLOT -> WrapperPlayServerSetSlot(event).apply {
                    if (windowId == 0 && slot in 36..45) item = if (slot == 45) offhand else ItemStack.EMPTY
                }
                Server.WINDOW_ITEMS -> WrapperPlayServerWindowItems(event).apply {
                    if (windowId == 0) items = items.mapIndexed { index, it ->
                        when (index) { 45 -> offhand; in 36..44 -> ItemStack.EMPTY; else -> it }
                    }
                }
            }
        }
    }

    override fun attach() { events.registerListener(listener) }
    override fun detach() { closed = true; events.unregisterListener(listener) }
    override fun acknowledgeBlock(sequence: Int) = stage.send(WrapperPlayServerAcknowledgeBlockChanges(sequence))
    override fun maskHands() {
        for (slot in 36..44) stage.send(WrapperPlayServerSetSlot(0,0,slot,ItemStack.EMPTY))
        maskOffhand()
    }
    override fun maskOffhand() {
        offhand = if (canvas) shield else ItemStack.EMPTY
        stage.send(WrapperPlayServerSetSlot(0,0,45,offhand))
    }
    override fun restoreHands() {
        player.updateInventory()
        stage.send(WrapperPlayServerHeldItemChange(player.inventory.heldItemSlot))
    }
    override fun updateArm(hidden: Boolean) {
        if (armHidden == hidden) return
        armHidden = hidden
        val flags = (if (hidden || player.isInvisible) 32 else 0) or (if (player.isGlowing) 64 else 0) or
            (if (player.isSneaking) 2 else 0) or (if (player.fireTicks > 0) 1 else 0)
        stage.send(WrapperPlayServerEntityMetadata(ownerId,listOf(EntityData(0,BYTE,flags.toByte()))))
    }

    override fun beginEditor(value: String) {
        fun item(material: Material,name: String): ItemStack {
            val stack = org.bukkit.inventory.ItemStack(material)
            stack.editMeta { it.displayName(Component.text(name)) }
            return SpigotConversionUtil.fromBukkitItemStack(stack)
        }
        val slots = MutableList(39) { ItemStack.EMPTY }
        slots[0] = item(Material.PAPER,value)
        slots[2] = item(Material.EMERALD,"应用输入")
        window = 111
        stage.edit(true)
        stage.write(WrapperPlayServerOpenWindow(window,8,Component.text("输入")))
        stage.write(WrapperPlayServerWindowItems(window,0,slots,ItemStack.EMPTY))
    }
    override fun endEditor(window: Int, apply: Boolean, pointer: Pointer) {
        if (apply) stage.write(WrapperPlayServerCloseWindow(window))
        stage.edit(false)
        stage.write(look(pointer.viewYaw,pointer.viewPitch))
    }
    override fun closeEditor(window: Int) = stage.send(WrapperPlayServerCloseWindow(window))
    private fun look(yaw: Float,pitch: Float) = WrapperPlayServerPlayerPositionAndLook(
        Vector3d(0.0,0.0,0.0),yaw,pitch,7.toByte(),stage.anchor.teleportId)
    override fun rotate(edge: EdgeCorrection,pointer: Pointer) = stage.send(look(pointer.viewYaw,pointer.viewPitch))
    override fun restoreRotation() {
        val loc = player.location
        stage.send(WrapperPlayServerPlayerPositionAndLook(Vector3d(loc.x,loc.y,loc.z),loc.yaw,loc.pitch,0.toByte(),stage.anchor.teleportId))
    }
}
