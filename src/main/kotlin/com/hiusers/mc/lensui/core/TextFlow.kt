package com.hiusers.mc.lensui.core

import kotlin.math.floor

internal data class TextRun(val text: String, val color: Int? = null, val bold: Boolean? = null)
internal data class TextFlow(val wrap: Boolean, val maxLines: Int, val lineHeight: Int,
                             val valign: String, val ellipsis: Boolean, val runs: List<TextRun>)
internal data class TextLine(val runs: List<TextRun>, val width: Int, val x: Double, val y: Double) {
    val text get() = runs.joinToString("") { it.text }
}
internal data class Paragraph(val lines: List<TextLine>, val clipped: Boolean)

internal fun plainText(value: Any?, path: String, limit: Int = 1024): String {
    require(value is String && value.length <= limit && value.none { (it.isISOControl() && it != '\n') || it.code == 167 }) {
        "$path: invalid text or length > $limit"
    }
    return value
}

internal fun parseRuns(value: Any?, path: String): List<TextRun> {
    if (value == null) return emptyList()
    require(value is List<*> && value.size in 1..32) { "$path: expected 1..32 runs" }
    return value.mapIndexed { i, v ->
        val entry = v.document("$path[$i]")
        require(entry.keys.all { it in setOf("text","color","bold") } &&
            ("bold" !in entry || entry["bold"] is Boolean)) { "$path[$i]: invalid run" }
        TextRun(plainText(entry["text"],"$path[$i].text"),entry["color"]?.let { parseInk(it,path) },entry["bold"] as? Boolean)
    }.also { require(it.sumOf { run -> run.text.length } <= 2048) { "$path: text budget exceeded" } }
}

/** Work in glyph units until the final projection. Word wrapping falls back to
 * grapheme boundaries for CJK, emoji, combining marks and long identifiers. */
internal object Typesetter {
    private val cluster = Regex("""\X""")
    private data class Cell(val text: String, val style: TextRun, val width: Int) {
        val space get() = text.isBlank() && text != "\n"
        val breakAfter get() = space || text == "-" || text.codePointAt(0) >= 0x2e80
    }

    fun layout(n: Node, bounds: Rect, zoom: Double, user: String, clip: Rect = bounds, advance: (Int) -> Int): Paragraph {
        val flow = requireNotNull(n.flow)
        val size = n.size * zoom
        val width = floor((bounds.w - 4) / size).toInt().coerceAtLeast(0)
        val room = (1 + floor((bounds.h / size - 9) / flow.lineHeight).toInt()).coerceIn(0,flow.maxLines)
        val source = flow.runs.ifEmpty { listOf(TextRun(n.text)) }
        val cells = ArrayList<Cell>()
        fun measure(s: String, style: TextRun) = s.codePoints().toArray().sumOf {
            advance(it) + if (style.bold ?: n.bold) 1 else 0
        }
        for (run in source) {
            for (m in cluster.findAll(run.text.replace("{player}",user))) {
                cells.add(Cell(m.value,run,measure(m.value,run)))
            }
        }
        if (room == 0 || width == 0) return Paragraph(emptyList(),cells.isNotEmpty())
        val lines = mutableListOf<List<Cell>>()
        var at = 0
        var clipped = false
        while (at < cells.size && lines.size < room) {
            val start = at
            var used = 0
            var lastBreak = -1
            while (at < cells.size) {
                val c = cells[at]
                if (c.text == "\n" || used + c.width > width) break
                used += c.width
                if (c.breakAfter) lastBreak = at + 1
                at++
            }
            var overflow = false
            if (at < cells.size && cells[at].text != "\n") {
                if (at == start || !flow.wrap) overflow = true
                else if (lastBreak > start && !cells[at].space) at = lastBreak
            }
            var end = at
            while (end > start && cells[end-1].space) end--
            if (overflow) {
                if (flow.wrap) at++ else while (at < cells.size && cells[at].text != "\n") at++
            }
            if (at < cells.size && cells[at].text == "\n") at++
            else while (at < cells.size && cells[at].space) at++
            val line = cells.subList(start,end).toMutableList()
            if (overflow || (at < cells.size && lines.size+1 == room)) {
                clipped = true
                if (flow.ellipsis) {
                    val style = line.lastOrNull()?.style ?: cells[start].style
                    val dot = Cell("…",style,measure("…",style))
                    var span = line.sumOf { it.width }
                    while (line.isNotEmpty() && span + dot.width > width) span -= line.removeAt(line.lastIndex).width
                    if (dot.width <= width) line.add(dot)
                }
            }
            lines.add(line)
        }
        val height = (9 + (lines.size-1)*flow.lineHeight)*size
        val top = bounds.y + when (flow.valign) {
            "top" -> 0.0
            "bottom" -> bounds.h-height
            else -> (bounds.h-height)/2
        }
        return Paragraph(lines.mapIndexedNotNull { i,raw ->
            var line = raw
            val span = line.sumOf { it.width }
            val x = bounds.x + when (n.align) {
                "left" -> 2 + span*size/2
                "right" -> bounds.w - 2 - span*size/2
                else -> bounds.w/2
            }
            val y = top+(i*flow.lineHeight+4.5)*size
            if (y - 4.5*size < clip.y - 0.0001 || y + 4.5*size > clip.y+clip.h+0.0001) return@mapIndexedNotNull null
            var center = x
            var visibleWidth = span
            if (clip.x > bounds.x || clip.w < bounds.w) {
                var left = x - span*size/2
                var right = left + span*size
                var a = 0
                var b = raw.size
                while (a < b && left < clip.x) left += raw[a++].width*size
                while (a < b && right > clip.x+clip.w) right -= raw[--b].width*size
                line = raw.subList(a,b)
                center = (left+right)/2
                visibleWidth = line.sumOf { it.width }
            }
            val runs = mutableListOf<TextRun>()
            var from = 0
            while (from < line.size) {
                val first = line[from].style
                val text = buildString {
                    while (from < line.size && line[from].style === first) append(line[from++].text)
                }
                runs.add(first.copy(text=text))
            }
            TextLine(runs,visibleWidth,center,y)
        },clipped)
    }
}
