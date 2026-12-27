package com.hiusers.mc.lensui.script

import taboolib.module.kether.*

/** One buffer per invocation. Only ScreenSession can apply effects to Bukkit, on its own tick. */
internal class ScriptChanges {
    val data = linkedMapOf<String,Any>()
    var refresh = false
    var navigation: String? = null; private set
    fun navigate(target: String) {
        check(navigation == null) { "Only one navigation, retry, close or emit per hook" }
        navigation = target
    }
}

private const val NS = "lensui"
private fun ScriptFrame.changes() = checkNotNull(script().get<ScriptChanges>("@lens_changes")) {
    "LensUI actions require a writable screen event"
}

object LensActions {
    @KetherParser(["lens-set"], namespace=NS, shared=false)
    fun set() = scriptParser { reader ->
        val key = reader.nextToken()
        require(key.matches(Regex("[a-zA-Z_][a-zA-Z0-9_.-]{0,63}"))) { "Invalid LensUI data key" }
        val value = reader.nextParsedAction()
        actionTake {
            val output = changes()
            run(value).thenApply { result ->
                require(result is String || result is Boolean || result is Number) { "lens-set expects a scalar" }
                output.data[key] = result
                script()["data_$key"] = result
                result
            }
        }
    }

    private fun targeted(mode: String) = scriptParser { reader ->
        val key=reader.nextToken()
        require(key.matches(Regex("[a-z][a-z0-9_-]{0,47}"))) { "Invalid LensUI target" }
        actionNow { changes().navigate("$mode:$key"); null }
    }

    @KetherParser(["lens-modal"], namespace=NS, shared=false)
    fun modal() = targeted("modal")

    @KetherParser(["lens-popover"], namespace=NS, shared=false)
    fun popover() = targeted("popover")

    @KetherParser(["lens-resolve"], namespace=NS, shared=false)
    fun resolve() = targeted("resolve")

    @KetherParser(["lens-dismiss"], namespace=NS, shared=false)
    fun dismiss() = scriptParser { actionNow { changes().navigate("dismiss"); null } }

    @KetherParser(["lens-page"], namespace=NS, shared=false)
    fun page() = targeted("page")

    @KetherParser(["lens-replace"], namespace=NS, shared=false)
    fun replace() = targeted("replace")

    @KetherParser(["lens-reset"], namespace=NS, shared=false)
    fun reset() = targeted("reset")

    @KetherParser(["lens-retry"], namespace=NS, shared=false)
    fun retry() = targeted("retry")

    @KetherParser(["lens-back"], namespace=NS, shared=false)
    fun back() = scriptParser { actionNow { changes().navigate("back"); null } }

    @KetherParser(["lens-emit"], namespace=NS, shared=false)
    fun emit() = scriptParser { reader ->
        val name=reader.nextToken()
        require(name.matches(Regex("[a-z][a-z0-9_-]{0,47}"))) { "Invalid LensUI intent" }
        actionNow { changes().navigate("emit:$name"); null }
    }

    @KetherParser(["lens-close"], namespace=NS, shared=false)
    fun close() = scriptParser { actionNow { changes().navigate("close"); null } }

    @KetherParser(["lens-refresh"], namespace=NS, shared=false)
    fun refresh() = scriptParser { actionNow { changes().refresh=true; null } }
}
