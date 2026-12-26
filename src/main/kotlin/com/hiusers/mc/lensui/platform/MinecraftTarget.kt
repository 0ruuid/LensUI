package com.hiusers.mc.lensui.platform

/** Protocol, shader family and resource format are independent of the compiled Paper baseline. */
internal enum class MinecraftTarget(
    val version: String, val protocol: Int, val major: Int, val minor: Int = 0,
    vararg val patches: String,
) {
    V12104("1.21.4", 769, 46),
    V12108("1.21.8", 772, 64),
    V12109("1.21.9", 773, 69, 0, "1.21.10"),
    V12111("1.21.11", 774, 75),
    V261("26.1", 775, 84, 0, "26.1.1", "26.1.2"),
    V262("26.2", 776, 88),
    V263("26.3", 777, 97, 1),
    V264("26.4", 778, 104);

    val legacyClock get() = protocol < 774
    val mannequin get() = protocol >= 773
    val separateText get() = protocol <= 775
    val oit get() = this == V263 || this == V264
    val overlay get() = "lens_$protocol"

    /** The extension must not silently widen the protocol or register a partial patch family. */
    fun acceptsSceneGroup(group: List<String>): Boolean =
        if (this == V12108) group.size == 2 && "1.21.7" in group && version in group
        else group.size == patches.size + 1 && version in group && patches.all { it in group }

    companion object {
        private val byProtocol = values().associateBy { it.protocol }
        fun fromProtocol(protocol: Int?): MinecraftTarget? = byProtocol[protocol]

        fun resolve(version: String) = values().singleOrNull { it.version == version || version in it.patches }
            ?: error("Unsupported Paper $version; expected 1.21.4, 1.21.8–11, 26.1.x, 26.2, 26.3 or 26.4")
    }
}
