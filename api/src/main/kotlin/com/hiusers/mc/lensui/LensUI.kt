package com.hiusers.mc.lensui

import org.bukkit.entity.Player
import java.util.function.Consumer

internal interface LensProvider {
    fun hasScreen(id: String): Boolean
    fun session(player: Player): LensSession?
    fun tryOpen(player: Player, screen: String, configure: Consumer<LensOptions>?): LensOpenResult
    fun open(player: Player, screen: String, configure: Consumer<LensOptions>? = null): LensSession?
}

/** Compile only; the server plugin supplies this class and installs the provider. */
object LensUI {
    @Volatile internal var provider: LensProvider? = null

    /** Test whether a named screen or package entry is installed. */
    @JvmStatic fun hasScreen(screen: String): Boolean = provider?.hasScreen(screen) == true

    @JvmStatic fun session(player: Player): LensSession? = provider?.session(player)

    /** Call on the player owner thread; failures do not send chat messages. */
    @JvmStatic @JvmOverloads
    fun tryOpen(player: Player, screen: String, configure: Consumer<LensOptions>? = null) =
        provider?.tryOpen(player, screen, configure) ?: LensOpenResult(null, LensOpenFailure.NOT_READY)

    /** Like tryOpen, but reports the failure to the player. */
    @JvmStatic @JvmOverloads
    fun open(player: Player, screen: String, configure: Consumer<LensOptions>? = null) =
        provider?.open(player, screen, configure)
}
