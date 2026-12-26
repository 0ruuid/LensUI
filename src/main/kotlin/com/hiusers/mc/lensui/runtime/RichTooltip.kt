package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.LensPlugin.bridge
import com.hiusers.mc.lensui.core.Pointer
import com.hiusers.mc.lensui.core.pointerTooltipBox
import com.hiusers.mc.lensui.core.vanillaAdvance
import io.papermc.paper.adventure.PaperAdventure
import net.kyori.adventure.text.Component as AdventureComponent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FormattedText.StyledContentConsumer
import net.minecraft.network.chat.Style
import java.util.Optional
import kotlin.math.ceil

private const val TOOLTIP_PADDING = 3

internal class RichTooltip(
    private val text: Component,
    private val size: Double,
    private val width: Int,
    private val height: Int,
    private val lastLineOffset: Double,
    private val lineWidth: Int,
) {
    fun render(stage: Stage, pointer: Pointer) {
        val box = pointerTooltipBox(pointer, width, height)
        val x = if (stage.local) box.cx - 0.5 * size else box.cx
        stage.tooltipText(text, x, box.y + lastLineOffset, size, lineWidth)
    }
}

internal fun prepareRichTooltip(content: List<AdventureComponent>, size: Double, local: Boolean): RichTooltip? {
    if (content.isEmpty()) return null
    val maxWidth = (320 / size).toInt()
    val lineHeight = 10 * size
    val maxLines = ((260 - 10) / lineHeight).toInt()
    val lines = mutableListOf<Pair<Component, Int>>()
    for (part in content) {
        if (lines.size > maxLines) break
        val component = PaperAdventure.asVanilla(part)
        val runs = mutableListOf<Pair<Style, String>>()
        bridge.visitStyled(component, StyledContentConsumer<Void> { style, text ->
            runs += style to text
            Optional.empty()
        })
        val width = runs.sumOf { (style, text) -> text.codePoints().toArray().sumOf { advance(it, style) } }
        if (width <= maxWidth && runs.none { '\n' in it.second }) {
            lines += component to width
        } else {
            // Resolve long or explicitly broken lines into styled runs so the frame can be bounded.
            var row = Component.empty()
            var used = 0
            fun nextLine() {
                lines += row to used
                row = Component.empty()
                used = 0
            }
            for ((style, text) in runs) {
                val buffer = StringBuilder()
                fun flush() {
                    if (buffer.isNotEmpty()) row.append(Component.literal(buffer.toString()).setStyle(style))
                    buffer.clear()
                }
                for (code in text.codePoints().toArray()) {
                    val step = advance(code, style)
                    if (code == '\n'.code || used + step > maxWidth) {
                        flush()
                        nextLine()
                        if (lines.size > maxLines) break
                        if (code == '\n'.code) continue
                    }
                    buffer.appendCodePoint(code)
                    used += step
                }
                if (lines.size > maxLines) break
                flush()
            }
            if (lines.size <= maxLines) nextLine()
        }
    }
    val visible = if (lines.size <= maxLines) lines else
        lines.take(maxLines - 1) + (Component.literal("…") to vanillaAdvance('…'.code))
    val text = Component.empty()
    // Give the shader a larger quad to crop. TextDisplay measures the padding
    // together with the localized lines, so its quad follows the client's font.
    val spacer = if (local) " " else " "
    if (local) text.append(" \n")
    visible.forEachIndexed { i, (line, _) ->
        if (i > 0) text.append("\n")
        text.append(spacer)
        text.append(line)
        text.append(spacer)
    }
    if (local) text.append("\n ")
    val contentWidth = visible.maxOf { it.second }
    val width = if (local) ceil((contentWidth + 2 * TOOLTIP_PADDING) * size).toInt()
        else ceil(contentWidth * size).toInt() + 8
    val extraHeight = if (local) (2 * TOOLTIP_PADDING - 2) * size else 0.0
    val height = ceil(visible.size * lineHeight + extraHeight).toInt()
    // TextDisplay grows upwards from the last line, including when it contains blank lines.
    val topInset = if (local) (TOOLTIP_PADDING - 1) * size else 0.0
    val bottomSpacer = if (local) lineHeight else 0.0
    val lastLineOffset = topInset + (visible.size - 0.5) * lineHeight + bottomSpacer
    return RichTooltip(text, size, width, height, lastLineOffset, maxWidth + 8)
}

private fun advance(code: Int, style: Style) = vanillaAdvance(code) + if (style.isBold) 1 else 0
