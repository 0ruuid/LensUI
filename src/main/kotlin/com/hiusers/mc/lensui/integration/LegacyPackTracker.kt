package com.hiusers.mc.lensui.integration

import io.netty.channel.*
import io.papermc.paper.network.ChannelInitializeListenerHolder
import net.kyori.adventure.key.Key
import net.minecraft.network.Connection
import net.minecraft.network.protocol.common.ClientboundResourcePackPopPacket
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** 1.21.4 has no Paper configuration events. Match the actual push and acknowledgement on one channel. */
internal class LegacyPackTracker(private val id: UUID) : AutoCloseable {
    private val key = Key.key("lensui", "configuration")
    private val active = ConcurrentHashMap.newKeySet<Channel>()
    private val confirmed = ConcurrentHashMap<Channel, ServerPackIdentity>()
    private val play = ConcurrentHashMap.newKeySet<Channel>()
    @Volatile private var enabled = true

    init {
        ChannelInitializeListenerHolder.addListener(key) { channel ->
            val pipeline = channel.pipeline()
            val connection = pipeline.get("packet_handler") as? Connection ?: return@addListener
            if (!enabled) return@addListener
            active.add(channel)
            pipeline.addBefore("packet_handler", key.asString(), object : ChannelDuplexHandler() {
                private var pending: ServerPackIdentity? = null
                override fun write(ctx: ChannelHandlerContext, msg: Any, promise: ChannelPromise) {
                    if (msg is ClientboundResourcePackPopPacket && msg.id.orElse(id) == id) {
                        pending = null
                        forget(channel)
                    }
                    if (msg is ClientboundResourcePackPushPacket && msg.id == id) {
                        forget(channel)
                        pending = if (connection.packetListener is ServerConfigurationPacketListenerImpl)
                            ServerPackIdentity(id, msg.hash) else null
                    }
                    ctx.write(msg, promise)
                }
                override fun channelRead(ctx: ChannelHandlerContext, msg: Any) {
                    if (msg is ServerboundResourcePackPacket && msg.id == id) {
                        val offered = pending
                        // A 1.20.1 client behind ViaBackwards can respond only after entering play.
                        // Only accept the outstanding configuration offer, never an unrelated play push.
                        if (enabled && offered != null &&
                            msg.action == ServerboundResourcePackPacket.Action.SUCCESSFULLY_LOADED) {
                            confirmed[channel] = offered
                            if (connection.packetListener !is ServerConfigurationPacketListenerImpl) {
                                play.add(channel)
                                pending = null
                            }
                        } else if (msg.action != ServerboundResourcePackPacket.Action.ACCEPTED &&
                            msg.action != ServerboundResourcePackPacket.Action.DOWNLOADED) {
                            pending = null
                            forget(channel)
                        }
                    }
                    ctx.fireChannelRead(msg)
                }
                override fun handlerRemoved(ctx: ChannelHandlerContext) {
                    active.remove(channel)
                    forget(channel)
                }
            })
        }
    }

    // ViaBackwards can acknowledge configuration before a 1.20.1 player accepts.
    // The real player response for protocol 763 arrives in play.
    fun lookup(channel: Channel, protocol: Int) =
        if (protocol == 763 && channel !in play) null else confirmed[channel]
    fun forget(channel: Channel) { confirmed.remove(channel); play.remove(channel) }

    override fun close() {
        enabled = false
        ChannelInitializeListenerHolder.removeListener(key)
        for (channel in active) channel.eventLoop().execute {
            val pipeline = channel.pipeline()
            pipeline.context(key.asString())?.let { pipeline.remove(it.handler()) }
        }
        confirmed.clear()
        play.clear()
    }
}
