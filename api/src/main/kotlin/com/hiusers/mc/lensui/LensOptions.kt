package com.hiusers.mc.lensui

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.function.Consumer
import java.util.function.Function
import java.util.function.Supplier

internal class SourceSpec(val timeoutMillis: Long, val load: Supplier<out Map<String, *>>)

/** Per-open configuration. One-shot and paged sources share a namespace. */
class LensOptions {
    internal var viewportHint: LensViewport? = null
    internal var layoutHint: String? = null

    /** Select a responsive layout for this opening; vanilla clients do not report these values. */
    fun viewport(width: Int, height: Int, guiScale: Int) = apply {
        viewportHint = LensViewport(width,height,guiScale)
    }

    /** Explicit preference takes precedence over metrics. Use "default" for the base layout. */
    fun layout(name: String) = apply {
        require(name.matches(Regex("[a-z][a-z0-9_-]{0,47}")))
        layoutHint = name
    }

    internal val fields = linkedMapOf<String, Any>()
    internal val callbacks = mutableMapOf<String, Consumer<LensActionEvent>>()
    internal val sources = linkedMapOf<String, SourceSpec>()
    internal val cleanup = mutableListOf<Consumer<LensSession>>()
    internal val providers = linkedMapOf<String, PageProvider>()
    internal val hooks = mutableListOf<Hook>()
    internal val handlers = linkedMapOf<String, AsyncHandler>()

    fun listen(type: LensEventType, phase: LensPhase, listener: Consumer<LensEvent>) = apply {
        hooks += Hook(type, phase, listener)
    }
    fun onClick(id: String, handler: Consumer<LensEvent>) =
        listen(LensEventType.CLICK, LensPhase.BEFORE) { if (it.componentId == id) handler.accept(it) }
    fun beforeValueChange(id: String, handler: Consumer<LensEvent>) =
        listen(LensEventType.VALUE_CHANGE, LensPhase.BEFORE) { if (it.componentId == id) handler.accept(it) }
    fun onValueChange(id: String, handler: Consumer<LensEvent>) =
        listen(LensEventType.VALUE_CHANGE, LensPhase.AFTER) { if (it.componentId == id) handler.accept(it) }
    fun onAction(action: String, handler: Consumer<LensActionEvent>) = on(action, handler)
    @JvmOverloads
    fun onActionAsync(action: String, policy: LensActionPolicy = LensActionPolicy.IGNORE,
                      work: Function<LensIntent, out CompletionStage<out Map<String, *>>>) =
        onActionAsync(action, LensActionOptions(policy), work)
    fun onActionAsync(action: String, options: LensActionOptions,
                      work: Function<LensIntent, out CompletionStage<out Map<String, *>>>) = apply {
        require(action !in callbacks && action !in handlers) { "Duplicate action: $action" }
        handlers[action] = AsyncHandler(options, work)
    }
    private fun validate(id: String) {
        require(id.matches(Regex("[a-z][a-z0-9_-]{0,47}")) && id !in providers && id !in sources &&
            sources.size + providers.size < 16) { "Invalid or duplicate source: $id" }
    }
    @JvmOverloads
    fun pagedSource(id: String, policy: LensPagePolicy? = null, load: Function<LensPageRequest, LensPage>) =
        pagedSourceAsync(id, policy) { CompletableFuture.completedFuture(load.apply(it)) }

    @JvmOverloads
    fun pagedSourceAsync(id: String, policy: LensPagePolicy? = null,
                         load: Function<LensPageRequest, out CompletionStage<LensPage>>) = apply {
        validate(id)
        providers[id] = PageProvider(policy, load)
    }

    fun data(key: String, value: Any) = apply { fields[key] = value }
    fun on(action: String, callback: Consumer<LensActionEvent>) = apply {
        require(action !in handlers && action !in callbacks) { "Duplicate action: $action" }
        callbacks[action] = callback
    }
    fun onClose(callback: Consumer<LensSession>) = apply { cleanup.add(callback) }

    /** Runs on a worker. Capture IDs, not live Bukkit objects; do not mutate the returned data. */
    @JvmOverloads
    fun source(id: String, timeoutMillis: Long = 10000, load: Supplier<out Map<String, *>>) = apply {
        validate(id)
        require(timeoutMillis in 50L..120000L) { "Source timeout must be 50..120000 ms" }
        sources[id] = SourceSpec(timeoutMillis, load)
    }
}
