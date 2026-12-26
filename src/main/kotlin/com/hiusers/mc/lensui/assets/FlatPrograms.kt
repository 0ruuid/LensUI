package com.hiusers.mc.lensui.assets

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.hiusers.mc.lensui.platform.MinecraftTarget

/** Before 1.21.2 every draw mode had a standalone program, without defines or namespaced imports. */
internal object FlatPrograms {
    private const val CORE = "assets/minecraft/shaders/core/"
    private const val INC = "assets/lensui/shaders/include/"
    private val gson = Gson()
    private val include = Regex("""#moj_import <lensui:([\w.]+)>""")
    private val entity = listOf("Position","Color","UV0","UV1","UV2","Normal")

    fun compile(shaders: MutableMap<String,String>, target: MinecraftTarget) {
        val original = shaders.toMap()
        shaders.keys.removeAll { it.startsWith(CORE) }
        fun inline(code: String): String = include.replace(code) {
            inline(original.getValue(INC + it.groupValues[1]))
        }.replace("#moj_import <minecraft:", "#moj_import <")
        val programs = original.filterKeys { it.startsWith(CORE) && it.endsWith(".json") }.toMutableMap()
        programs[CORE+"position_tex.json"] = programs.getValue(CORE+"position_tex_color.json")
        // Ordinary item sprites use the block sheet, not the item-entity pass.
        programs[CORE+"rendertype_entity_translucent_cull.json"] =
            programs.getValue(CORE+"rendertype_item_entity_translucent_cull.json")
        for ((path, descriptor) in programs) {
            val name = path.removePrefix(CORE).removeSuffix(".json")
            val json = JsonParser.parseString(descriptor).asJsonObject
            val shader = json["vertex"].asString.substringAfterLast('/')
            val defines = json.remove("defines").asJsonObject
            val flags = buildString {
                defines["flags"]?.asJsonArray?.forEach { appendLine("#define ${it.asString}") }
                defines["values"]?.asJsonObject?.entrySet()?.forEach { appendLine("#define ${it.key} ${it.value.asString}") }
            }
            for (ext in listOf("vsh","fsh")) {
                json.addProperty(if (ext == "vsh") "vertex" else "fragment",name)
                val template = original[CORE+"$shader.$ext"] ?: continue
                var source = inline(template).replaceFirst("#version 150\n","#version 150\n$flags")
                if (shader == "entity" && ext == "vsh") {
                    // A 1.20 shield provides RELEASE_USE_ITEM, but has no custom item-model
                    // component. Remove only first-person and hotbar geometry on our stage.
                    source = source.replace("gl_Position = lensProject(view, ProjMat);",
                        "gl_Position = view.z > -1.0 ? vec4(2,2,2,1) : lensProject(view, ProjMat);")
                        .replace("if(lensEditing() && ProjMat[3][3]!=0.0)", "if(lensStage() && ProjMat[3][3]!=0.0)")
                }
                if (shader.startsWith("rendertype_text_background") && ext == "fsh") {
                    // The tooltip text is baseline-corrected, but its shared quad still
                    // has one extra bottom row. Trim it without rescaling the glyphs.
                    source = source.replace("vec4(2.,8.,1.,8.)", "vec4(2.,9.,1.,8.)")
                }
                if (shader == "position_tex_color" && ext == "fsh") {
                    source = source.replace("size==vec2(24,23)", "(size==vec2(24,23) || size==vec2(24,22))")
                }
                if (name == "position_tex") source = source.replace("in vec4 Color;", "")
                    .replace("vertexColor = Color;", "vertexColor = vec4(1.0);")
                if (target.inverseView && ext == "vsh") {
                    // The view rotation is already baked into Position on these clients.
                    source = source.replace("uniform mat4 ModelViewMat;", "uniform mat4 ModelViewMat;\nuniform mat3 IViewRotMat;")
                        .replace("lensVertex(Position)", "lensVertex(IViewRotMat * Position)")
                        .replace("lensVertex(position)", "lensVertex(IViewRotMat * position)")
                        .replace("lensAngles(ModelViewMat)", "lensAngles(mat4(transpose(IViewRotMat)))")
                        .replace(Regex("""fog_distance\((\w+), FogShape\)"""), "fog_distance(ModelViewMat,IViewRotMat * $1,FogShape)")
                }
                shaders[CORE+"$name.$ext"] = source
            }
            if (shader == "gui" || shader == "position_tex_color") {
                val uniforms = json.getAsJsonArray("uniforms")
                uniforms.firstOrNull { it.asJsonObject["name"].asString == "ScreenSize" }?.let { uniforms.remove(it) }
            }
            if (target.inverseView) {
                val attrs = when {
                    name == "position_tex" || shader == "glint" -> listOf("Position","UV0")
                    shader == "position_tex_color" -> listOf("Position","UV0","Color")
                    shader == "gui" -> listOf("Position","Color")
                    shader.startsWith("rendertype_text") -> buildList {
                        add("Position"); add("Color")
                        if ("background" !in name) add("UV0")
                        if ("see_through" !in name) add("UV2")
                    }
                    else -> entity
                }
                json.add("attributes",gson.toJsonTree(attrs))
                if (shader != "gui" && shader != "position_tex_color") {
                    json.getAsJsonArray("uniforms").add(gson.toJsonTree(mapOf("name" to "IViewRotMat",
                        "type" to "matrix3x3", "count" to 9, "values" to List(9) { if (it % 4 == 0) 1 else 0 })))
                }
            }
            if (target.protocol <= 766) json.add("blend",gson.toJsonTree(mapOf("func" to "add",
                "srcrgb" to "srcalpha","dstrgb" to "1-srcalpha")))
            shaders[path] = json.toString()
        }
    }

    /** 1.20.1 ignores overlays. Use private stage names at the root, not a global shader override. */
    fun root(layer: Map<String,ByteArray>): Map<String,ByteArray> = buildMap {
        for ((path, bytes) in layer) {
            if (!path.startsWith(CORE)) continue
            if (!path.endsWith(".json")) {
                put(CORE+"lens_763_"+path.removePrefix(CORE),bytes)
                continue
            }
            val json = JsonParser.parseString(bytes.decodeToString()).asJsonObject
            for (stage in listOf("vertex","fragment")) {
                val name = json[stage].asString
                if (CORE+name+(if (stage == "vertex") ".vsh" else ".fsh") in layer)
                    json.addProperty(stage,"lens_763_$name")
            }
            put(path,json.toString().encodeToByteArray())
        }
    }
}
