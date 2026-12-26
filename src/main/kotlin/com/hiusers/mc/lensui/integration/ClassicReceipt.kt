package com.hiusers.mc.lensui.integration

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.*
import com.github.retrooper.packetevents.protocol.packettype.PacketType
import com.github.retrooper.packetevents.protocol.player.User
import com.github.retrooper.packetevents.wrapper.configuration.client.WrapperConfigClientResourcePackStatus
import com.github.retrooper.packetevents.wrapper.configuration.server.WrapperConfigServerResourcePackSend
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientResourcePackStatus
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerResourcePackSend
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** 1.20.1 sends its offer in play; 1.20.2 added configuration; pack IDs arrived in 1.20.3. */
internal class ClassicReceipt(private val id: UUID, private val protocol: Int) :
    PacketListenerAbstract(PacketListenerPriority.MONITOR), PackReceipt {
    private val api = PacketEvents.getAPI()
    private val pending = ConcurrentHashMap<User, ServerPackIdentity>()
    private val confirmed = ConcurrentHashMap<User, ServerPackIdentity>()
    init { api.eventManager.registerListener(this) }

    @Suppress("DEPRECATION")
    override fun advertised(): ServerPackIdentity? {
        val hash: String? = Bukkit.getServer().resourcePackHash
        return hash?.takeIf { it.length == 40 }?.let { ServerPackIdentity(id,it) }
    }

    private fun offer(user: User, key: UUID?, hash: String) {
        if (protocol >= 765 && key != id) return
        confirmed.remove(user)
        pending[user] = ServerPackIdentity(id, hash)
    }

    override fun onPacketSend(event: PacketSendEvent) {
        if (event.isCancelled) return
        when (event.packetType) {
            PacketType.Configuration.Server.RESOURCE_PACK_SEND ->
                WrapperConfigServerResourcePackSend(event).let { offer(event.user,it.packId,it.hash) }
            PacketType.Play.Server.RESOURCE_PACK_SEND ->
                WrapperPlayServerResourcePackSend(event).let { offer(event.user,it.packId,it.hash) }
            PacketType.Configuration.Server.RESOURCE_PACK_REMOVE, PacketType.Play.Server.RESOURCE_PACK_REMOVE -> clear(event.user)
        }
    }

    override fun onPacketReceive(event: PacketReceiveEvent) {
        if (event.isCancelled) return
        val (key,result) = when (event.packetType) {
            PacketType.Configuration.Client.RESOURCE_PACK_STATUS ->
                WrapperConfigClientResourcePackStatus(event).let { it.packId to it.result.name }
            PacketType.Play.Client.RESOURCE_PACK_STATUS ->
                WrapperPlayClientResourcePackStatus(event).let { it.packId to it.result.name }
            else -> return
        }
        if (protocol >= 765 && key != id) return
        when (result) {
            "ACCEPTED","DOWNLOADED" -> Unit
            "SUCCESSFULLY_LOADED" -> pending.remove(event.user)?.let { confirmed[event.user] = it }
            else -> clear(event.user)
        }
    }

    override fun matches(player: Player, protocol: Int, advertised: ServerPackIdentity?, published: String?): Boolean {
        val user = api.playerManager.getUser(player) ?: return false
        return confirmed[user]?.matches(advertised,published) == true
    }
    // Before 1.20.3 Bukkit has no per-request ID. Xerr still publishes the exact
    // archive hash. Only trust a matching, observed send + success on this same user.
    fun appliedWithoutId(player: Player, published: String): Boolean {
        if (protocol >= 765) return false
        val user = api.playerManager.getUser(player) ?: return false
        return confirmed[user]?.matchesPublished(published) == true
    }

    private fun clear(user: User) { pending.remove(user); confirmed.remove(user) }
    override fun forget(player: Player) { api.playerManager.getUser(player)?.let(::clear) }
    override fun onUserDisconnect(event: UserDisconnectEvent) = clear(event.user)
    override fun close() {
        api.eventManager.unregisterListener(this)
        pending.clear()
        confirmed.clear()
    }
}
