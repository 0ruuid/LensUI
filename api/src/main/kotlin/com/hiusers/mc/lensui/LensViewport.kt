package com.hiusers.mc.lensui

/** Optional client metrics, in framebuffer pixels and effective GUI scale (not the Auto setting). */
data class LensViewport(val width: Int, val height: Int, val guiScale: Int) {
    init {
        require(width in 1..65535 && height in 1..65535 && guiScale in 1..128) { "Invalid viewport" }
    }

    val guiWidth get() = (width + guiScale - 1) / guiScale
    val guiHeight get() = (height + guiScale - 1) / guiScale
    val aspect get() = width.toDouble() / height
}
