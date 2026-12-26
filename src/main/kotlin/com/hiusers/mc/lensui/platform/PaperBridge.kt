package com.hiusers.mc.lensui.platform

import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FormattedText.StyledContentConsumer
import net.minecraft.network.chat.Style
import net.minecraft.network.protocol.game.*
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import com.mojang.math.Transformation
import net.minecraft.core.NonNullList
import net.minecraft.core.component.DataComponents
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import org.joml.Vector3f
import org.joml.Quaternionf
import net.minecraft.world.item.ItemStack
import org.bukkit.craftbukkit.inventory.CraftItemStack
import org.bukkit.inventory.ItemStack as BukkitItem

/**
 * Resolve the small set of unstable Mojang symbols once, before opening any session.
 * Never link a packet class missing on another supported server into a Netty handler.
 */
internal class PaperBridge(val target: MinecraftTarget) {
    private val types = when (target) {
        MinecraftTarget.V262, MinecraftTarget.V263, MinecraftTarget.V264 -> Class.forName("net.minecraft.world.entity.EntityTypes")
        else -> EntityType::class.java
    }
    private val recordPackets = target == MinecraftTarget.V263 || target == MinecraftTarget.V264

    @Suppress("UNCHECKED_CAST")
    private fun <T : Entity> type(name: String) = types.getField(name).get(null) as EntityType<T>

    val text = type<Display.TextDisplay>("TEXT_DISPLAY")
    val item = type<Display.ItemDisplay>("ITEM_DISPLAY")
    val mannequin = if (target.mannequin) type<Entity>("MANNEQUIN") else null
    val player = type<Entity>("PLAYER")

    private fun packet(name: String) = Class.forName("net.minecraft.network.protocol.game.Serverbound${name}Packet")
    private val click = packet(if (recordPackets) "Punch" else "Swing")
    private val swingHand = if (recordPackets) null else click.getMethod("getHand")
    private val attack = if (target.protocol <= 774) null else packet("Attack")

    fun isAttack(message: Any) = message.javaClass == attack
    fun isSwing(message: Any) = message.javaClass == click
    fun mainHandClick(message: Any) = isSwing(message) &&
        (swingHand == null || swingHand.invoke(message) == InteractionHand.MAIN_HAND)

    private fun Class<*>.accessor(name: String) =
        getMethod(if (recordPackets) name else "get" + name.replaceFirstChar(Char::uppercaseChar))

    private val teleport = ServerboundAcceptTeleportationPacket::class.java.accessor("id")
    private val motion = ClientboundSetEntityMotionPacket::class.java.getMethod(
        if (target.protocol <= 774) "getId" else "id")
    private val use = ServerboundUseItemPacket::class.java
    private val sequence = use.accessor("sequence")
    private val blockSequence = ServerboundUseItemOnPacket::class.java.accessor("sequence")
    private val hand = use.accessor("hand")
    private val yaw = use.accessor("yRot")
    private val pitch = use.accessor("xRot")

    fun teleportId(p: ServerboundAcceptTeleportationPacket) = teleport.invoke(p) as Int
    fun motionId(p: ClientboundSetEntityMotionPacket) = motion.invoke(p) as Int
    fun sequence(p: ServerboundUseItemPacket) = sequence.invoke(p) as Int
    fun sequence(p: ServerboundUseItemOnPacket) = blockSequence.invoke(p) as Int
    fun offhand(p: ServerboundUseItemPacket) = hand.invoke(p) == InteractionHand.OFF_HAND
    fun yaw(p: ServerboundUseItemPacket) = yaw.invoke(p) as Float
    fun pitch(p: ServerboundUseItemPacket) = pitch.invoke(p) as Float

    private val mirror = CraftItemStack::class.java.getMethod(
        if (recordPackets) "asBukkitMirror" else "asCraftMirror", ItemStack::class.java)
    fun copyForTooltip(stack: ItemStack) = mirror.invoke(null, stack.copy()) as BukkitItem

    private val visit = Component::class.java.getMethod(
        if (target == MinecraftTarget.V264) "visitWithoutResult" else "visit",
        StyledContentConsumer::class.java, Style::class.java)

    fun visitStyled(component: Component, consumer: StyledContentConsumer<Void>) {
        visit.invoke(component, consumer, Style.EMPTY)
    }
    private val oldest = target.protocol <= 769
    private val world = ServerPlayer::class.java.getMethod(if (target.protocol <= 770) "serverLevel" else "level")
    fun level(owner: ServerPlayer) = world.invoke(owner) as ServerLevel
    private val move = Entity::class.java.getMethod(if (oldest) "moveTo" else "snapTo",
        Vec3::class.java, Float::class.java, Float::class.java)
    fun place(entity: Entity, pos: Vec3, yaw: Float) { move.invoke(entity, pos, yaw, 0f) }

