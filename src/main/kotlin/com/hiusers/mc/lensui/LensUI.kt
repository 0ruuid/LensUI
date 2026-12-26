package com.hiusers.mc.lensui

import java.util.function.Consumer
import org.bukkit.entity.Player

/** Stable Java/Kotlin entry point. Keep the relocated TabooLib runtime out of public descriptors. */
object LensUI {
    /** Checks the currently installed screen catalog, including packs installed by reload. */
    @JvmStatic fun hasScreen(screen: String): Boolean = LensPlugin.hasScreen(screen)

    @JvmStatic fun session(player: Player): LensSession? = LensPlugin.session(player)

    /** Opens a screen on the player owner thread and reports the reason on failure. */
    @JvmStatic @JvmOverloads
    fun tryOpen(player: Player, screen: String, configure: Consumer<LensOptions>? = null): LensOpenResult =
        LensPlugin.tryOpen(player, screen, configure)

    @JvmStatic @JvmOverloads
    fun open(player: Player, screen: String, configure: Consumer<LensOptions>? = null): LensSession? =
        LensPlugin.open(player, screen, configure)
}
