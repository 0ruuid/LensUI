package com.hiusers.mc.lensui.assets

import com.hiusers.mc.lensui.platform.MinecraftTarget
import java.io.File
import kotlin.test.*

class ShaderMatrixTest {
    @Test fun legacyProtocolsAreContiguousButPatchGroupsStayExact() {
        val versions = listOf("1.20.1","1.20.2","1.20.4","1.20.6","1.21.1","1.21.3","1.21.4","1.21.5","1.21.6","1.21.7")
        for ((index,version) in versions.withIndex()) {
            val target = MinecraftTarget.resolve(version)
            assertEquals(763 + index,target.protocol)
            assertEquals(target,MinecraftTarget.fromProtocol(763 + index))
            assertTrue(target.acceptsSceneGroup(listOf(target.version) + target.patches))
        }
        assertFalse(MinecraftTarget.V12003.acceptsSceneGroup(listOf("1.20.4")))
        assertFalse(MinecraftTarget.V12100.acceptsSceneGroup(listOf("1.21","1.21.2")))
    }

    @Test fun fixedPipelineUsesProjectionAndFragmentViewport() {
        val art = Art(emptyMap()).apply { base(File("pack")); compileShaders(MinecraftTarget.V12105) }
        val shaders = art.baseSnapshot()
        val folder = "assets/lensui/shaders/include/"
        assertContains(shaders.getValue(folder + "stage.glsl").decodeToString(), "projection[1][1] / projection[0][0]")
        assertContains(shaders.getValue(folder + "clip_test.glsl").decodeToString(), "noperspective in vec2 lensWindow")
        assertFalse(shaders.keys.any { it.startsWith("assets/minecraft/shaders/core/") && it.endsWith(".json") })
    }

    @Test fun exactTargetsOnly() {
        for (patch in listOf("26.1", "26.1.1", "26.1.2")) assertEquals(MinecraftTarget.V261, MinecraftTarget.resolve(patch))
        for (other in listOf("1.20", "1.20.7", "1.21.12", "26.1.3", "26.4-pre1", "26.5", "26.10")) {
            assertFailsWith<IllegalStateException> { MinecraftTarget.resolve(other) }
        }
    }

    @Test fun sceneGroupsRequireAnExactMatch() {
        val family = MinecraftTarget.V261
        assertTrue(family.acceptsSceneGroup(listOf("26.1.2", "26.1", "26.1.1")))
        assertFalse(family.acceptsSceneGroup(listOf("26.1")))
        assertFalse(family.acceptsSceneGroup(listOf("26.1", "26.1", "26.1.2")))
        assertFalse(family.acceptsSceneGroup(listOf("26.1", "26.1.1", "26.2")))
        assertFalse(MinecraftTarget.V264.acceptsSceneGroup(emptyList()))
        assertTrue(MinecraftTarget.V264.acceptsSceneGroup(listOf("26.4")))
    }

    @Test fun splitText() {
        assertEquals(MinecraftTarget.V12109, MinecraftTarget.resolve("1.21.10"))
        assertTrue(MinecraftTarget.V12108.acceptsSceneGroup(listOf("1.21.7", "1.21.8")))
        MinecraftTarget.values().filter { it.legacyClock }.forEach(::verify)
        verify(MinecraftTarget.V12111)
        verify(MinecraftTarget.V261)
    }
    @Test fun unifiedText() = verify(MinecraftTarget.V262)
    @Test fun oit() = verify(MinecraftTarget.V263)
    @Test fun fogFirst() = verify(MinecraftTarget.V264)

