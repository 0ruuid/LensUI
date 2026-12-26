package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.LegacyClock
import kotlin.math.floor
import kotlin.test.*

class LegacyClockTest {
    @Test fun signedTimeRecoversEveryCodeAcrossRefreshAndFrameFractions() {
        for (gain in 7..16) for (percent in 50..130) for (editing in listOf(false,true)) {
            val clock = LegacyClock(percent / 100.0,gain)
            for (age in 0..LegacyClock.REFRESH * 3) for (frame in listOf(0f,0.5f,0.999f)) {
                val time = ((clock.ticks(editing) + age) % 24000 + frame) / 24000f
                val slot = floor((-time * 24000 - 1000) / 14).toInt()
                assertTrue(slot in 0..1619)
                assertEquals(editing, slot >= 810)
                assertEquals(percent, 50 + slot % 81)
                assertEquals(gain, 7 + slot % 810 / 81)
            }
        }
    }
}
