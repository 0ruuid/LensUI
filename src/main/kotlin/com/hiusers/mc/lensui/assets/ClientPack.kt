package com.hiusers.mc.lensui.assets

import com.hiusers.mc.lensui.platform.MinecraftTarget

internal const val BASE_PACK_FILE = "LensUI-26.2.zip"
internal const val PACK_FILE = "LensUI.zip"
internal typealias SceneSet = Map<MinecraftTarget, ShaderContribution>

/** Compile every program from the same clean baseline. Only shaders vary by protocol. */
internal object ClientPack {
    private val targets = MinecraftTarget.values().sortedBy { it.protocol }
    private const val META = "pack.mcmeta"
    private fun isShader(path: String) = path.startsWith("assets/minecraft/shaders/") ||
        path.startsWith("assets/lensui/shaders/")

    private val metadata = run {
        fun format(target: MinecraftTarget) = "[${target.major},${target.minor}]"
        val entries = targets.drop(1).joinToString(",") {
            """{"directory":"${it.overlay}","formats":[${it.major},${it.major}],"min_format":${format(it)},"max_format":${format(it)}}"""
        }
        val range = """"min_format":${format(targets.first())},"max_format":${format(targets.last())}"""
        """{"pack":{"description":"LensUI","pack_format":${targets.first().major},"supported_formats":[${targets.first().major},${targets.last().major}],$range},"overlays":{"entries":[$entries]}}""".encodeToByteArray()
    }

    fun assemble(assets: MutableMap<String, ByteArray>, previous: SceneSet): SceneSet {
        val base = assets.filterKeys(::isShader)
        check(base.isNotEmpty() && META in assets) { "Missing embedded shader pack" }
        assets.keys.removeAll(base.keys)
        assets[META] = metadata
        val shared = assets.filterKeys { it.startsWith("assets/lensui/") }
        return targets.associateWith { target ->
            val layer = base.toMutableMap()
            ShaderCompiler(target).compile(layer)
            layer.remove(META)
            // 1.20.1 has no overlays. Keep its stages under unique names so a modern
            // client never picks an old pass merely because it exists at the root.
            val root = target == MinecraftTarget.V12001
            val resources = if (root) FlatPrograms.root(layer) else layer
            for ((path, bytes) in resources) {
                val destination = if (root) path else "${target.overlay}/$path"
                check(assets.putIfAbsent(destination, bytes) == null) {
                    "Duplicate ${target.version} overlay resource: $path"
                }
            }
            // Xerr places the unprefixed resources into its own exact target overlay.
            val scene = ShaderContribution.from(shared + layer, target)
            previous[target]?.takeIf(scene::sameContent) ?: scene
        }
    }
}