    private fun verify(target: MinecraftTarget) {
        val core = "assets/minecraft/shaders/core/"
        val art = Art(emptyMap())
        art.base(File("pack"))
        art.compileShaders(target)
        val assets = art.baseSnapshot()
        val contribution = art.shaderContribution(target)
        // A modern viewer can still receive a legacy server's shield via ViaVersion.
        val modelPath = when {
            target.flatPrograms -> core + "rendertype_entity_solid.vsh"
            target.oit -> core + "entity.vsh"
            else -> "assets/lensui/shaders/include/model.glsl"
        }
        for (files in listOf(assets,contribution.files)) {
            val model = files.getValue(modelPath).decodeToString()
            assertContains(model, "view.z > -1.0")
            assertContains(model, "lensStage() && ProjMat[3][3]!=0.0")
        }
        val metadata = assets.getValue("pack.mcmeta").decodeToString()
        assertContains(metadata, "[${target.major},${target.minor}]")
        assertTrue(assets.containsKey(core + "rendertype_text.vsh") == target.separateText)
        assertTrue(assets.containsKey(core + "text.vsh") != target.separateText)
        assertTrue(assets.containsKey(core + "text_background.vsh") == (target == MinecraftTarget.V262))
        val text = if (target.separateText) "rendertype_text" else "text"
        assertFalse(core + "$text.vsh" in contribution.files)
        for (ext in listOf("vsh", "fsh")) {
            val source = assets.getValue(core + "$text.$ext").decodeToString()
            if (target.oit) {
                assertFalse("#moj_import" in source || "gl_VertexID" in source || "@" in source)
                assertContains(source, "lensStyle")
            }
        }
        if (target.separateText) {
            assertContains(contribution.hooks.getValue("text.vertex"), "ProjMat[3][3] != 0.0 && lensEditing()")
        }
        if (target.oit) {
            val fragment = contribution.hooks.getValue("text.fragment")
            assertContains(fragment, "xerrFinishFragment")
            assertFalse("fragColor" in fragment)
            for (name in listOf("text.vertex", "text.fragment")) {
                val body = contribution.hooks.getValue(name)
                assertFalse("xerrScreen" in body)
                assertContains(body, "sceneMode")
                assertContains(body, "sceneUv")
            }
            for (pass in listOf("entity", "item")) {
                val model = assets.getValue(core + "$pass.vsh").decodeToString()
                for (flag in listOf("NO_OVERLAY", "EMISSIVE")) {
                    assertContains(model, "#if !defined($flag) && !defined(OIT_ALPHA_ONLY)")
                }
                assertContains(model, "#if defined(PER_FACE_LIGHTING) || !defined(NO_CARDINAL_LIGHTING)")
            }
            assertContains(assets.getValue(core + "text.fsh").decodeToString(), "executeAlphaOnlyPhase")
        }
        if (target.legacyClock) {
            val helper = contribution.files.getValue("assets/lensui/shaders/include/scene.glsl").decodeToString()
            assertContains(helper,"GameTime")
            assertFalse("CameraOffset" in helper || "CameraBlockPos" in helper)
            val sources = assets.filterKeys { "/shaders/" in it }.values.joinToString { it.decodeToString() }
            assertFalse("CameraOffset" in sources || "CameraBlockPos" in sources)
            if (target == MinecraftTarget.V12104) {
                assertFalse("globals.glsl" in sources || "dynamictransforms.glsl" in sources)
                for (name in listOf("rendertype_gui","rendertype_text","rendertype_text_intensity")) {
                    val program = core + "$name.json"
                    assertFalse(program in contribution.files)
                    val json = assets.getValue(program).decodeToString()
                    assertContains(json,"GameTime")
                    assertContains(json,"ScreenSize")
                }
            }
        }
        if (target.separateText) {
            // Extra space belongs below the last tooltip row, not above the first.
            val trim = if (target.protocol < 768) "vec4(2.,9.,1.,8.)" else "vec4(2.,8.,1.,8.)"
            for (suffix in listOf("", "_see_through")) {
                val fragment = core + "rendertype_text_background$suffix.fsh"
                assertContains(assets.getValue(fragment).decodeToString(), trim)
                assertContentEquals(assets.getValue(fragment), contribution.files.getValue(fragment))
            }
        }
        if (target.flatPrograms) {
            for (pass in listOf("rendertype_entity_translucent_cull","rendertype_item_entity_translucent_cull","position_tex")) {
                val vertex = assets.getValue(core + "$pass.vsh").decodeToString()
                assertContains(vertex, "lensStage()")
                assertFalse("<lensui:" in vertex || "<minecraft:" in vertex)
                assertContains(assets.getValue(core + "$pass.json").decodeToString(), "GameTime")
            }
            val normal = assets.getValue(core + "rendertype_text.vsh").decodeToString()
            assertEquals(target.inverseView,"IViewRotMat * Position" in normal)
        }
        val extension = File("build/verification/scene/${target.version}")
        for ((name, bytes) in contribution.files) extension.resolve(name).apply { parentFile.mkdirs(); writeBytes(bytes) }
        for ((key, body) in contribution.hooks) extension.resolve(key).writeText(body)
        val folder = File("build/verification/shaders/${target.version}")
        for ((name, bytes) in assets) folder.resolve(name).apply { parentFile.mkdirs(); writeBytes(bytes) }
    }
}
