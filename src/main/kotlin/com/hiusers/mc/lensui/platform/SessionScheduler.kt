package com.hiusers.mc.lensui.platform

import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin

/** The global task never traverses player state on Folia. Keep Paper-only descriptors
 * in FoliaTasks so Spigot can link the common scheduler without Paper classes. */
internal object SessionScheduler {
    val regionized = runCatching {
        Class.forName("io.papermc.paper.threadedregions.RegionizedServer", false, javaClass.classLoader)
    }.isSuccess

    fun owns(player: Player) = if (regionized) FoliaTasks.owns(player) else Bukkit.isPrimaryThread()

    fun requireOwner(player: Player) {
        check(owns(player)) { "LensUI requires the player's owning thread" }
    }

    fun global(plugin: Plugin, work: () -> Unit) {
        if (regionized) FoliaTasks.submit(plugin, work) else work()
    }

    fun reply(plugin: Plugin, sender: org.bukkit.command.CommandSender, message: String) {
        if (regionized && sender is Player && !owns(sender)) FoliaTasks.reply(plugin,sender,message)
        else sender.sendMessage(message)
    }

    fun timer(plugin: Plugin, work: () -> Unit): AutoCloseable {
        if (regionized) return FoliaTasks.global(plugin, work)
        val task = Bukkit.getScheduler().runTaskTimer(plugin, Runnable(work), 1L, 1L)
        return AutoCloseable { task.cancel() }
    }

    fun follow(plugin: Plugin, player: Player, retired: () -> Unit, tick: () -> Unit): AutoCloseable {
        if (regionized) return FoliaTasks.follow(plugin, player, retired, tick)
        return timer(plugin, tick)
    }
}

private object FoliaTasks {
    fun owns(player: Player) = Bukkit.isOwnedByCurrentRegion(player)

    fun reply(plugin: Plugin, player: Player, message: String) {
        player.scheduler.run(plugin, { player.sendMessage(message) }, null)
    }

    fun submit(plugin: Plugin, work: () -> Unit) =
        Bukkit.getGlobalRegionScheduler().execute(plugin, Runnable(work))

    fun global(plugin: Plugin, work: () -> Unit): AutoCloseable {
        val task = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, { work() }, 1L, 1L)
        return AutoCloseable { task.cancel() }
    }

    fun follow(plugin: Plugin, player: Player, retired: () -> Unit, tick: () -> Unit): AutoCloseable {
        val task = checkNotNull(player.scheduler.runAtFixedRate(plugin, { tick() }, Runnable(retired), 1L, 1L)) {
            "Player retired before LensUI could start"
        }
        return AutoCloseable { task.cancel() }
    }
}
