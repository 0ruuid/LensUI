package com.hiusers.mc.lensui.script

import taboolib.library.kether.QuestActionParser
import taboolib.library.kether.QuestRegistry
import taboolib.library.kether.QuestService
import taboolib.module.kether.ScriptContext
import taboolib.module.kether.ScriptService
import java.util.Optional

/** Kether 6.5 ships JavaScript/JEXL adapters in its own module. Filter parser lookups
 * before resolve() can compile them, including nested actions and qualified tokens.
 * This is local to LensUI's loader, not a change to the shared TabooLib registry.
 * Only trusted administrators should be able to install or modify scripts. */
internal object ScreenQuestService : QuestService<ScriptContext> by ScriptService {
    private val delegate = ScriptService.registry
    private val blocked = setOf("$", "js", "javascript", "jexl", "jexl3", "calc", "calculate", "invoke",
        "inline", "function", "eval", "import", "release", "scoreboard")
    private val domains = setOf("kether", "lensui")
    private fun checkId(id: String) {
        require(id.substringAfterLast(':').lowercase() !in blocked) { "Not a LensUI Kether action: $id" }
        if (':' in id) require(id.substringBefore(':') in domains) { "Unsupported namespace: $id" }
    }
    private val scoped = object : QuestRegistry by delegate {
        override fun getParser(id:String, namespace:List<String>): Optional<QuestActionParser> {
            checkId(id)
            return regionParser(id,delegate.getParser(id,namespace.filter { it in domains }))
        }
        override fun getParser(id:String, namespace:String): Optional<QuestActionParser> {
            checkId(id); require(namespace in domains)
            return regionParser(id,delegate.getParser(id,namespace))
        }
        override fun getParser(id:String): Optional<QuestActionParser> {
            checkId(id)
            return regionParser(id,delegate.getParser(id))
        }
    }
    override fun getRegistry() = scoped
}
