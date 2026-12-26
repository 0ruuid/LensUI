package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.*
import org.bukkit.Bukkit
import java.util.function.Consumer
import java.util.logging.Level
import java.util.logging.Logger

internal class SessionEvents(initial: List<Hook>, private val log: Logger,
                             private val owner: () -> Unit) : LensEvents {
    private val hooks = initial.toMutableList()
    private val dispatching = mutableSetOf<Pair<LensEventType,LensPhase>>()
    override fun listen(type: LensEventType, phase: LensPhase, listener: Consumer<LensEvent>): LensSubscription {
        owner()
        val hook = Hook(type,phase,listener)
        hooks.add(hook)
        return LensSubscription { if (hooks.isNotEmpty()) { owner(); hooks.remove(hook) } }
    }
    private val bridged = setOf(LensEventType.OPEN,LensEventType.CLOSE,LensEventType.ACTION,
        LensEventType.NAVIGATE,LensEventType.ERROR,LensEventType.INVALIDATE)
    fun observed(type: LensEventType, phase: LensPhase) =
        hooks.any { it.type==type && it.phase==phase } ||
            (type in bridged && LensEvent.getHandlerList().registeredListeners.isNotEmpty())

    fun emit(event: LensEvent): Boolean {
        val key = event.type to event.phase
        if (!dispatching.add(key)) return false
        try {
            if (event.type in bridged && LensEvent.getHandlerList().registeredListeners.isNotEmpty())
                Bukkit.getPluginManager().callEvent(event)
            for (hook in hooks.toList()) {
                if (hook.type!=event.type || hook.phase!=event.phase) continue
                try { hook.listener.accept(event) } catch (e: Exception) {
                    log.log(Level.WARNING,"LensUI listener failed: ${event.type}",e)
                    event.cancel()
                }
            }
            return !event.isCancelled
        } finally { dispatching.remove(key) }
    }
    fun clear() = hooks.clear()
}
