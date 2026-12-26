package com.hiusers.mc.lensui.integration

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.*
import com.github.retrooper.packetevents.protocol.packettype.PacketType
import com.github.retrooper.packetevents.protocol.player.User
import com.github.retrooper.packetevents.wrapper.configuration.client.WrapperConfigClientResourcePackStatus
import com.github.retrooper.packetevents.wrapper.configuration.server.WrapperConfigServerResourcePackSend
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientResourcePackStatus
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerResourcePackSend
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerResourcePackRemove
import com.github.retrooper.packetevents.wrapper.configuration.server.WrapperConfigServerResourcePackRemove
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** 1.20.1 sends its offer in play; 1.20.2 added configuration; pack IDs arrived in 1.20.3. */
internal class PacketReceipt(private val id: UUID, private val protocol: Int) :
    PacketListenerAbstract(PacketListenerPriority.MONITOR), PackReceipt {
    private val api = PacketEvents.getAPI()
    private val offers = ConcurrentHashMap<User, PackProgress>()
    init { api.eventManager.registerListener(this) }

    @Suppress("DEPRECATION")
    override fun advertised(): ServerPackIdentity? {
        val hash: String? = Bukkit.getServer().resourcePackHash
        return hash?.takeIf { it.length == 40 }?.let { ServerPackIdentity(id,it) }
    }

    private fun offer(user: User, key: UUID?, hash: String) {
        if (protocol >= 765 && key != id) return
        offers[user] = PackProgress(ServerPackIdentity(id,hash))
    }

    override fun onPacketSend(event: PacketSendEvent) {
        if (event.isCancelled) return
        when (event.packetType) {
            PacketType.Configuration.Server.RESOURCE_PACK_SEND ->
                WrapperConfigServerResourcePackSend(event).let { offer(event.user,it.packId,it.hash) }
            PacketType.Play.Server.RESOURCE_PACK_SEND ->
                WrapperPlayServerResourcePackSend(event).let { offer(event.user,it.packId,it.hash) }
            PacketType.Configuration.Server.RESOURCE_PACK_REMOVE ->
                remove(event.user,WrapperConfigServerResourcePackRemove(event).packId)
            PacketType.Play.Server.RESOURCE_PACK_REMOVE ->
                remove(event.user,WrapperPlayServerResourcePackRemove(event).packId)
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
            "SUCCESSFULLY_LOADED" -> offers.computeIfPresent(event.user) { _, offer ->
                offer.loaded(event.packetType == PacketType.Play.Client.RESOURCE_PACK_STATUS)
            }
            else -> clear(event.user)
        }
    }

    override fun matches(player: Player, protocol: Int, advertised: ServerPackIdentity?, published: String?): Boolean {
        val user = api.playerManager.getUser(player) ?: return false
        return offers[user]?.confirmed(protocol)?.matches(advertised,published) == true
    }
    // Before 1.20.3 Bukkit has no per-request ID. Xerr still publishes the exact
    // archive hash. Only trust a matching, observed send + success on this same user.
    fun appliedWithoutId(player: Player, published: String): Boolean {
        if (protocol >= 765) return false
        val user = api.playerManager.getUser(player) ?: return false
        return offers[user]?.confirmed(protocol)?.matchesPublished(published) == true
    }

    private fun remove(user: User, key: UUID?) {
        if (key == null || key == id) clear(user)
    }

    private fun clear(user: User) { offers.remove(user) }
    override fun forget(player: Player) { api.playerManager.getUser(player)?.let(::clear) }
    override fun onUserDisconnect(event: UserDisconnectEvent) = clear(event.user)
    override fun close() {
        api.eventManager.unregisterListener(this)
        offers.clear()
    }
}
