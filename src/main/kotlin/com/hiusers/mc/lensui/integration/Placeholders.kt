package com.hiusers.mc.lensui.integration

import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player

/** Optional soft dependency. Only configured tokens are evaluated, never text supplied by a player. */
internal fun placeholders(player: Player): (String) -> String {
    val plugin=Bukkit.getPluginManager().getPlugin("PlaceholderAPI") ?: return { "" }
    val method=runCatching {
        plugin.javaClass.classLoader.loadClass("me.clip.placeholderapi.PlaceholderAPI")
            .getMethod("setPlaceholders", OfflinePlayer::class.java, String::class.java)
    }.getOrNull() ?: return { "" }
    return { key ->
        if(!plugin.isEnabled) "" else runCatching { method.invoke(null,player,"%$key%") as String }.getOrDefault("")
            .replace(Regex("§.|[\\p{Cc}]"),"")
    }
}
