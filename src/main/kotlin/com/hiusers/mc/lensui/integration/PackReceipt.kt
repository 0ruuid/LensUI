package com.hiusers.mc.lensui.integration

import org.bukkit.entity.Player
import java.util.UUID

internal enum class PackAuthority {
    STANDALONE, XERR, UNAVAILABLE;

    fun expectedSha1(standalone: String, published: () -> String?): String? = when (this) {
        STANDALONE -> standalone
        XERR -> published()
        UNAVAILABLE -> null
    }

    fun permitsRendering(serverConfirmed: Boolean, xerrApplied: () -> Boolean) = when (this) {
        STANDALONE -> serverConfirmed
        XERR -> serverConfirmed || xerrApplied()
        UNAVAILABLE -> false
    }

    companion object {
        fun select(integrationEnabled: Boolean, xerrInstalled: Boolean, apiAvailable: Boolean) = when {
            !integrationEnabled || !xerrInstalled -> STANDALONE
            apiAvailable -> XERR
            else -> UNAVAILABLE
        }
    }
}

internal data class ServerPackIdentity(val id: UUID, val sha1: String) {
    fun matches(advertised: ServerPackIdentity?, published: String?): Boolean =
        advertised?.id == id && sha1.equals(advertised.sha1, ignoreCase = true) && matchesPublished(published)

    fun matchesPublished(published: String?): Boolean =
        published != null && sha1Pattern.matches(sha1) && sha1.equals(published, ignoreCase = true)

    companion object {
        private val sha1Pattern = Regex("[0-9a-fA-F]{40}")
    }
}

/** ViaBackwards can answer configuration before a 1.20.1 client accepts.
 * A translated play acknowledgement must still match the outstanding offer. */
internal data class PackProgress(private val identity: ServerPackIdentity,
                                 private val success: Boolean = false, private val play: Boolean = false) {
    fun loaded(inPlay: Boolean) = copy(success = true, play = play || inPlay)
    fun confirmed(viewer: Int) = identity.takeIf { success && (viewer != 763 || play) }
}

internal interface PackReceipt : AutoCloseable {
    fun advertised(): ServerPackIdentity?
    fun matches(player: Player, protocol: Int, advertised: ServerPackIdentity?, published: String?): Boolean
    fun forget(player: Player)
}
