package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.InputLabel
import com.hiusers.mc.lensui.core.Rect
import com.hiusers.mc.lensui.core.inputGeometry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InputGeometryTest {
    private val bounds = Rect(20.0, 30.0, 80.0, 22.0)

    @Test fun alignmentUsesTheTextWidthAndASeparateEndCaret() {
        for ((align, x, caretX) in listOf(
            Triple("left", 33.0, 39.0),
            Triple("center", 60.0, 66.0),
            Triple("right", 87.0, 93.0)
        )) {
            val geometry = inputGeometry("AB", bounds, bounds, 1.0, align) { 5 }
            assertEquals(InputLabel("AB", x, 41.0), geometry.label, align)
            assertEquals(Rect(caretX, 36.5, 1.0, 9.0), geometry.caret, align)
        }
    }

    @Test fun emptyValuesAnchorTheCaretAtThePaddedAlignmentPoint() {
        for ((align, x) in listOf("left" to 28.0, "center" to 60.0, "right" to 92.0)) {
            val geometry = inputGeometry("", bounds, bounds, 1.0, align)
            assertNull(geometry.label, align)
            assertEquals(Rect(x - 0.5, 36.5, 1.0, 9.0), geometry.caret, align)
        }
        val narrow = bounds.copy(w = 3.0)
        val geometry = inputGeometry("A", narrow, narrow, 1.0, "left")
        assertNull(geometry.label)
        assertEquals(Rect(21.0, 36.5, 1.0, 9.0), geometry.caret)
    }

    private fun advance(cp: Int) = when (cp) {
        '甲'.code, '中'.code -> 10
        '乙'.code -> 9
        0x1f600 -> 12
        'B'.code -> 6
        else -> 4
    }

    @Test fun longValuesUseCustomAdvancesAndKeepTheUnicodeTail() {
        val narrow = bounds.copy(w = 42.0)
        val text = "甲A😀乙"
        val geometry = inputGeometry(text, narrow, narrow, 1.0, "left", advance = ::advance)
        assertEquals(InputLabel("…😀乙", 40.5, 41.0), geometry.label)
        assertEquals(Rect(54.0, 36.5, 1.0, 9.0), geometry.caret)

        val scaled = inputGeometry(text, bounds, bounds, 1.5, "right") { advance(it) + 1 }
        assertEquals(InputLabel(text, 62.75, 41.0), scaled.label)
        assertEquals(Rect(93.0, 34.25, 1.0, 13.5), scaled.caret)
    }

    @Test fun viewportClipsWholeGlyphsAndTheCaretIndependently() {
        val horizontal = Rect(34.0, 30.0, 25.0, 22.0)
        val geometry = inputGeometry("A😀中B", bounds, horizontal, 1.0, "left", advance = ::advance)
        assertEquals(InputLabel("中", 49.0, 41.0), geometry.label)
        assertNull(geometry.caret)

        val corner = Rect(44.0, 36.0, 17.5, 7.0)
        val clipped = inputGeometry("A😀中B", bounds, corner, 1.0, "left", advance = ::advance)
        assertNull(clipped.label)
        assertEquals(Rect(61.0, 36.5, 0.5, 6.5), clipped.caret)

        val outside = Rect(20.0, 60.0, 80.0, 10.0)
        val hidden = inputGeometry("A😀中B", bounds, outside, 1.0, "left", advance = ::advance)
        assertNull(hidden.label)
        assertNull(hidden.caret)
    }
}
