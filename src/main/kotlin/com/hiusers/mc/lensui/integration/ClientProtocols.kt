package com.hiusers.mc.lensui.integration

import com.hiusers.mc.lensui.platform.MinecraftTarget
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.UUID
import java.util.logging.Logger

/** An active translator can rewrite Paper's handshake. Never use that value when Via is present. */
internal class ClientProtocols(private val log: Logger) {
    private class Via(val plugin: Plugin) {
        private val loader = plugin.javaClass.classLoader
        private val api = loader.loadClass("com.viaversion.viaversion.api.Via").getMethod("getAPI").invoke(null)
        private val query = loader.loadClass("com.viaversion.viaversion.api.ViaAPI")
            .getMethod("getPlayerProtocolVersion", UUID::class.java)
        private val number = query.returnType.getMethod("getVersion")

        fun protocol(id: UUID): Int? = query.invoke(api, id)?.let { number.invoke(it) as? Int }
    }

    private var binding: Via? = null
    private var warned = false

    fun target(player: Player): MinecraftTarget? {
        val via = Bukkit.getPluginManager().getPlugin("ViaVersion")
        if (binding?.plugin !== via || via?.isEnabled == false) binding = null
        return try {
            resolve(via != null, {
                if (via?.isEnabled == true) {
                    val current = binding ?: Via(via).also { binding = it }
                    current.protocol(player.uniqueId)
                } else null
            }, {
                val native = com.hiusers.mc.lensui.LensPlugin.serverTarget
                if (native.flatPrograms) native.protocol else player.protocolVersion
            })
        } catch (failure: Exception) {
            unavailable(failure)
        } catch (failure: LinkageError) {
            unavailable(failure)
        }
    }

    private fun unavailable(error: Throwable): MinecraftTarget? {
        if (!warned) log.warning("LensUI · 无法读取客户端协议，仅允许兼容渲染：${error.message}")
        warned = true
        return null
    }

    companion object {
        internal fun resolve(translated: Boolean, via: () -> Int?, native: () -> Int?): MinecraftTarget? =
            MinecraftTarget.fromProtocol(if (translated) via() else native())
    }
}