    private val transform = Transformation::class.java.constructors.single { it.parameterCount == 4 }
    fun transform(offset: Vector3f, scale: Vector3f, rotation: Quaternionf? = null) =
        transform.newInstance(offset, null, scale, rotation) as Transformation

    private val identifier = Class.forName("net.minecraft.resources." + if (target.legacyClock) "ResourceLocation" else "Identifier")
    private val parse = identifier.getMethod("parse", String::class.java)
    fun identifier(value: String): Any = parse.invoke(null, value)
    private val fontType = if (target.mannequin) Class.forName("net.minecraft.network.chat.FontDescription") else identifier
    private val fontResource = if (target.mannequin)
        Class.forName("net.minecraft.network.chat.FontDescription\$Resource").getConstructor(identifier) else null
    private val withFont = Style::class.java.getMethod("withFont", fontType)
    fun font(value: String): Style {
        val id = identifier(value)
        return withFont.invoke(Style.EMPTY, fontResource?.newInstance(id) ?: id) as Style
    }

    @Suppress("UNCHECKED_CAST")
    fun panModel(stack: ItemStack) {
        stack.set(DataComponents.ITEM_MODEL as net.minecraft.core.component.DataComponentType<Any>, identifier("lensui:pan_handle"))
        if (!target.legacyClock) ModernUse.configure(stack)
    }

    private val rotation = ClientboundPlayerRotationPacket::class.java.constructors.single { it.parameterCount >= 2 }
    val relativeRotation = rotation.parameterCount == 4
    fun rotate(yaw: Float, pitch: Float, relativeYaw: Boolean = false, relativePitch: Boolean = false) =
        (if (relativeRotation) rotation.newInstance(yaw,relativeYaw,pitch,relativePitch)
        else rotation.newInstance(yaw,pitch)) as ClientboundPlayerRotationPacket

    private val clickId = ServerboundContainerClickPacket::class.java.getMethod(if (oldest) "getContainerId" else "containerId")
    fun container(p: ServerboundContainerClickPacket) = clickId.invoke(p) as Int

    private val contents = ClientboundContainerSetContentPacket::class.java
    private val contentConstructor = contents.constructors.single { it.parameterCount == 4 }
    private val fields = listOf("ContainerId","StateId","Items","CarriedItem").map {
        contents.getMethod(if (oldest) "get$it" else it.replaceFirstChar(Char::lowercaseChar))
    }
    fun content(id: Int, state: Int, items: List<ItemStack>, carried: ItemStack): ClientboundContainerSetContentPacket {
        val list = if (oldest) NonNullList.create<ItemStack>().apply { addAll(items) } else items
        return contentConstructor.newInstance(id, state, list, carried) as ClientboundContainerSetContentPacket
    }
    @Suppress("UNCHECKED_CAST")
    fun mask(p: ClientboundContainerSetContentPacket, offhand: ItemStack): ClientboundContainerSetContentPacket {
        if (fields[0].invoke(p) != 0) return p
        val items = fields[2].invoke(p) as List<ItemStack>
        return content(0,fields[1].invoke(p) as Int, items.mapIndexed { index, item ->
            when (index) { 45 -> offhand; in 36..44 -> ItemStack.EMPTY; else -> item }
        },fields[3].invoke(p) as ItemStack)
    }

    private val clock = ClientboundSetTimePacket::class.java.constructors.single { it.parameterCount >= 2 }
    @Suppress("DEPRECATION") // 1.21.x still uses DO_DAYLIGHT_CYCLE.
    fun time(owner: ServerPlayer, ticks: Long): ClientboundSetTimePacket {
        if (clock.parameterCount == 2) return ModernClock.packet(level(owner),owner,ticks)
        val p = owner.bukkitEntity
        val running = p.isPlayerTimeRelative && p.world.getGameRuleValue(org.bukkit.GameRule.DO_DAYLIGHT_CYCLE) != false
        return clock.newInstance(ticks, p.playerTime, running) as ClientboundSetTimePacket
    }
}

/** Preserve the player's actual day clocks. ViaBackwards derives day time from elapsed game
 * ticks when the map is empty, which would otherwise advance the sky by the marker delta. */
private object ModernClock {
    fun packet(level: ServerLevel, owner: ServerPlayer, ticks: Long): ClientboundSetTimePacket {
        val clocks = level.clockManager().createFullSyncPacket(owner).clockUpdates
        return ClientboundSetTimePacket(ticks,clocks)
    }
}

private object ModernUse {
    fun configure(stack: ItemStack) {
        stack.set(DataComponents.USE_EFFECTS, net.minecraft.world.item.component.UseEffects(true,false,1f))
    }
}
