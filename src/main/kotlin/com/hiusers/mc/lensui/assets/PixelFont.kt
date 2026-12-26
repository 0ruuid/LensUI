package com.hiusers.mc.lensui.assets

import java.awt.Font

/** Explicitly selected by screen authors; never overrides minecraft:default. */
internal object PixelFont {
    const val ID = "lensui:pixel"
    private fun resource(name: String) = requireNotNull(javaClass.getResourceAsStream("/lensui/fonts/$name")) {
        "Missing LensUI font resource: $name"
    }.use { it.readBytes() }

    val bytes by lazy { resource("pixel.ttf") }
    val face by lazy { Font.createFont(Font.TRUETYPE_FONT,bytes.inputStream()).deriveFont(10f) }
    val files by lazy {
        mapOf(
            "assets/lensui/font/lensui/pixel.ttf" to bytes,
            "assets/lensui/font/lensui/pixel.json" to
                """{"providers":[{"type":"ttf","file":"lensui:lensui/pixel.ttf","size":10,"oversample":2,"shift":[0,1]},{"type":"reference","id":"minecraft:default"}]}""".toByteArray(),
            "assets/lensui/licenses/pixel-ofl.txt" to resource("pixel-ofl.txt")
        )
    }
}
