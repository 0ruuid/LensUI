package com.hiusers.mc.lensui.command

import com.hiusers.mc.lensui.assets.ScreenBundle
import org.bukkit.command.CommandSender
import org.bukkit.command.PluginCommand
import org.bukkit.entity.Player

/** Resolve IDs against the live catalog, including after a scoped package reload. */
internal class LensCommands(
    private val catalog: () -> ScreenBundle,
    private val open: (Player, String, String?) -> Unit,
    private val close: (Player) -> Unit,
    private val reload: (CommandSender, String?) -> Unit,
    private val export: (CommandSender, String) -> Unit,
    private val stats: (CommandSender) -> Unit,
) {
    fun register(command: PluginCommand) {
        command.setExecutor { sender, _, label, args ->
            execute(sender, label, LensCommand.parse(args))
            true
        }
        command.setTabCompleter { sender, _, _, args ->
            val bundle = catalog()
            if (args.size == 3 && args[0].equals("open",true))
                return@setTabCompleter bundle.screens[args[1]]?.breakpoints.orEmpty()
                    .map { "--layout=" + it.id }.filter { it.startsWith(args[2]) }
            LensCommand.complete(args, sender.hasPermission(ADMIN), bundle.screens.keys, bundle.packages.keys)
        }
    }

    private fun execute(sender: CommandSender, label: String, request: LensCommand) {
        val admin = sender.hasPermission(ADMIN)
        if (request is LensCommand.Management && !admin) {
            sender.sendMessage("需要 $ADMIN 权限")
            return
        }
        when (request) {
            LensCommand.Help -> LensCommand.help(label, admin).forEach { sender.sendMessage(it) }
            is LensCommand.Open -> when {
                sender !is Player -> sender.sendMessage("请在游戏内使用 /$label open <界面名>")
                request.layout != null && request.layout != "default" &&
                    catalog().screens[request.screen]?.breakpoints.orEmpty().none { it.id == request.layout } ->
                    sender.sendMessage("LensUI · 未知布局：${request.layout}")
                else -> open(sender,request.screen,request.layout)
            }
            LensCommand.Close -> if (sender is Player) close(sender)
                else sender.sendMessage("请在游戏内使用 /$label close")
            is LensCommand.Reload -> reload(sender, request.pack)
            is LensCommand.Export -> export(sender, request.pack)
            LensCommand.Stats -> stats(sender)
            LensCommand.Packs -> {
                val packages = catalog().packages.toSortedMap()
                if (packages.isEmpty()) sender.sendMessage("LensUI · 没有已加载的包。")
                for ((id, pack) in packages) {
                    sender.sendMessage("$id ${pack.version} · ${pack.screens.size} 个界面")
                }
            }
        }
    }

    private companion object {
        const val ADMIN = "lensui.reload"
    }
}
