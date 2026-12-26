package com.hiusers.mc.lensui.integration

import com.hiusers.mc.lensui.assets.SceneSet
import com.hiusers.mc.lensui.platform.MinecraftTarget
import java.util.UUID
import java.util.logging.Logger

/** Each protocol has different shader bodies. Nest the per-target transactions so that
 * an error in any group or the final ZIP publication rolls back all preceding groups. */
internal class SceneRegistrations(logger: Logger) : AutoCloseable {
    private val registrations = MinecraftTarget.values().associateWith { ShaderRegistration(logger) }

    fun <T> install(
        apis: Map<MinecraftTarget, ShaderExtensionApi>,
        scenes: SceneSet,
        publish: () -> T,
    ): T {
        val commit = registrations.entries.toList().foldRight(publish) { (target, registration), next ->
            { registration.install(apis[target], scenes.getValue(target), next) }
        }
        return commit()
    }

    fun publishedSha1(target: MinecraftTarget) = registrations.getValue(target).publishedSha1()
    fun isApplied(target: MinecraftTarget, player: UUID) = registrations.getValue(target).isApplied(player)
    override fun close() = registrations.values.forEach { it.close() }
}
