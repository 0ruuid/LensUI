package com.hiusers.mc.lensui.integration

import com.hiusers.mc.lensui.assets.ShaderContribution
import com.hiusers.mc.lensui.assets.SHADER_EXTENSION_ID
import com.hiusers.mc.lensui.platform.MinecraftTarget
import com.hiusers.xerr.api.shader.ShaderExtensions
import org.bukkit.plugin.Plugin
import java.util.UUID

/** The optional Xerr dependency is confined to this adapter. */
@ConsistentCopyVisibility
internal data class XerrShaderApi private constructor(
    private val owner: Plugin,
    private val target: String,
    private val versions: List<String>,
) : ShaderExtensionApi {
    override fun register(contribution: ShaderContribution): AutoCloseable = call("register") {
        ShaderExtensions.register(owner, SHADER_EXTENSION_ID,
            contribution.files, contribution.hooks, *versions.toTypedArray())
    }

    override fun publishedSha1(): String? = call("publishedSha1") {
        ShaderExtensions.publishedSha1(SHADER_EXTENSION_ID, target)
    }

    override fun isApplied(player: UUID): Boolean = call("isApplied") {
        ShaderExtensions.isApplied(SHADER_EXTENSION_ID, player)
    }

    companion object {
        fun bind(owner: Plugin, provider: Plugin): Map<MinecraftTarget, XerrShaderApi> {
            val api = ShaderExtensions::class.java
            require(api.classLoader === provider.javaClass.classLoader) { "ShaderExtensions must be supplied by Xerr" }
            // Check the published shape before selecting Xerr as the pack authority.
            api.getMethod("register", Plugin::class.java, String::class.java, Map::class.java,
                Map::class.java, Array<String>::class.java)
            api.getMethod("publishedSha1", String::class.java, String::class.java)
            api.getMethod("isApplied", String::class.java, UUID::class.java)
            // Keep 26.2 compatible with the original 2.6.0 API. Do not guess support
            // for camera uniforms, linked varyings or OIT from a plugin version string.
            val capability = try {
                api.getMethod("cameraSceneVersions", String::class.java)
            } catch (_: NoSuchMethodException) {
                null
            }
            if (capability == null) {
                val baseline = MinecraftTarget.V262
                return mapOf(baseline to XerrShaderApi(owner, baseline.version, listOf(baseline.version)))
            }
            val supported = linkedMapOf<MinecraftTarget, XerrShaderApi>()
            for (target in MinecraftTarget.values()) {
                val group = (capability.invoke(null, target.version) as Array<*>).map { it as String }
                if (group.isEmpty()) continue
                require(target.acceptsSceneGroup(group)) { "Xerr 未提供匹配 ${target.version} 的完整相机场景版本组" }
                supported[target] = XerrShaderApi(owner, target.version, group)
            }
            require(supported.isNotEmpty()) { "Xerr 没有可用的相机场景版本组" }
            return supported
        }
    }

    private inline fun <T> call(method: String, action: () -> T): T = try {
        action()
    } catch (failure: LinkageError) {
        throw IllegalStateException("Xerr ShaderExtensions.$method could not link", failure)
    }
}
