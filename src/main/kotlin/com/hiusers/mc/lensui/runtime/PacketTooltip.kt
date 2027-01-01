@file:Suppress("DEPRECATION")
package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.core.TextRun
import com.hiusers.mc.lensui.core.Hint
import com.hiusers.mc.lensui.core.hintBoxes
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.format.TextDecoration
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

private fun estimatedWidth(part: Component): Int {
    val own = when (part) {
        is TextComponent -> part.content().codePoints().toArray().sumOf(::vanillaAdvance)
        is TranslatableComponent -> 100
        else -> 0
    }
    return own + part.children().sumOf(::estimatedWidth)
}

/** Keep translations on the client. Estimate the bounds only for edge avoidance. */
internal fun PacketStage.tooltip(lines: List<Component>, size: Double, pointer: Pointer): (() -> Unit)? {
    if (lines.isEmpty()) return null
    val visible = lines.take((246 / (10 * size)).toInt().coerceAtLeast(1))
    val w = visible.maxOf(::estimatedWidth).coerceAtMost(320)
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

internal fun richLine(runs: List<TextRun>, ink: Int, font: String? = null, bold: Boolean = false): Component {
    val root: Component = Component.empty()
    return root.children(runs.map { part ->
        var text: Component = Component.text(part.text)
        text = text.color(TextColor.color(part.color ?: ink))
        if (part.bold ?: bold) text = text.decorate(TextDecoration.BOLD)
        if (font != null) text = text.font(Key.key(font))
        text
    })
}

/** Keep client translations and item styling. Text, frame and border have distinct
 * keys so comparison panels can disappear independently on the next full flush. */
internal fun PacketStage.cards(hint: Hint, item: StackSnapshot?, rich: TextSnapshot?,
                               message: String?, pointer: Pointer): (() -> Unit)? {
    val compare = hint.comparison as? StackSnapshot ?: materialTooltip(hint.compareMaterial)
    val maxWidth = minOf(hint.width, if (compare == null) 320 else 236)
    val size = hint.size
    val lineLimit = (246 / (10 * size)).toInt().coerceAtLeast(1)
    val glyphLimit = ((maxWidth - 12) / size).toInt()
    val custom = hint.background != null || hint.border != null
    fun card(title: String?, stack: StackSnapshot?, primary: Boolean): List<Component> = buildList {
        fun addText(line: TextRun) {
            for (text in line.text.split('\n')) {
                if (this@buildList.size >= lineLimit) return
                val fitted = com.hiusers.mc.lensui.core.fitLabel(text,glyphLimit) {
                    vanillaAdvance(it) + if (line.bold == true) 1 else 0
                }
                add(richLine(listOf(line.copy(text=fitted)),hint.color))
            }
        }
        if (!title.isNullOrBlank()) addText(TextRun(title,bold=true))
        if (stack != null) addAll(itemTooltip(stack))
        if (primary) {
            hint.lines.forEach(::addText)
            if (rich != null) add(rich.component) else if (!message.isNullOrBlank()) addText(TextRun(message))
        }
    }.take(lineLimit)
    val main = card(hint.title,item ?: materialTooltip(hint.material),true)
    if (main.isEmpty()) return null
    val columns = listOfNotNull(main,compare?.let { card(hint.compareTitle,it,false) }?.takeIf { it.isNotEmpty() })
    val sizes = columns.map { lines ->
        val w = ceil(lines.maxOf(::estimatedWidth) * size).toInt() + 12
        w.coerceIn(32,maxWidth) to (ceil(lines.size * 10 * size).toInt() + 10)
    }
    val contents = columns.map { lines ->
        val root: Component = Component.empty()
        root.children(buildList<Component> {
            if (local && !custom) add(Component.text(" \n"))
            lines.forEachIndexed { i, line ->
                if (i != 0) add(Component.newline())
                add(Component.space())
                add(line)
                add(Component.space())
            }
            if (local && !custom) add(Component.text("\n "))
        })
    }
    return {
        hintBoxes(pointer,sizes).forEachIndexed { i, box ->
            val key = "hint.$i"
            if (custom) {
                val frame = hint.border
                if (frame != null) panel("$key.border",box,frame,1.85,surface="flat")
                val inner = if (frame == null) box else box.copy(x=box.x+1,y=box.y+1,w=box.w-2,h=box.h-2)
                panel("$key.bg",inner,hint.background ?: 0x100611,1.84,surface="flat")
            }
            val baseline = box.y + 5 + (columns[i].size*10 + if (local && !custom) 5 else -5)*size
            tooltipText(contents[i],box.cx - 0.5*size,baseline,size,glyphLimit+8,"$key.text",custom)
        }
    }
}
