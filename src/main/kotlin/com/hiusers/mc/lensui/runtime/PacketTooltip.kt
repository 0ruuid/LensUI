@file:Suppress("DEPRECATION")
package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.core.Pointer
import com.hiusers.mc.lensui.core.pointerTooltipBox
import com.hiusers.mc.lensui.core.vanillaAdvance
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.TranslatableComponent
import net.kyori.adventure.text.format.NamedTextColor
import com.github.retrooper.packetevents.protocol.component.ComponentTypes
import com.hiusers.mc.lensui.LensPlugin
import io.github.retrooper.packetevents.util.SpigotConversionUtil
import org.bukkit.ChatColor
import org.bukkit.inventory.ItemFlag
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import kotlin.math.ceil

private val paperTooltip = ItemStack::class.java.methods.any { it.name == "computeTooltipLines" }

internal fun packetTooltip(stack: ItemStack, player: Player): List<Component> {
    if (paperTooltip) return PaperTooltip.lines(stack,player)
    val meta = stack.itemMeta
    val item = if (!LensPlugin.serverTarget.inverseView) SpigotConversionUtil.fromBukkitItemStack(stack) else null
    val title = item?.getComponent(ComponentTypes.CUSTOM_NAME)?.orElse(null)
        ?: item?.getComponent(ComponentTypes.ITEM_NAME)?.orElse(null)
        ?: if (meta != null && meta.hasDisplayName()) Component.text(ChatColor.stripColor(meta.displayName).orEmpty())
        else Component.translatable(stack.translationKey)
    return buildList {
        add(title)
        if (meta?.hasItemFlag(ItemFlag.HIDE_ENCHANTS) != true) stack.enchantments.forEach { (type, level) ->
            val key = type.key
            add(Component.translatable("enchantment.${key.namespace}.${key.key}")
                .append(Component.text(" $level")).color(NamedTextColor.GRAY))
        }
        val lore = item?.getComponent(ComponentTypes.LORE)?.orElse(null)?.lines
        if (lore != null) addAll(lore)
        else meta?.lore?.forEach { add(Component.text(ChatColor.stripColor(it).orEmpty())) }
    }
}

private object PaperTooltip {
    fun lines(stack: ItemStack, player: Player): List<Component> {
        val context = io.papermc.paper.inventory.tooltip.TooltipContext.create(false,
            player.gameMode == org.bukkit.GameMode.CREATIVE)
        return stack.clone().computeTooltipLines(context, player)
    }
}

/** Keep translations on the client. Estimate the bounds only for edge avoidance. */
internal fun PacketStage.tooltip(lines: List<Component>, size: Double, pointer: Pointer): (() -> Unit)? {
    if (lines.isEmpty()) return null
    fun width(part: Component): Int {
        val own = when (part) {
            is TextComponent -> part.content().codePoints().toArray().sumOf(::vanillaAdvance)
            is TranslatableComponent -> 100
            else -> 0
        }
        return own + part.children().sumOf(::width)
    }
    val visible = lines.take((246 / (10 * size)).toInt().coerceAtLeast(1))
    val w = visible.maxOf(::width).coerceAtMost(320)
    val h = visible.size * 10
    // Adventure 4 and 5 expose different JVM return types for Builder.build().
    // Use the shared Component.children(List) signature, preserving rich item lines.
    val root: Component = Component.empty()
    val content = root.children(buildList<Component> {
        if (local) add(Component.text(" \n"))
        visible.forEachIndexed { i, line ->
            if (i != 0) add(Component.newline())
            add(Component.space())
            add(line)
            add(Component.space())
        }
        if (local) add(Component.text("\n "))
    })
    return {
        val box = pointerTooltipBox(pointer,ceil((w+6)*size).toInt(),ceil((h+4)*size).toInt())
        tooltipText(content,box.cx - 0.5*size,box.y + (h + if (local) 7 else -5)*size,size,328)
    }
}
