package com.hiusers.mc.lensui.assets

internal const val SHADER_EXTENSION_ID = "lensui"
internal const val SHADER_EXTENSION_TARGET = "26.2"

internal class ShaderContribution private constructor(
    val files: Map<String, ByteArray>,
    val hooks: Map<String, String>,
) {
    fun sameContent(other: ShaderContribution) = hooks == other.hooks && files.keys == other.files.keys &&
        files.all { (path, bytes) -> bytes.contentEquals(other.files.getValue(path)) }

    companion object {
        private const val CORE = "assets/minecraft/shaders/core/"
        private const val TEXT_VERTEX = CORE + "text.vsh"
        private const val TEXT_FRAGMENT = CORE + "text.fsh"
        private const val GUI_VERTEX = CORE + "gui.vsh"
        private const val GUI_FRAGMENT = CORE + "gui.fsh"
        private val main = Regex("(?m)^void[ \\t]+main[ \\t]*\\([ \\t]*\\)[ \\t]*\\{")
        private val corner = Regex("\\blensCorner\\b")
        private val crop = Regex("\\blensCrop\\b")

        fun from(assets: Map<String, ByteArray>): ShaderContribution {
            val files = assets.filterKeys { path ->
                path.startsWith("assets/lensui/") ||
                    (path.startsWith(CORE) && path != TEXT_VERTEX && path != TEXT_FRAGMENT &&
                        path != GUI_VERTEX && path != GUI_FRAGMENT)
            }
            check("assets/lensui/shaders/include/stage.glsl" in files) {
                "Missing LensUI stage include"
            }
            val hooks = mapOf(
                "include" to "lensui:stage.glsl",
                "predicate" to "lensStage()",
                "text.vertex" to body(assets.getValue(TEXT_VERTEX)),
                "text.fragment" to body(assets.getValue(TEXT_FRAGMENT)),
                "gui.vertex.after" to "if (lensEditing()) gl_Position=vec4(2,2,2,1);",
            )
            return ShaderContribution(files, hooks)
        }

        // LensUI owns these shaders. Their sole main function is the final top-level declaration.
        private fun body(bytes: ByteArray): String {
            val source = bytes.decodeToString(throwOnInvalidSequence = true).trimEnd()
            val entry = checkNotNull(main.findAll(source).singleOrNull()) { "Expected one LensUI text shader main" }
            check(source.endsWith('}')) { "Expected LensUI text shader to end with main" }
            return source.substring(entry.range.last + 1, source.lastIndex).trim('\r', '\n')
                .replace(corner, "extUv").replace(crop, "extData")
        }
    }
}
