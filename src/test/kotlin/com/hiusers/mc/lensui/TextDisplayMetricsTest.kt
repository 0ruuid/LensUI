package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.STAGE_UNIT
import com.hiusers.mc.lensui.core.StageClip
import com.hiusers.mc.lensui.platform.MinecraftTarget
import com.hiusers.mc.lensui.platform.TextDisplayMetrics
import kotlin.test.*

class TextDisplayMetricsTest {
    @Test fun viewerDeterminesLastLineHeight() {
        for (minor in 1..6) assertEquals(TextDisplayMetrics.LEGACY, metrics("1.20.$minor"))
        for (v in listOf("1.21", "1.21.1")) assertEquals(TextDisplayMetrics.LEGACY, metrics(v))
        for (v in listOf("1.21.2", "1.21.3", "1.21.11", "26.1", "26.4")) {
            assertEquals(TextDisplayMetrics.CURRENT, metrics(v))
        }
        assertEquals(TextDisplayMetrics.CURRENT, TextDisplayMetrics.forViewer(null))
    }

    @Test fun scaledBitmapsAndTextUseTheSameScreenCenterOnBothClients() {
        for (height in listOf(1.0, 8.0, 44.0, 110.0, 270.0)) for (scale in listOf(0.5, 0.9, 1.3)) {
            val depth = 4.7
            val pixel = STAGE_UNIT * scale * depth
            val sy = height / 8
            for ((viewer, lineEnd) in listOf("1.21.1" to 10, "1.21.2" to 9)) {
                val pose = metrics(viewer).transform(108.0, 87.0, 3.25, sy, depth, STAGE_UNIT * scale, false, false, null)
                val top = 135 - (pose.y + lineEnd * pose.height / 40.0) / pixel
                assertEquals(87.0 - height / 2, top, 0.0001)
                assertEquals(height, pose.height / 40.0 / pixel * 8, 0.0001)
                assertEquals(108.0, 240 + (pose.x + pose.width / 40.0) / pixel, 0.0001)
            }
        }
    }

    @Test fun blankPanelsCaretAndPointerKeepBothEdgesAndClipStamp() {
        val clip = StageClip(32,4096,-8)
        for ((viewer, rows) in listOf("1.20.1" to 11, "1.21.3" to 10)) {
            for (height in listOf(1.0, 18.0, 90.0, 270.0)) {
                val pose = metrics(viewer).transform(198.0,120.0,4.0,height / 10,4.0,0.25,true,true,clip)
                val bottom = 135 - (pose.y - clip.y)
                assertEquals(120.0 + height / 2,bottom.toDouble(),0.0001)
                assertEquals(120.0 - height / 2,bottom - rows * pose.height / 40.0,0.0001)
                assertEquals(198.0,240.0 + pose.x - clip.x + pose.width / 80.0,0.0001)
                assertEquals(-12f,pose.z)
            }
        }
    }

    @Test fun tooltipCorrectionIsOncePerDisplayRatherThanOncePerLine() {
        for (lines in listOf(1, 3, 16)) {
            val first = listOf("1.20.4" to 10 * lines,"1.21.4" to 10 * lines - 1).map { (v,extent) ->
                val pose = metrics(v).transform(240.0,125.0,1.5,1.5,4.0,0.25,true,false,null)
                assertEquals(60f,pose.height)
                pose.y + extent * pose.height / 40.0
            }
            assertEquals(first.first(),first.last())
        }
    }

    private fun metrics(v: String) = TextDisplayMetrics.forViewer(MinecraftTarget.resolve(v))
}
