package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import kotlin.test.*

class ScreenTest {
    @Test fun halfOpenHitBounds() {
        val box = Box(1, 2, 10, 20)
        assertTrue(box.contains(1.0, 2.0))
        assertFalse(box.contains(11.0, 2.0))
        assertFalse(box.contains(1.0, 22.0))
        assertFailsWith<IllegalArgumentException> { Box(1, 0, 480, 270) }
    }

    @Test fun adjacentRegionsAndUnicode() {
        val box = Box(0, 0, 20, 20)
        assertFalse(box.overlaps(Box(20, 0, 1, 1)))
        assertTrue(box.overlaps(Box(19, 19, 2, 2)))
        assertEquals("矿…", fitLabel("矿石⛏", 20))
        assertEquals("…🗡", fitLabel("钻石🗡", 20, tail = true))
    }

    @Test fun yawWrapResetAndClamp() {
        val pointer = Pointer(5.0, 10)
        pointer.rotation(179f, 0f)
        pointer.rotation(-179f, 2f)
        assertEquals(250.0, pointer.x)
        assertEquals(145.0, pointer.y)
        pointer.reset()
        pointer.rotation(0f, 0f)
        pointer.rotation(Float.NaN, 0f)
        assertEquals(250.0, pointer.x)
        pointer.rotation(-120f, 80f)
        assertEquals(0.0, pointer.x)
        assertTrue(pointer.nearLimit())
        assertTrue(pointer.y < 270)
    }

    @Test fun localCursorProjectionAndEdgeCorrection() {
        val p = Pointer(5.0, 10)
        p.absolute(-5.5f, -4.5f)
        assertEquals(185.0, p.x)
        assertEquals(90.0, p.y)
        assertNull(p.correction(354.5f, -4.5f))
        p.absolute(354.5f, -4.5f)
        assertEquals(185.0, p.x)
        assertEquals(EdgeCorrection(24f, 13.5f), p.correction(68f, 27f))
        p.absolute(68f, 27f)
        assertEquals(479.99, p.x)
        assertEquals(269.99, p.y)
        p.absolute(23.9f, 13f)
        assertTrue(p.x < 479.99 && p.y < 269.99)
    }

    @Test fun configuredLocalGainScalesBothAxesAndEdgeAngles() {
        val pointer = Pointer(5.0, 8)
        pointer.absolute(10f, -10f)
        assertEquals(320.0, pointer.x)
        assertEquals(55.0, pointer.y)
        assertEquals(10f, pointer.viewYaw)
        assertEquals(-10f, pointer.viewPitch)
        assertNull(pointer.correction(30.1f, 16.9f))
        assertEquals(EdgeCorrection(30f, -16.875f), pointer.correction(31f, -17.5f))
    }

    @Test fun edgeSlidingNeverReplaysTheOtherAxis() {
        for (gain in 7..16) {
            val p = Pointer(5.0, gain)
            val x = 240f/gain
            val y = 135f/gain
            for (sign in listOf(-1f,1f)) {
                assertEquals(EdgeCorrection(sign*x, null),p.correction(360+sign*(x+1), 3f))
                assertEquals(EdgeCorrection(null,sign*y),p.correction(-3f, sign*(y+1)))
                assertEquals(EdgeCorrection(sign*x,sign*y),p.correction(sign*(x+1),sign*(y+1)))
                assertNull(p.correction(sign*x,sign*y))
            }
            assertNull(p.correction(Float.NaN,15f))
            assertNull(p.correction(-50f,Float.POSITIVE_INFINITY))
        }
    }

    @Test fun editorResumePreservesHotspotAfterWrappedAndClampedAngles() {
        val pointer = Pointer(5.0, 10)
        for ((yaw, pitch) in listOf(8f to -11f, -351.5f to -10f, 68f to 27f, -74f to -30f)) {
            pointer.absolute(yaw, pitch)
            val x = pointer.x
            val y = pointer.y
            pointer.reset()
            pointer.absolute(pointer.viewYaw, pointer.viewPitch)
            assertEquals(x, pointer.x, 0.0001)
            assertEquals(y, pointer.y, 0.0001)
        }
    }
}
