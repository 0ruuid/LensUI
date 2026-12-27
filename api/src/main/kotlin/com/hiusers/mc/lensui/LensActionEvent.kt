package com.hiusers.mc.lensui

import org.bukkit.entity.Player
import org.bukkit.event.HandlerList
import org.bukkit.event.player.PlayerEvent

/** A UI intent, not permission to run a command or modify inventory. All values are untrusted. */
class LensActionEvent(player: Player, val screenId: String, val pageId: String, val componentId: String,
                      val action: String, val values: Map<String, String>, val itemId: String?, val session: LensSession,
                      val row: Map<String, String> = emptyMap()) : PlayerEvent(player) {
    val overlayInstanceId = session.overlays.top()?.instanceId
    val rowId get() = itemId
    override fun getHandlers() = HANDLERS
    companion object {
        private val HANDLERS = HandlerList()
        @JvmStatic fun getHandlerList() = HANDLERS
    }
}
