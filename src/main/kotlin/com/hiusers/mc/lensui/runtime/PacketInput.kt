package com.hiusers.mc.lensui.runtime

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.protocol.player.User
import java.util.concurrent.ConcurrentHashMap
import com.github.retrooper.packetevents.protocol.component.ComponentTypes
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemConsumable
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemModel
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemUseEffects
import com.github.retrooper.packetevents.protocol.sound.Sounds
import com.github.retrooper.packetevents.resources.ResourceLocation
import com.hiusers.mc.lensui.platform.TextDisplayMetrics
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChangeGameState.Reason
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
import com.github.retrooper.packetevents.protocol.item.type.ItemType
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound
import com.github.retrooper.packetevents.protocol.nbt.NBTString
import com.google.gson.JsonPrimitive
import org.bukkit.entity.Player

internal class PacketInput(player: Player, config: TreeScreen, target: MinecraftTarget?, metrics: TextDisplayMetrics) : InputPort(player,config) {
    override val stage = PacketStage(player,config,target,metrics)
    private val layout = stage.layout
    private val user = stage.user
    private val ownerId = player.entityId
    private val handle = when {
        !local || config.allNodes.none { it.type == Kind.CANVAS } -> ItemStack.EMPTY
        !layout.panModel -> ItemStack.builder().type(ItemTypes.SHIELD).amount(1).build()
        else -> ItemStack.builder().type(ItemTypes.PAPER).amount(1).build().apply {
            setComponent(ComponentTypes.ITEM_MODEL, ItemModel(ResourceLocation("lensui:pan_handle")))
            setComponent(ComponentTypes.CONSUMABLE, ItemConsumable(3600f, ItemConsumable.Animation.NONE,
                Sounds.ENTITY_GENERIC_EAT, false, emptyList()))
            if (layout.useEffects) setComponent(ComponentTypes.USE_EFFECTS, ItemUseEffects(true, false, 1f))
        }
    }
    @Volatile private var offhand = ItemStack.EMPTY
    private var armHidden = false
    // One dispatch per packet, not one listener invocation per open screen.
    companion object Router : PacketListenerAbstract(PacketListenerPriority.HIGH) {
        private val ports = ConcurrentHashMap<User, PacketInput>()
        private val returning = ConcurrentHashMap<User, StageReturn>()

        fun expireReturns() {
            if (returning.isEmpty()) return
            val now = System.nanoTime()
            returning.entries.removeIf { it.value.expired(now) }
        }

        override fun onUserDisconnect(event: UserDisconnectEvent) { returning.remove(event.user) }

        fun start() { PacketEvents.getAPI().eventManager.registerListener(this) }
        fun stop() {
            PacketEvents.getAPI().eventManager.unregisterListener(this)
            ports.clear()
            returning.clear()
        }
        override fun onPacketReceive(event: PacketReceiveEvent) {
            if (event.isCancelled) return
            val user = event.user
            val port = ports[user]
            if (port != null && !port.closed) return port.receive(event)
            // The last client movement often arrives after the close command. Only
            // suppress the exact virtual coordinates, never a real movement or teleport.
            val guard = returning[user] ?: return
            if (guard.expired(System.nanoTime())) {
                returning.remove(user,guard)
                return
            }
            when (event.packetType) {
                Client.PLAYER_POSITION, Client.PLAYER_POSITION_AND_ROTATION -> {
                    val pos = WrapperPlayClientPlayerFlying(event).location
                    if (guard.anchor.contains(pos.x,pos.y,pos.z)) event.isCancelled = true
                    else returning.remove(user,guard)
                }
                Client.TELEPORT_CONFIRM -> {
                    if (WrapperPlayClientTeleportConfirm(event).teleportId == guard.anchor.teleportId)
                        event.isCancelled = true
                }
            }
        }
        override fun onPacketSend(event: PacketSendEvent) {
            if (!event.isCancelled) ports[event.user]?.outgoing(event)
        }
    }

