package com.hiusers.mc.lensui.integration

import com.hiusers.mc.lensui.assets.ShaderContribution
import com.hiusers.mc.lensui.assets.SHADER_EXTENSION_ID
import com.hiusers.mc.lensui.assets.SHADER_EXTENSION_TARGET
import com.hiusers.xerr.api.shader.ShaderExtensions
import org.bukkit.plugin.Plugin
import java.util.UUID

/** The optional Xerr dependency is confined to this adapter. */
@ConsistentCopyVisibility
internal data class XerrShaderApi private constructor(private val owner: Plugin) : ShaderExtensionApi {
    override fun register(contribution: ShaderContribution): AutoCloseable = call("register") {
        ShaderExtensions.register(owner, SHADER_EXTENSION_ID,
            contribution.files, contribution.hooks, SHADER_EXTENSION_TARGET)
    }

    override fun publishedSha1(): String? = call("publishedSha1") {
        ShaderExtensions.publishedSha1(SHADER_EXTENSION_ID, SHADER_EXTENSION_TARGET)
    }

    override fun isApplied(player: UUID): Boolean = call("isApplied") {
        ShaderExtensions.isApplied(SHADER_EXTENSION_ID, player)
    }

    companion object {
        fun bind(owner: Plugin, provider: Plugin): XerrShaderApi {
            val api = ShaderExtensions::class.java
            require(api.classLoader === provider.javaClass.classLoader) { "ShaderExtensions must be supplied by Xerr" }
            // Check the published shape before selecting Xerr as the pack authority.
            api.getMethod("register", Plugin::class.java, String::class.java, Map::class.java,
                Map::class.java, Array<String>::class.java)
            api.getMethod("publishedSha1", String::class.java, String::class.java)
            api.getMethod("isApplied", String::class.java, UUID::class.java)
            return XerrShaderApi(owner)
        }
    }

    private inline fun <T> call(method: String, action: () -> T): T = try {
        action()
    } catch (failure: LinkageError) {
        throw IllegalStateException("Xerr ShaderExtensions.$method could not link", failure)
    }
}
