package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.SourceSpec
import java.util.UUID
import java.util.function.Consumer
import java.util.function.Supplier

enum class LensState { ACTIVE, EDITING, CLOSING, CLOSED }
enum class LensCloseReason { USER, API, TIMEOUT, INVALIDATED, DISCONNECT, RELOAD, DISABLE, ERROR }
enum class LensLoadState { LOADING, READY, FAILED }

/** Player-owner-thread handle (entity scheduler on Folia). Collection getters return detached snapshots, never mutable session internals. */
interface LensSession {
    val sessionId: UUID
    val screenId: String
    val isOpen: Boolean
    val state: LensState
    val closeReason: LensCloseReason?
    val pageId: String
    val history: List<String>
    val canGoBack: Boolean
    val values: Map<String,String>
    val selectedId: String?
    fun push(page: String): Boolean
    fun replace(page: String): Boolean
    fun reset(page: String): Boolean
    fun back(): Boolean
    fun sourceState(id: String): LensLoadState?
    fun retry(id: String): Boolean
    fun reloadSource(id: String): Boolean
    fun update(key: String, value: Any)
    fun update(values: Map<String, *>)
    fun refresh()
    fun refresh(key: String)
    fun close()
}

class LensOptions {
    internal val fields = linkedMapOf<String,Any>()
    internal val callbacks = mutableMapOf<String,Consumer<LensActionEvent>>()
    internal val sources = linkedMapOf<String,SourceSpec>()
    internal val cleanup = mutableListOf<Consumer<LensSession>>()
    fun data(key:String, value:Any) = apply { fields[key]=value }
    fun on(action:String, callback:Consumer<LensActionEvent>) = apply { callbacks[action]=callback }
    fun onClose(callback: Consumer<LensSession>) = apply { cleanup.add(callback) }

    /** Runs on a worker. Capture IDs, not live Bukkit objects; do not mutate the returned data. */
    @JvmOverloads
    fun source(id: String, timeoutMillis: Long = 10000, load: Supplier<out Map<String,*>>) = apply {
        require(id.matches(Regex("[a-z][a-z0-9_-]{0,47}")) && id !in sources && sources.size < 16) { "Invalid or duplicate source: $id" }
        require(timeoutMillis in 50L..120000L) { "Source timeout must be 50..120000 ms" }
        sources[id] = SourceSpec(timeoutMillis, load)
    }
}
