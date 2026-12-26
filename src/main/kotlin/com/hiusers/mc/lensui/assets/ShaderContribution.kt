package com.hiusers.mc.lensui.assets

import com.hiusers.mc.lensui.platform.MinecraftTarget

internal const val SHADER_EXTENSION_ID = "lensui"

internal class ShaderContribution private constructor(
    val files: Map<String, ByteArray>,
    val hooks: Map<String, String>,
) {
    fun sameContent(other: ShaderContribution) = hooks == other.hooks && files.keys == other.files.keys &&
        files.all { (path, bytes) -> bytes.contentEquals(other.files.getValue(path)) }

    companion object {
        private const val CORE = "assets/minecraft/shaders/core/"
        private val main = Regex("(?m)^void[ \\t]+main[ \\t]*\\([ \\t]*\\)[ \\t]*\\{")
        private val corner = Regex("\\blensCorner\\b")
        private val crop = Regex("\\blensCrop\\b")

        fun from(assets: Map<String, ByteArray>, target: MinecraftTarget = MinecraftTarget.V262): ShaderContribution {
            val text = if (target.separateText) CORE + "rendertype_text" else CORE + "text"
            val reserved = setOf(text, CORE + "rendertype_text_intensity", CORE + "gui", CORE + "rendertype_gui")
            val files = assets.filterKeys { path ->
                path.startsWith("assets/lensui/") ||
                    (path.startsWith(CORE) && path.substringBeforeLast('.') !in reserved)
            }
            check("assets/lensui/shaders/include/stage.glsl" in files) {
                "Missing LensUI stage include"
            }
            val extra = mutableMapOf<String, ByteArray>()
            val helper = if (target == MinecraftTarget.V262) "stage" else "scene"
            if (helper == "scene") {
                val prefix = "assets/lensui/shaders/include/"
                fun include(name: String) = files.getValue(prefix + name + ".glsl").decodeToString().substringAfter('\n')
                // Legacy and explicit-location Xerr templates already supply Globals.
                val provider = buildString {
                    appendLine(include("stage"))
                    if (target.oit) {
                        appendLine(include("clip"))
                        val shapes = assets.getValue("$text.fsh").decodeToString()
                            .let { source ->
                                val start = source.indexOf("float capsule(")
                                val end = source.indexOf("void main()")
                                check(start in 0 until end) { "Missing pointer helpers in $text.fsh" }
                                source.substring(start, end)
                            }
                        appendLine(shapes.replace("pointerShape(vec2 p)", "pointerShape(vec2 p, int lensStyle)"))
                    }
                }
                extra[prefix + "scene.glsl"] = provider.encodeToByteArray()
            }
            val hooks = mapOf(
                "include" to "lensui:$helper.glsl",
                "predicate" to "lensStage()",
                "text.vertex" to body(assets.getValue("$text.vsh"), target),
                "text.fragment" to body(assets.getValue("$text.fsh"), target),
                "gui.vertex.after" to "if (lensEditing()) gl_Position=vec4(2,2,2,1);",
            )
            return ShaderContribution(files + extra, hooks)
        }

        // LensUI owns these shaders. Their sole main function is the final top-level declaration.
        private fun body(bytes: ByteArray, target: MinecraftTarget): String {
            val source = bytes.decodeToString(throwOnInvalidSequence = true).trimEnd()
            val entry = checkNotNull(main.findAll(source).singleOrNull()) { "Expected one LensUI text shader main" }
            check(source.endsWith('}')) { "Expected LensUI text shader to end with main" }
            val code = source.substring(entry.range.last + 1, source.lastIndex).trim('\r', '\n')
            if (!target.oit) return code.replace(corner, "extUv").replace(crop, "extData")
            return code.replace("#ifdef LENS_WORLD", "#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)")
                .replace("lensFinish(", "xerrFinishFragment(")
                .replace("pointerShape(p)", "pointerShape(p, lensStyle)")
                .replace("pointerShape(p-vec2(.30,.68))", "pointerShape(p-vec2(.30,.68), lensStyle)")
                .replace(corner, "sceneUv").replace(crop, "sceneData")
                .replace("lensStyle", "sceneMode")
                .replace(Regex("""\blensPointer\b"""), "sceneExtra.xy")
                .replace("lensGlyphPx", "sceneProgress")
        }
    }
}
