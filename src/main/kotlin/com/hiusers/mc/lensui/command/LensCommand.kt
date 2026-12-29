package com.hiusers.mc.lensui.command

/** Both /lensui and /lens use this dispatcher. A screen is never implied by the root command. */
internal sealed interface LensCommand {
    data object Help : LensCommand
    data class Open(val screen: String, val layout: String? = null) : LensCommand
    data object Close : LensCommand
    sealed interface Management : LensCommand
    data class Reload(val pack: String? = null) : Management
    data object Packs : Management
    data class Export(val pack: String) : Management
    data object Stats : Management

    companion object {
        fun parse(args: Array<out String>): LensCommand = when (args.firstOrNull()?.lowercase()) {
            "open" -> when {
                args.size !in 2..3 || args[1].isBlank() -> Help
                args.size == 2 -> Open(args[1])
                args[2].matches(Regex("--layout=[a-z][a-z0-9_-]{0,47}")) -> Open(args[1],args[2].substringAfter('='))
                else -> Help
            }
            "close" -> if (args.size == 1) Close else Help
            "reload" -> if (args.size <= 2) Reload(args.getOrNull(1)) else Help
            "packs" -> if (args.size == 1) Packs else Help
            "export" -> if (args.size == 2) Export(args[1]) else Help
            "stats" -> if (args.size == 1) Stats else Help
            else -> Help
        }

        fun help(label: String, admin: Boolean): List<String> = buildList {
            add("/$label open <界面名> [--layout=布局名]  打开指定界面，例如 profile:main")
            add("/$label close  关闭当前界面")
            if (admin) {
                add("/$label reload [包名]  重载全部或指定包")
                add("/$label packs  查看已加载的包")
                add("/$label export <包名>  导出已加载的包")
                add("/$label stats  查看会话统计")
            }
        }

        fun complete(args: Array<out String>, admin: Boolean, screens: Set<String>, packs: Set<String>): List<String> {
            val choices = when (args.size) {
                1 -> listOf("help", "open", "close") + if (admin) listOf("stats", "reload", "packs", "export") else emptyList()
                2 -> when (args[0].lowercase()) {
                    "open" -> screens
                    "reload", "export" -> if (admin) packs else emptySet()
                    else -> emptySet()
                }
                else -> emptyList()
            }
            return choices.filter { it.startsWith(args.last(), ignoreCase = true) }.sorted()
        }
    }
}
