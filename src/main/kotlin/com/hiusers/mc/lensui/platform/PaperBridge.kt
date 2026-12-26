package com.hiusers.mc.lensui.platform

import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FormattedText.StyledContentConsumer
import net.minecraft.network.chat.Style
import net.minecraft.network.protocol.game.*
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.decoration.Mannequin
import net.minecraft.world.item.ItemStack
import org.bukkit.craftbukkit.inventory.CraftItemStack
import org.bukkit.inventory.ItemStack as BukkitItem

/**
 * Resolve the small set of unstable Mojang symbols once, before opening any session.
 * Never link a packet class missing on another supported server into a Netty handler.
 */
internal class PaperBridge(val target: MinecraftTarget) {
    private val types = when (target) {
        MinecraftTarget.V12111, MinecraftTarget.V261 -> EntityType::class.java
        else -> Class.forName("net.minecraft.world.entity.EntityTypes")
    }
    private val recordPackets = target == MinecraftTarget.V263 || target == MinecraftTarget.V264

    @Suppress("UNCHECKED_CAST")
    private fun <T : Entity> type(name: String) = types.getField(name).get(null) as EntityType<T>

    val text = type<Display.TextDisplay>("TEXT_DISPLAY")
    val item = type<Display.ItemDisplay>("ITEM_DISPLAY")
    val mannequin = type<Mannequin>("MANNEQUIN")

    private fun packet(name: String) = Class.forName("net.minecraft.network.protocol.game.Serverbound${name}Packet")
    private val click = packet(if (recordPackets) "Punch" else "Swing")
    private val swingHand = if (recordPackets) null else click.getMethod("getHand")
    private val attack = if (target == MinecraftTarget.V12111) null else packet("Attack")

    fun isAttack(message: Any) = message.javaClass == attack
    fun isSwing(message: Any) = message.javaClass == click
    fun mainHandClick(message: Any) = isSwing(message) &&
        (swingHand == null || swingHand.invoke(message) == InteractionHand.MAIN_HAND)

    private fun Class<*>.accessor(name: String) =
        getMethod(if (recordPackets) name else "get" + name.replaceFirstChar(Char::uppercaseChar))

    private val teleport = ServerboundAcceptTeleportationPacket::class.java.accessor("id")
    private val motion = ClientboundSetEntityMotionPacket::class.java.getMethod(
        if (target == MinecraftTarget.V12111) "getId" else "id")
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
}
