package com.hiusers.mc.lensui.integration

import com.hiusers.mc.lensui.assets.ShaderContribution
import java.util.UUID
import java.util.logging.Level
import java.util.logging.Logger

internal interface ShaderExtensionApi {
    fun register(contribution: ShaderContribution): AutoCloseable
    fun publishedSha1(): String?
    fun isApplied(player: UUID): Boolean
}

/** Changes to the registration and the installed bundle are serialized on the server thread. */
internal class ShaderRegistration(private val logger: Logger) : AutoCloseable {
    private data class Registration(
        val api: ShaderExtensionApi, val contribution: ShaderContribution, val handle: AutoCloseable,
    )

    @Volatile private var current: Registration? = null
    private val failedQueries = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun <T> install(api: ShaderExtensionApi?, contribution: ShaderContribution, publish: () -> T): T {
        val previous = current
        if (previous?.api == api && (previous == null || previous.contribution === contribution)) return publish()

        // Xerr replaces the same owner's entry for this ID. Closing an old handle releases only that registration.
        val next = api?.let { Registration(it, contribution, it.register(contribution)) }
        val result = try {
            publish()
        } catch (failure: Exception) {
            release(next)
            if (next != null && previous != null && previous.api == api) {
                current = null
                release(previous)
                try {
                    current = previous.copy(handle = previous.api.register(previous.contribution))
                } catch (restore: Exception) {
                    failure.addSuppressed(restore)
                }
            }
            throw failure
        }
        current = next
        failedQueries.clear()
        release(previous)
        return result
    }

    fun publishedSha1(): String? = query("publishedSha1", ShaderExtensionApi::publishedSha1)

    fun isApplied(player: UUID): Boolean = query("isApplied") { it.isApplied(player) } == true

    private fun <T> query(name: String, lookup: (ShaderExtensionApi) -> T): T? {
        val api = current?.api ?: return null
        return try {
            lookup(api)
        } catch (failure: Exception) {
            if (failedQueries.add(name)) logger.log(Level.WARNING, "LensUI · Xerr $name 查询失败。", failure)
            null
        }
    }

    override fun close() {
        val previous = current
        current = null
        failedQueries.clear()
        release(previous)
    }

    private fun release(registration: Registration?) {
        try {
            registration?.handle?.close()
        } catch (failure: Exception) {
            logger.log(Level.WARNING, "LensUI · 注销 Xerr 着色器扩展失败。", failure)
        }
    }
}
