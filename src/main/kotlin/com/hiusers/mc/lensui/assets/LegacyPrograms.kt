package com.hiusers.mc.lensui.assets

import com.google.gson.Gson

/** 1.21.4 binds individual uniforms by program JSON, before the Globals and Fog blocks. */
internal object LegacyPrograms {
    private const val CORE = "assets/minecraft/shaders/core/"
    private val gson = Gson()
    private val fogArgs = Regex("""sphericalVertexDistance,\s*cylindricalVertexDistance,\s*FogEnvironmentalStart,\s*FogEnvironmentalEnd,\s*FogRenderDistanceStart,\s*FogRenderDistanceEnd""")

    fun compile(shaders: MutableMap<String, String>) {
        shaders.replaceAll { path, code ->
            val vertex = path.endsWith(".vsh") || path.endsWith("/model.glsl")
            val transforms = if (vertex) "uniform mat4 ModelViewMat;\nuniform mat4 TextureMat;" else "uniform vec4 ColorModulator;"
            val fog = if (vertex) "uniform int FogShape;" else "uniform float FogStart, FogEnd;\nuniform vec4 FogColor;"
            val globals = if (path.endsWith("glint.fsh")) "uniform float GlintAlpha;" else "uniform float GameTime; uniform vec2 ScreenSize;"
            code.replace("#moj_import <minecraft:dynamictransforms.glsl>", transforms)
                .replace("#moj_import <minecraft:projection.glsl>", "uniform mat4 ProjMat;")
                .replace("#moj_import <minecraft:globals.glsl>", globals)
                .replace("#moj_import <minecraft:light.glsl>", "#moj_import <minecraft:light.glsl>\nuniform vec3 Light0_Direction, Light1_Direction;")
                .replace("#moj_import <minecraft:fog.glsl>", "#moj_import <minecraft:fog.glsl>\n$fog")
                .replace(fogArgs, "vertexDistance, FogStart, FogEnd")
                .replace("apply_fog(", "linear_fog(")
                .replace("1.0 - total_fog_value(", "linear_fog_fade(")
                .replace(Regex("""(?m)^.*cylindricalVertexDistance.*$"""), "")
                .replace("sphericalVertexDistance", "vertexDistance")
                .replace(Regex("""fog_spherical_distance\((\w+)\)"""), "fog_distance($1, FogShape)")
        }
        fun program(name: String, shader: String = name, vararg flags: String, cutout: Boolean = false) {
            val defines = mutableMapOf<String, Any>()
            if (flags.isNotEmpty()) defines["flags"] = flags
            if (cutout) defines["values"] = mapOf("ALPHA_CUTOUT" to "0.1")
            val samplers = mutableListOf<Int>()
            if (shader != "gui" && "background" !in shader) samplers += 0
            if (shader == "entity" && "NO_OVERLAY" !in flags) samplers += 1
            val world = shader !in listOf("gui", "position_tex_color") && !shader.endsWith("see_through")
            if (world && shader != "glint" && "EMISSIVE" !in flags) samplers += 2
            val uniforms = mutableListOf<Map<String, Any>>()
            fun uniform(id: String, count: Int = 1, default: Int = 0) {
                val type = when { count == 16 -> "matrix4x4"; id == "FogShape" -> "int"; else -> "float" }
                val values = List(count) { if (count == 16 && it % 5 == 0) 1 else default }
                uniforms += mapOf("name" to id, "type" to type, "count" to count, "values" to values)
            }
            uniform("ModelViewMat",16)
            uniform("ProjMat",16)
            uniform("ColorModulator",4,1)
            uniform("GameTime")
            uniform("ScreenSize",2,1)
            if (world) {
                uniform("FogShape")
                uniform("FogStart")
                uniform("FogEnd",1,1)
                if (shader != "glint") uniform("FogColor",4)
            }
            if (shader == "glint") uniform("GlintAlpha",1,1)
            if (shader == "glint" || "APPLY_TEXTURE_MATRIX" in flags) uniform("TextureMat",16)
            if ((shader == "entity" || shader.startsWith("rendertype_item")) && "NO_CARDINAL_LIGHTING" !in flags) {
                uniform("Light0_Direction",3)
                uniform("Light1_Direction",3)
            }
            shaders[CORE + "$name.json"] = gson.toJson(mapOf(
                "vertex" to "minecraft:core/$shader", "fragment" to "minecraft:core/$shader",
                "defines" to defines, "samplers" to samplers.map { mapOf("name" to "Sampler$it") },
                "uniforms" to uniforms))
        }
        for (path in shaders.keys.filter { it.startsWith(CORE + "rendertype_") && it.endsWith(".vsh") }) {
            program(path.removePrefix(CORE).removeSuffix(".vsh"))
        }
        program("position_tex_color")
        program("rendertype_gui", "gui")
        for (name in listOf("glint","glint_translucent","entity_glint","armor_entity_glint")) program("rendertype_$name","glint")
        for (name in listOf("cutout","cutout_no_cull","cutout_no_cull_z_offset","smooth_cutout","translucent","solid")) {
            program("rendertype_entity_$name","entity",cutout = name != "solid")
        }
        for (name in listOf("armor_cutout_no_cull","armor_translucent")) program("rendertype_$name","entity","NO_OVERLAY",cutout = true)
        program("rendertype_entity_translucent_emissive","entity","EMISSIVE",cutout = true)
        program("rendertype_entity_no_outline","entity","NO_OVERLAY")
    }
}
