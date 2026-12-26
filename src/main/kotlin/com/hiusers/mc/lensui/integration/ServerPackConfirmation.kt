package com.hiusers.mc.lensui.integration

import io.papermc.paper.connection.PaperCommonConnection
import io.papermc.paper.connection.PlayerConfigurationConnection
import net.kyori.adventure.resource.ResourcePackCallback
import net.kyori.adventure.resource.ResourcePackStatus
import net.minecraft.network.Connection
import net.minecraft.server.network.ServerCommonPacketListenerImpl
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl
import net.minecraft.server.network.config.ServerResourcePackConfigurationTask
import org.bukkit.Bukkit
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.entity.Player
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.WeakHashMap
import java.util.logging.Level
import java.util.logging.Logger

internal enum class PackAuthority {
    STANDALONE, XERR, UNAVAILABLE;

    fun expectedSha1(standalone: String, published: () -> String?): String? = when (this) {
        STANDALONE -> standalone
        XERR -> published()
        UNAVAILABLE -> null
    }

    fun permitsRendering(serverConfirmed: Boolean, xerrApplied: () -> Boolean) = when (this) {
        STANDALONE -> serverConfirmed
        XERR -> serverConfirmed || xerrApplied()
        UNAVAILABLE -> false
    }

    companion object {
        fun select(integrationEnabled: Boolean, xerrInstalled: Boolean, apiAvailable: Boolean) = when {
            !integrationEnabled || !xerrInstalled -> STANDALONE
            apiAvailable -> XERR
            else -> UNAVAILABLE
        }
    }
}

internal data class ServerPackIdentity(val id: UUID, val sha1: String) {
    fun matches(advertised: ServerPackIdentity?, published: String?): Boolean =
        advertised?.id == id && sha1.equals(advertised.sha1, ignoreCase = true) && matchesPublished(published)

    fun matchesPublished(published: String?): Boolean =
        published != null && sha1Pattern.matches(sha1) && sha1.equals(published, ignoreCase = true)

    companion object {
        private val sha1Pattern = Regex("[0-9a-fA-F]{40}")
    }
}

internal interface PackReceipt : AutoCloseable {
    fun advertised(): ServerPackIdentity?
    fun matches(player: Player, protocol: Int, advertised: ServerPackIdentity?, published: String?): Boolean
    fun forget(player: Player)
}

internal class ServerPackConfirmation(private val id: UUID, private val logger: Logger) : PackReceipt {
    val tracksChannel get() = legacy != null
    private var legacy: LegacyPackTracker? = null
    fun trackLegacy() { legacy = LegacyPackTracker(id) }

    private val confirmed = WeakHashMap<Connection, ServerPackIdentity>()
    private val callbacks = WeakHashMap<ServerConfigurationPacketListenerImpl, ResourcePackCallback>()
    private var enabled = true
    private var warned = false
    private val packetListener by lazy {
        // Paper 1.21.11 calls this field handle; 26.x calls it packetListener.
        PaperCommonConnection::class.java.declaredFields.single {
            it.type == ServerCommonPacketListenerImpl::class.java && !java.lang.reflect.Modifier.isStatic(it.modifiers)
        }.apply { isAccessible = true }
    }

    override fun advertised(): ServerPackIdentity? = Bukkit.getServer().serverResourcePack?.takeIf { it.id == id }
        ?.hash?.let { ServerPackIdentity(id, it) }

    fun observe(connection: PlayerConfigurationConnection) {
        if (!enabled || !Bukkit.isPrimaryThread()) return
        val offered = advertised() ?: return
        val listener = configurationListener(connection) ?: return
        val reference = WeakReference(listener)
        val callback = ResourcePackCallback { received, status, _ ->
            if (!Bukkit.isPrimaryThread() || !enabled || received != offered.id) return@ResourcePackCallback
            val source = reference.get() ?: return@ResourcePackCallback
            // The common listener checks the thread and dispatches the callback
            // before the configuration listener finishes its server resource-pack task.
            if (status == ResourcePackStatus.SUCCESSFULLY_LOADED &&
                source.currentTask?.type() == ServerResourcePackConfigurationTask.TYPE && offered == advertised()) {
                confirmed[source.connection] = offered
            }
        }
        // Paper uses a concurrent map. Preserve any callback already owned by another plugin.
        if (listener.packCallbacks.putIfAbsent(offered.id, callback) == null) callbacks[listener] = callback
    }

    override fun matches(player: Player, protocol: Int, advertised: ServerPackIdentity?, published: String?): Boolean {
        val connection = (player as CraftPlayer).handle.connection.connection
        return (legacy?.lookup(connection.channel,protocol) ?: confirmed[connection])?.matches(advertised, published) == true
    }

    @Suppress("UNNECESSARY_SAFE_CALL")
    override fun forget(player: Player) {
        // 1.21.4 also emits status during configuration, before a play listener exists.
        val connection = (player as CraftPlayer).handle.connection?.connection ?: return
        legacy?.forget(connection.channel)
        confirmed.remove(connection)
    }

    fun forget(connection: PlayerConfigurationConnection) {
        configurationListener(connection)?.let { confirmed.remove(it.connection) }
    }

    private fun configurationListener(connection: PlayerConfigurationConnection): ServerConfigurationPacketListenerImpl? = try {
        packetListener.get(connection) as? ServerConfigurationPacketListenerImpl
    } catch (failure: Exception) {
        if (!warned) logger.log(Level.WARNING, "LensUI · 无法跟踪 Paper 的登录资源包确认。", failure)
        warned = true
        null
    }

    override fun close() {
        enabled = false
        legacy?.close()
        for ((listener, callback) in callbacks) listener.packCallbacks.remove(id, callback)
        callbacks.clear()
        confirmed.clear()
    }
}
