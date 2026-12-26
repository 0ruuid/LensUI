package com.hiusers.mc.lensui.assets

import com.hiusers.mc.lensui.platform.MinecraftTarget

/** Compile the canonical pack into one exact client ABI, before staging or publishing it. */
internal class ShaderCompiler(private val target: MinecraftTarget) {
    private val core = "assets/minecraft/shaders/core/"
    private val includes = "assets/lensui/shaders/include/"

    private fun template(name: String) = requireNotNull(javaClass.getResourceAsStream("/lensui/shaders/$name")) {
        "Missing shader template $name"
    }.bufferedReader().use { it.readText() }

    fun compile(files: MutableMap<String, ByteArray>) {
        if (target == MinecraftTarget.V262) return
        val format = "[${target.major},${target.minor}]"
        files["pack.mcmeta"] = """{"pack":{"description":"LensUI • ${target.version}","min_format":$format,"max_format":$format}}""".encodeToByteArray()
        val shaders = files.keys.filter { it.startsWith(core) || it.startsWith(includes) }
            .associateWith { path ->
                files.getValue(path).decodeToString(throwOnInvalidSequence = true).replace("\r\n", "\n")
            }.toMutableMap()
        files.keys.removeAll(shaders.keys)
        if (target.separateText) split(shaders) else modern(shaders)
        if (target.legacyClock) {
            val stage = shaders.getValue(includes + "stage.glsl")
            shaders[includes + "stage.glsl"] = template("legacy-stage.glsl") +
                "vec2 lensAngles" + stage.substringAfter("vec2 lensAngles")
            val clip = shaders.getValue(includes + "clip.glsl")
            val start = clip.indexOf("float lensStageScale()")
            val end = clip.indexOf('}',start)
            check(start >= 0 && end > start && "vec2 lensAngles" in stage) { "Missing stage shader entry" }
            shaders[includes + "clip.glsl"] = clip.removeRange(start,end + 1)
            if (target.protocol <= 772) {
                shaders.replaceAll { _, source -> source.replace("#version 330", "#version 150")
                    .replace("#ifdef PER_FACE_LIGHTING", "#if 0")
                    .replace("!defined(PER_FACE_LIGHTING)", "1") }
            }
            if (target == MinecraftTarget.V12104) LegacyPrograms.compile(shaders)
        }
        shaders.forEach { (path, source) -> files[path] = source.encodeToByteArray() }
    }

    private fun MutableMap<String, String>.takeShader(path: String): String =
        checkNotNull(remove(path)) { "Missing base shader: $path" }

    private fun split(shaders: MutableMap<String, String>) {
        for (suffix in listOf("vsh", "fsh")) {
            val text = shaders.takeShader(core + "text.$suffix")
            val background = shaders.takeShader(core + "text_background.$suffix")
            for (gray in listOf(false, true)) for (through in listOf(false, true)) {
                val name = "rendertype_text" + (if (gray) "_intensity" else "") + (if (through) "_see_through" else "")
                val flags = (if (gray) "#define IS_GRAYSCALE\n" else "") + (if (through) "#define IS_SEE_THROUGH\n" else "")
                shaders[core + "$name.$suffix"] = text.withFlags(flags)
            }
            shaders[core + "rendertype_text_background.$suffix"] = background
            shaders[core + "rendertype_text_background_see_through.$suffix"] = background.withFlags("#define IS_SEE_THROUGH\n")
        }
        // The old item pipelines bind a light map, but not the entity overlay sampler.
        val item = if (target.protocol <= 774) "rendertype_item_entity_translucent_cull" else "item"
        val vertex = shaders.takeShader(core + "item.vsh").withFlags("#define NO_OVERLAY\n")
        shaders[core + "$item.vsh"] = vertex
        shaders[core + "$item.fsh"] = shaders.takeShader(core + "item.fsh").lineSequence()
            .filterNot { "overlayColor" in it }.joinToString("\n")
        if (target.protocol <= 774) {
            shaders.replaceAll { _, source -> source.replace("#moj_import <minecraft:sample_lightmap.glsl>", "")
                .replace(Regex("sample_lightmap\\(Sampler2, *UV2\\)"), "texelFetch(Sampler2, UV2 / 16, 0)")
                .replace("in ivec2 UV1;", "#ifdef LENS_ITEM_PASS\nin vec2 UV1;\n#else\nin ivec2 UV1;\n#endif") }
        }
    }

    private fun String.withFlags(flags: String) = replaceFirst("#version 330\n", "#version 330\n$flags")
    private fun String.body() = substringAfter("void main() {").trimEnd().removeSuffix("}").trim()
    private fun String.explicit() = withFlags("#extension GL_ARB_separate_shader_objects : require\n")
        .replace("#moj_import", "#include").replace("gl_VertexID", "gl_VertexIndex")

