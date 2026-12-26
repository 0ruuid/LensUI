package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.StageAnchor
import kotlin.test.*

class StageAnchorTest {
    private fun anchor() = StageAnchor(9.18766, 509.6925, 2.6875)

    @Test fun acknowledgementsArePrivateToTheOpening() {
        val a = anchor()
        assertTrue(a.teleportId < 0)
        assertNotEquals(a.teleportId, anchor().teleportId)
    }

    @Test fun rejectsMovementWithoutTreatingFloatEyeHeightAsDrift() {
        val a = anchor()
        assertTrue(a.contains(a.x, 511.3125-1.62f, a.z))
        assertFalse(a.contains(a.x+0.000001, a.y, a.z))
        assertFalse(a.contains(a.x, a.y+0.02, a.z))
        assertFalse(a.contains(a.x, a.y, a.z-0.02))
        assertFalse(a.contains(Double.NaN, a.y, a.z))
    }

    @Test fun aConflictingClientCannotCauseAPermanentTeleportLoop() {
        val a = anchor()
        for (tick in 1..3) assertTrue(a.canRepair(tick))
        assertFalse(a.canRepair(4))
        assertTrue(a.canRepair(22))
    }
}
