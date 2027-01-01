package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import java.io.File
import kotlin.system.measureNanoTime
import kotlin.test.*

/** Guard deterministic work counts. Timings are diagnostic, not a flaky CI threshold. */
class RenderBenchmarkTest {
    @Test fun compareProjectionWithFullLayout() {
        val labels = (0 until 80).joinToString(",") { i ->
            """{"id":"t$i","type":"text","text":"@{value} $i","w":40,"h":15}"""
        }
        val screen = TreeParser.parse(TreeParser.load("""
            {"format":"lensui/v1","initial":"main","data":{"value":42},
             "pages":{"main":{"id":"root","type":"stack","children":[
              {"id":"table","type":"grid","w":410,"h":170,"columns":10,"loop":true,
               "keyframes":[{"tick":0},{"tick":20,"x":32,"scale":1.05,"alpha":0.65},{"tick":40,"x":0,"scale":1,"alpha":1}],
               "children":[$labels]}]}}}
        """.replace('@','$')))
        val state = TreeState(screen)
        val baseline = Bindings(screen)
        val initial = state.flowSolves
        val full = LongArray(500)
        val projected = LongArray(full.size)
        repeat(600) { i ->
            val elapsed = measureNanoTime { state.advance() }
            lateinit var reference: Layout
            val ordinary = measureNanoTime {
                reference = Layout(screen,"main",state.frame,emptyMap(),bindings=baseline)
            }
            assertEquals(reference.layers,state.layout.layers)
            if (i >= 100) {
                full[i-100] = ordinary
                projected[i-100] = elapsed
            }
        }
        assertEquals(1L,state.layoutCount)
        assertEquals(600L,state.transformPasses)
        assertEquals(initial,state.flowSolves)
        fun summary(values: LongArray): String {
            values.sort()
            return "median_ns=${values[249]} p95_ns=${values[474]}"
        }
        val report = "80 labels, 500 measured frames, 100 warmup\n" +
            "full_layout ${summary(full)}\n" +
            "projection ${summary(projected)}\n" +
            "transform_passes=${state.transformPasses} extra_flow_solves=${state.flowSolves-initial}\n"
        println(report)
        File("build/verification/render/benchmark.txt").apply {
            parentFile.mkdirs()
            writeText(report)
        }
    }
}