    private fun modern(shaders: MutableMap<String, String>) {
        val finish = template("finish.glsl")
        val flags = if (target == MinecraftTarget.V264) {
            "#define LENS_FOG_FIRST\n#ifdef AFFECTED_BY_FOG_AND_LIGHT\n#define LENS_WORLD\n#else\n#define IS_GUI\n#endif\n"
        } else "#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)\n#define LENS_WORLD\n#endif\n"
        for (ext in listOf("vsh", "fsh")) {
            val background = shaders.takeShader(core + "text_background.$ext")
            val text = shaders.getValue(core + "text.$ext")
            val shapes = if (ext == "fsh") background.substringAfter("out vec4 fragColor;").substringBefore("void main()") else ""
            // Both passes now share the same vertex layout. Their per-quad varyings are mutually exclusive.
            val panel = background.body().substringBefore("#ifndef IS_SEE_THROUGH\n    c = apply_fog")
                .replace(Regex("\\blensClip\\b"), "lensCrop")
                .replace("lensUV", "lensCorner").replace("if (lensClipped()) discard;",
                    "if (any(lessThan(gl_FragCoord.xy,lensCrop.xy)) || any(greaterThanEqual(gl_FragCoord.xy,lensCrop.zw))) discard;")
                .replace(Regex("fragColor *= *([^;]+);"), "lensFinish($1);") +
                if (ext == "fsh") "    lensFinish(c);" else ""
            val glyph = if (ext == "vsh") text.body() else {
                val shared = text.body().substringBefore("if(result.a<0.1)")
                val tint = "#ifndef IS_SEE_THROUGH\n    result*=ColorModulator;\n#endif"
                check(tint in shared && "fragColor" !in shared && "fragColor" !in panel) {
                    "Text shader changed: review the merged OIT fragment output"
                }
                shared.replace(tint, "") + "result *= ColorModulator;\n    if (result.a < .1) discard;\n    lensFinish(result);"
            }
            shaders[core + "text.$ext"] = template("scene.$ext")
                .replace("@OUTPUT@", finish).replace("@SHAPES@", shapes)
                .replace("@BACKGROUND@", panel).replace("@TEXT@", glyph)
                .replaceFirst(": require\n", ": require\n$flags")
                .replace("gl_VertexID", "gl_VertexIndex")
        }

        // RenderPearl validates all declared bindings, including unused samplers.
        // Alpha-only OIT has no overlay/light map, and emissive eyes have no Lighting block.
        val model = shaders.takeShader(includes + "model.glsl")
            .replace("#moj_import <minecraft:light.glsl>", """
                #if defined(PER_FACE_LIGHTING) || !defined(NO_CARDINAL_LIGHTING)
                #moj_import <minecraft:light.glsl>
                #endif
            """.trimIndent())
            .replace("#ifndef NO_OVERLAY", "#if !defined(NO_OVERLAY) && !defined(OIT_ALPHA_ONLY)")
            .replace("#ifndef EMISSIVE", "#if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)")
        for (pass in listOf("entity", "item")) {
            val item = pass == "item"
            val vertex = model.replace("void main() {", """
                #ifdef GLINT
                out vec2 texCoordGlint;
                #endif
                #ifdef GLINT_SPECIAL
                in vec2 UV3;
                #endif
                void main() {
                #ifdef GLINT
                #ifdef GLINT_SPECIAL
                    texCoordGlint = (TextureMat * vec4(UV3, 0., 1.)).xy;
                #else
                    texCoordGlint = (TextureMat * vec4(UV0, 0., 1.)).xy;
                #endif
                #endif
            """.trimIndent())
            shaders[core + "$pass.vsh"] = ("#version 330\n" + (if (item) "#define LENS_ITEM_PASS\n" else "") + vertex).explicit()
            shaders[core + "$pass.fsh"] = template("model.fsh").replace("@OUTPUT@", finish)
                .withFlags(if (target == MinecraftTarget.V264) "#define LENS_FOG_FIRST\n" else "")
        }
        for (pass in listOf("glint", "gui", "position_tex_color")) for (ext in listOf("vsh", "fsh")) {
            val path = core + "$pass.$ext"
            shaders[path]?.let { shaders[path] = it.explicit() }
        }
        shaders.replaceAll { name, source ->
            if (name.startsWith(includes)) source.replace("#moj_import", "#include")
                .replace("flat in vec4 lensClip;", "layout(location=8) flat in vec4 lensClip;")
            else if (name.startsWith(core + "text.")) source
            else locations(name.removePrefix(core).substringBefore('.'), source, name.endsWith(".vsh"))
        }
    }

    // Locations for native vertex attributes are fixed by the game's vertex formats.
    // Our additional varyings are private to each shader pair.
    private val declaration = Regex("""(?m)^((?:flat )?(in|out) \w+ (\w+);)""")

    private fun locations(pass: String, source: String, vertex: Boolean): String {
        val input = when (pass) {
            "item" -> "Position Color UV0 UV1 UV2 UV3 Normal"
            "entity" -> "Position Color UV0 UV1 UV2 Normal UV3"
            "position_tex_color", "glint" -> "Position UV0 Color"
            else -> "Position Color"
        }.split(' ')
        val varying = when (pass) {
            "gui" -> "vertexColor"
            "position_tex_color" -> "texCoord0 vertexColor lensCorner lensPoint lensHalfHeight"
            "glint" -> "sphericalVertexDistance cylindricalVertexDistance texCoord0"
            else -> "sphericalVertexDistance cylindricalVertexDistance vertexColor vertexPerFaceColorFront lightMapColor overlayColor texCoord0 texCoordGlint"
        }.split(' ')
        return declaration.replace(source) { match ->
            val (_, direction, name) = match.destructured
            val location = when {
                name == "fragColor" -> 0
                name == "lensClip" -> 8
                name == "vertexPerFaceColorBack" -> 2
                vertex && direction == "in" -> input.indexOf(name)
                else -> varying.indexOf(name)
            }
            check(location >= 0) { "Missing $pass location for $name" }
            "layout(location=$location) ${match.value}"
        }
    }
}
