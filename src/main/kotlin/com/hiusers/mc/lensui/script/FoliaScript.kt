package com.hiusers.mc.lensui.script

import com.hiusers.mc.lensui.LensPlugin
import com.hiusers.mc.lensui.platform.SessionScheduler
import taboolib.common.platform.function.console
import taboolib.common.runtime.ScopedContext
import taboolib.library.kether.ArgTypes
import taboolib.library.kether.QuestActionParser
import taboolib.module.kether.*
import taboolib.module.kether.action.game.ActionCommand
import java.util.concurrent.CompletableFuture
import java.util.Optional

/** Never resume a script from the global tick or an async completion. The player's
 * session drains this invocation's queue on its entity tick, after validity checks. */
internal class FoliaScript(program: Script) : ScriptContext(ScriptService,program) {
    val queue = ScriptQueue()

    fun dispatch(command: String): CompletableFuture<Any?> {
        val owner = ScopedContext.currentOrNull() ?: error("Missing Kether plugin context")
        return queue.submit(LensPlugin::onGlobal) {
            ScopedContext.runWith(owner) { console().performCommand(command) }
        }
    }
}

/** Adapt only this loader's Kether actions, never the shared TabooLib registry. */
internal fun regionParser(id: String, original: Optional<QuestActionParser>): Optional<QuestActionParser> {
    if (!SessionScheduler.regionized || original.isEmpty) return original
    val replacement: QuestActionParser = when (id.substringAfterLast(':').lowercase()) {
        "wait", "delay", "sleep" -> scriptParser { reader ->
            val ticks = reader.next(ArgTypes.DURATION).toMillis() / 50
            actionTake { (script() as FoliaScript).queue.delay(ticks) }
        }
        "command" -> scriptParser { reader ->
            val action = original.get().resolve<Void>(reader) as ActionCommand
            require(action.type != ActionCommand.Type.OPERATOR) { "Temporary OP is not supported by LensUI on Folia" }
            if (action.type == ActionCommand.Type.PLAYER) action else actionTake {
                val ctx = script() as FoliaScript
                val viewer = player().name
                run(action.command).thenCompose { raw ->
                    val command = raw.toString().trimIndent().replace("@sender","console").replace("@p",viewer)
                    ctx.dispatch(command)
                }
            }
        }
        else -> return original
    }
    return Optional.of(replacement)
}
