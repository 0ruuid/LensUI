package com.hiusers.mc.lensui.script

import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.platform.SessionScheduler
import org.bukkit.entity.Player
import taboolib.common.TabooLib
import taboolib.common.runtime.ScopedContext
import taboolib.common.platform.function.adaptPlayer
import taboolib.module.kether.Script
import taboolib.module.kether.ScriptContext
import taboolib.module.kether.action.ActionLiteral
import taboolib.module.kether.KetherScriptLoader
import java.util.concurrent.CompletableFuture
import java.util.logging.Level
import java.util.logging.Logger

/** Compilation belongs to the candidate bundle. No global shell cache or parser setting changes. */
internal class KetherBook(screenId:String, definitions: ScreenScripts) {
    // Bukkit command and scheduler callbacks do not automatically bind the TabooLib 6.5 owner.
    val owner = TabooLib.contextOf(KetherBook::class.java)
    val programs=definitions.sources.mapValues { (name,source) ->
        try {
            val text = if (source.startsWith("def ")) source else "def main = {\n$source\n}"
            val script = ScopedContext.callWith(owner) {
                KetherScriptLoader().load(ScreenQuestService, "lensui:$screenId:$name", text.toByteArray(), listOf("lensui"))
            }
            require(script.getBlock("main").isPresent) { "Missing def main" }
            for (block in script.blocks.values) for (entry in block.actions) {
                val literal=entry.action as? ActionLiteral<*> ?: continue
                require(!literal.isMisspelled) { "Unrecognized Kether action: ${literal.value}" }
            }
            script
        } catch (e: Exception) {
            throw IllegalArgumentException("$screenId.scripts.$name: ${e.message}", e)
        }
    }
}

/** Waiting scripts are private to a viewer. Futures are polled, never waited on by Bukkit or Netty. */
internal class KetherRuntime(private val book: KetherBook, private val player:Player,
                             private val screenId:String, private val logger:Logger) {
    private class Job(val key:String, val name:String, val context:ScriptContext, val result:CompletableFuture<*>,
                      val deadline:Int, val complete:()->Unit)
    private val pending=linkedMapOf<String,Job>()
    private var disposed=false

    private fun start(name:String, variables:Map<String,Any>, output:ScriptChanges?):ScriptContext {
        SessionScheduler.requireOwner(player)
        val program:Script=book.programs.getValue(name)
        val context = if (SessionScheduler.regionized) FoliaScript(program) else ScriptContext.create(program)
        return context.apply {
            sender=adaptPlayer(player)
            this["screen"]=screenId
            for ((k,v) in variables) this[k]=v
            if(output!=null) this["@lens_changes"]=output
        }
    }
    private fun execute(name:String, variables:Map<String,Any>, output:ScriptChanges?) = ScopedContext.callWith(book.owner) {
        val context=start(name,variables,output)
        try {
            context to context.runActions()
        } catch (failure: Exception) {
            runCatching { stop(context) }
            throw failure
        }
    }
    private fun stop(context: ScriptContext) = ScopedContext.runWith(book.owner) {
        (context as? FoliaScript)?.queue?.discard()
        context.terminate()
    }
    private fun failed(name:String,error:Exception) {
        logger.log(Level.WARNING,"LensUI Kether: $screenId.scripts.$name (${player.uniqueId})",error)
    }

    /** Conditions and teardown must settle immediately. Waiting or failing never grants a click. */
    fun immediate(name:String, variables:Map<String,Any>):Boolean {
        return try {
            val (context,future)=execute(name,variables,null)
            if(!future.isDone) {
                stop(context)
                error("A condition or close hook may not suspend")
            }
            val value=future.getNow(null)
            value==true || value==1 || value=="1" || value=="true"
        } catch(e:Exception) { failed(name,e); false }
    }

    fun launch(name:String, variables:Map<String,Any>, age:Int, apply:(ScriptChanges)->Unit) {
        if(disposed) return
        val key="${variables["overlayInstance"] ?: 0L}:${variables["component"]}:${variables["event"]}:$name"
        // Only the most recent form value should be committed. Other repeat clicks are ignored.
        if(variables["event"]=="change") pending.remove(key)?.let { stop(it.context) }
        if(key in pending || pending.size>=16) return
        try {
            val output=ScriptChanges()
            val (context,future)=execute(name,variables,output)
            val job=Job(key,name,context,future,age+600) { apply(output) }
            when {
                disposed -> stop(context)
                future.isDone -> finish(job)
                else -> pending[key]=job
            }
        } catch(e:Exception) { failed(name,e) }
    }
    private fun finish(job:Job) {
        try {
            check(job.result.isDone)
            job.result.getNow(null)
            if(!disposed && player.isOnline) job.complete()
        } catch(e:Exception) { failed(job.name,e) }
    }
    fun tick(age:Int) {
        if(pending.isEmpty()) return
        for(job in pending.values.toList()) {
            if(pending[job.key]!==job) continue
            if (job.context is FoliaScript && age < job.deadline) {
                ScopedContext.runWith(book.owner) { job.context.queue.tick() }
                if (pending[job.key] !== job) continue
            }
            if(job.result.isDone) {
                pending.remove(job.key); finish(job)
            } else if(age>=job.deadline) {
                pending.remove(job.key); stop(job.context)
                logger.warning("LensUI Kether timed out: $screenId.scripts.${job.name}")
            }
        }
    }
    // Folia retirement has no player owner: avoid invoking any third-party close hooks.
    fun retire() {
        disposed = true
        pending.values.forEach { (it.context as? FoliaScript)?.queue?.discard() }
        pending.clear()
    }

    fun cancelLayer(instance: Long) {
        for (key in pending.keys.filter { it.startsWith("$instance:") }) {
            pending.remove(key)?.let { runCatching { stop(it.context) } }
        }
    }

    fun cancel(dispose:Boolean=false) {
        if(dispose) disposed=true
        val jobs=pending.values.toList()
        pending.clear()
        for(job in jobs) runCatching { stop(job.context) }
    }
}
