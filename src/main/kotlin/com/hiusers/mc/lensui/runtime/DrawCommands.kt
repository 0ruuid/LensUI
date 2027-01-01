package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.assets.Piece
import com.hiusers.mc.lensui.core.*

internal data class Caret(val box: Rect, val depth: Double, val alpha: Double)
internal data class ComponentDraw(val commands: List<DrawCommand>, val caret: Caret?)

internal enum class LocalHover { NONE, FACE, OUTLINE }

internal sealed interface DrawCommand {
    data class Panel(val key: String, val box: Box, val rgb: Int, val depth: Double,
                     val feedback: LocalHover, val surface: String, val bounds: Rect?) : DrawCommand
    data class Text(val key: String, val text: String, val x: Double, val y: Double, val rgb: Int,
                    val size: Double, val depth: Double, val font: String?, val bold: Boolean,
                    val translate: Boolean, val runs: List<TextRun> = emptyList()) : DrawCommand
    data class Bitmap(val key: String, val box: Rect, val clip: Rect, val piece: Piece, val depth: Double) : DrawCommand
    data class Item(val key: String, val bounds: Rect, val material: String, val depth: Double,
                    val visual: Visual?, val clip: StageClip?) : DrawCommand
    data class Avatar(val box: Box, val key: String, val depth: Double, val chest: String?, val look: Appearance) : DrawCommand
}

internal class DrawCommands {
    private val commands = mutableListOf<DrawCommand>()

    fun panel(key: String, box: Box, rgb: Int, z: Double, feedback: LocalHover = LocalHover.NONE,
              surface: String = "raised", bounds: Rect? = null) {
        commands += DrawCommand.Panel(key, box, rgb, z, feedback, surface, bounds)
    }

    fun label(key: String, text: String, x: Double, y: Double, rgb: Int, size: Double, z: Double,
              font: String? = null, bold: Boolean = false) {
        commands += DrawCommand.Text(key, text, x, y, rgb, size, z, font, bold, false)
    }

    fun line(key: String, line: TextLine, color: Int, size: Double, depth: Double, font: String?, bold: Boolean) {
        if (line.runs.isEmpty()) return
        val first = line.runs.first()
        if (line.runs.size == 1) label(key,line.text,line.x,line.y,first.color ?: color,size,depth,font,first.bold ?: bold)
        else commands += DrawCommand.Text(key,line.text,line.x,line.y,color,size,depth,font,bold,false,line.runs)
    }

    fun translatedLabel(key: String, text: String, x: Double, y: Double, rgb: Int, size: Double, z: Double,
                        font: String?, bold: Boolean) {
        commands += DrawCommand.Text(key, text, x, y, rgb, size, z, font, bold, true)
    }

    fun image(key: String, box: Rect, clip: Rect, piece: Piece, depth: Double) {
        commands += DrawCommand.Bitmap(key, box, clip, piece, depth)
    }

    fun treeItem(key: String, bounds: Rect, material: String, depth: Double, visual: Visual?, clip: StageClip?) {
        commands += DrawCommand.Item(key, bounds, material, depth, visual, clip)
    }

    fun avatar(box: Box, key: String, depth: Double, chest: String?, look: Appearance) {
        commands += DrawCommand.Avatar(box, key, depth, chest, look)
    }

    fun finish(caret: Caret? = null) = ComponentDraw(commands.toList(), caret)
}