    private fun receive(event: PacketReceiveEvent) {
        if (closed) return
        when (event.packetType) {
            Client.TELEPORT_CONFIRM -> if (!local || WrapperPlayClientTeleportConfirm(event).teleportId != stage.anchor.teleportId) return
            Client.PLAYER_POSITION,Client.PLAYER_POSITION_AND_ROTATION,Client.PLAYER_ROTATION,Client.PLAYER_FLYING -> {
                val move = WrapperPlayClientPlayerFlying(event)
                if (!local && event.packetType != Client.PLAYER_ROTATION) return
                val pos = move.location
                if (move.hasPositionChanged() && !stage.anchor.contains(pos.x,pos.y,pos.z)) offer(Signal.Repair)
                if (move.hasRotationChanged()) offer(Signal.Look(pos.yaw,pos.pitch))
            }
            Client.PUNCH -> offer(Signal.Click)
            Client.ATTACK -> Unit
            Client.PLAYER_INPUT -> WrapperPlayClientPlayerInput(event).let { offer(Signal.Keys(it.isShift,it.isJump)) }
            Client.ANIMATION -> if (WrapperPlayClientAnimation(event).hand == InteractionHand.MAIN_HAND) offer(Signal.Click)
            Client.PLAYER_ABILITIES -> if (local) offer(Signal.Repair) else return
            Client.HELD_ITEM_CHANGE -> offer(Signal.Slot(WrapperPlayClientHeldItemChange(event).slot))
            Client.ENTITY_ACTION -> if (WrapperPlayClientEntityAction(event).action ==
                WrapperPlayClientEntityAction.Action.START_SNEAKING) offer(Signal.Exit)
            Client.USE_ITEM -> {
                val use = WrapperPlayClientUseItem(event)
                acknowledge(use.sequence)
                if (use.hand == InteractionHand.OFF_HAND && !offhand.isEmpty) offer(Signal.Use(
                    if (layout.useAngles) Signal.Look(use.yaw, use.pitch) else null))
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

    private fun outgoing(event: PacketSendEvent) {
        if (closed) return
        if (!local) return
        when (event.packetType) {
            // Folia teleportAsync may send a correction without a Bukkit teleport
            // event, even at identical coordinates. The server now owns the view.
            Server.PLAYER_POSITION_AND_LOOK -> {
                if (WrapperPlayServerPlayerPositionAndLook(event).teleportId >= 0) serverRelocated = true
            }
            // Inventory updates may reset the client's selection. This changes
            // the baseline only; it is never an incoming wheel gesture.
            Server.HELD_ITEM_CHANGE -> offer(Signal.SlotSync(WrapperPlayServerHeldItemChange(event).slot))
            Server.CHANGE_GAME_STATE -> WrapperPlayServerChangeGameState(event).apply {
                when (reason) {
                    Reason.BEGIN_RAINING, Reason.END_RAINING, Reason.RAIN_LEVEL_CHANGE -> {
                        reason = Reason.RAIN_LEVEL_CHANGE
                        value = 0f
                    }
                    Reason.THUNDER_LEVEL_CHANGE -> value = 0f
                    else -> Unit
                }
            }
            Server.ENTITY_METADATA -> WrapperPlayServerEntityMetadata(event).apply {
                if (entityId == ownerId) entityMetadata = entityMetadata.map { field ->
                    when (field.index) {
                        0 -> EntityData(0,BYTE,((field.value as Byte).toInt() or 32).toByte())
                        5 -> EntityData(5,com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes.BOOLEAN,true)
                        else -> field
                    }
                }
            }
            Server.SET_PLAYER_INVENTORY -> WrapperPlayServerSetPlayerInventory(event).apply {
                if (slot in 0..8 || slot == 40) stack = if (slot == 40) offhand else ItemStack.EMPTY
            }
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

    override fun attach() {
        check(ports.putIfAbsent(user,this) == null)
        returning.remove(user)
    }

    override fun detach() {
        if (local && ports[user] === this) returning[user] = StageReturn(stage.anchor,System.nanoTime())
        closed = true
        ports.remove(user,this)
    }
    override fun acknowledgeBlock(sequence: Int) = stage.send(WrapperPlayServerAcknowledgeBlockChanges(sequence))
    override fun maskHands() {
        for (slot in (if (local) 0..8 else lastSlot..lastSlot)) {
            if (layout.input) stage.send(WrapperPlayServerSetPlayerInventory(slot,ItemStack.EMPTY))
            else stage.send(WrapperPlayServerSetSlot(0,0,slot+36,ItemStack.EMPTY))
        }
        maskOffhand()
    }
    override fun maskOffhand() {
        offhand = if (canvas) handle else ItemStack.EMPTY
        if (layout.input) stage.send(WrapperPlayServerSetPlayerInventory(40,offhand))
        else stage.send(WrapperPlayServerSetSlot(0,0,45,offhand))
    }
    override fun changeSlot() {
        if (!local) {
            val item = player.inventory.getItem(lastSlot)
            stage.send(WrapperPlayServerSetPlayerInventory(lastSlot,
                if (item == null) ItemStack.EMPTY else SpigotConversionUtil.fromBukkitItemStack(item)))
        }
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

    private var nextEditor = 111
    override fun beginEditor(value: String) {
        // An empty Bukkit display name removes the component on Spigot, making
        // the anvil prefill the translated material name instead of an empty field.
        fun item(type: ItemType, name: String): ItemStack {
            val builder = ItemStack.builder().type(type).amount(1)
            if (layout.itemComponents) builder.component(ComponentTypes.CUSTOM_NAME,Component.text(name))
            else builder.nbt("display",NBTCompound().apply {
                setTag("Name",NBTString(JsonPrimitive(name).toString()))
            })
            return builder.build()
        }
        val slots = MutableList(39) { ItemStack.EMPTY }
        slots[0] = item(ItemTypes.PAPER,value)
        slots[2] = item(ItemTypes.EMERALD,if (local) "" else "应用输入")
        window = nextEditor
        nextEditor = if (nextEditor == 126) 111 else nextEditor + 1
        stage.edit(true)
        val title = if (local) Component.empty() else Component.text("输入 · 点槽位应用 / Esc 取消")
        stage.write(WrapperPlayServerOpenWindow(window,layout.anvil,title))
        stage.write(WrapperPlayServerWindowItems(window,0,slots,ItemStack.EMPTY))
    }
    override fun endEditor(window: Int, apply: Boolean, pointer: Pointer) {
        if (apply) stage.write(WrapperPlayServerCloseWindow(window))
        if (local) stage.write(look(pointer.viewYaw,pointer.viewPitch))
        stage.edit(false)
    }
    override fun closeEditor(window: Int) = stage.send(WrapperPlayServerCloseWindow(window))
    private fun look(yaw: Float,pitch: Float) =
        if (layout.input) WrapperPlayServerPlayerRotation(yaw,pitch)
        else WrapperPlayServerPlayerPositionAndLook(
        Vector3d(0.0,0.0,0.0),yaw,pitch,7.toByte(),stage.anchor.teleportId)
    override fun rotate(edge: EdgeCorrection,pointer: Pointer) {
        val (yaw, pitch) = edge
        stage.send(if (layout.relativeRotation)
            WrapperPlayServerPlayerRotation(yaw ?: 0f, yaw == null, pitch ?: 0f, pitch == null)
        else look(pointer.viewYaw,pointer.viewPitch))
    }
    override fun resetLook(reset: Boolean) {
        if (reset) stage.send(look(0f,0f))
    }
    override fun restoreRotation() {
        val loc = player.location
        if (!local) return stage.send(look(loc.yaw,loc.pitch))
        stage.send(WrapperPlayServerPlayerPositionAndLook(Vector3d(loc.x,loc.y,loc.z),loc.yaw,loc.pitch,0.toByte(),stage.anchor.teleportId))
    }
}
