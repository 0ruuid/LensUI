package com.hiusers.mc.lensui.core

import com.hiusers.mc.lensui.*
import java.util.UUID
import java.util.concurrent.Executor

/** A paged source owns exactly one viewport/query. Sources are private to a session. */
internal class PageController(
    private val state: TreeState, providers: Map<String,PageProvider>,
    viewer: UUID, session: UUID, workers: Executor, decode: (Map<String,*>) -> Dataset,
    private val notify: (LensEventType,String) -> Unit
) {
    private val bindings=state.bindings
    private val screen=bindings.screen
    private val entries=providers.mapValues { (name,provider) ->
        val node=screen.nodes.singleOrNull { it.repeat?.source == name }
        require(node != null && node.type in setOf(Kind.GRID,Kind.SCROLL) && !node.fitContent && node.scrollSpec.onEnd == null) {
            "$name: expected one bounded scroll/grid without onEnd"
        }
        val spec=checkNotNull(node.repeat)
        val declaration=screen.sources[name]
        val grid=node.type==Kind.GRID
        val policy=provider.policy ?: declaration?.policy ?: LensPagePolicy()
        val cells=node.columns*spec.rows
        require(!grid || policy.pageSize%cells==0) { "$name: pageSize must be a multiple of grid capacity ($cells)" }
        val search=declaration?.search ?: spec.filter
        val pager=PagedRows(name,viewer,session,policy,provider,workers,decode)
        bindings.remote.add(name)
        Entry(node,spec,search,pager)
    }

    private class Entry(val node: Node,val spec: RepeatSpec,val search: String?,val pager: PagedRows) {
        var published: LensPageStatus? = null
        var active = false
        var turn = 0
        var loadingAnnounced = false
    }

    private var closed = false
    private var generation = 0L

    init {
        bindings.turnRemote = ::control
    }

    /** Notify after the mutation: listeners can close, navigate or replace a query. */
    private inline fun <T> Entry.modify(action: PagedRows.() -> T): T {
        val before = pager.cancelled
        val result = pager.action()
        if (pager.cancelled != before) {
            loadingAnnounced = false
            turn = 0
            notify(LensEventType.SOURCE_CANCELLED, pager.name)
        }
        return result
    }

    private fun Entry.deactivate() {
        active = false
        modify { cancel() }
    }

    fun leave() {
        generation++
        for (entry in entries.values) {
            if (closed) return
            if (entry.active) entry.deactivate()
        }
    }

    private fun visible(key: String) = entries[key]?.takeIf {
        !closed && it.active && state.layout.node(it.node.id) != null
    }

    fun retry(key: String) = visible(key)?.pager?.retry() == true

    fun refresh(key: String) = visible(key)?.let { entry ->
        entry.turn = 0
        entry.modify { refresh() }
    } == true

    fun seek(key: String, offset: Long): Boolean {
        val entry = visible(key) ?: return false
        return entry.modify {
            if (!seek(offset)) return@modify false
            entry.turn = 0
            true
        }
    }

    fun cancel(key: String) = visible(key)?.modify { cancel() } == true

    fun get(name: String) = entries[name]?.pager
    fun stats() = "source_us_p95_max=${entries.values.maxOfOrNull { it.pager.requestMicros.p95() } ?: 0L} " +
        "cache_bytes_est=${entries.values.sumOf { it.pager.cachedBytes }} " +
        "cached_rows=${entries.values.sumOf { it.pager.status.loadedCount }} requests=${entries.values.sumOf { it.pager.requests }} " +
        "prefetch_extra=${entries.values.maxOfOrNull { kotlin.math.abs(it.pager.lead.extra) } ?: 0} " +
        "active_requests=${entries.values.count { it.pager.inFlight }} cache_hits=${entries.values.sumOf { it.pager.hits }} " +
        "cancelled=${entries.values.sumOf { it.pager.cancelled }} discarded=${entries.values.sumOf { it.pager.discarded }}"

    fun edit(edits: List<RowEdit>) {
        for ((name,ops) in edits.groupBy { it.source }) {
            if (closed) return
            val entry=entries[name] ?: continue
            val spec=entry.spec
            val fields=listOfNotNull(spec.sort,spec.match?.column).toMutableSet()
            if (!state.values[entry.search].isNullOrBlank()) {
                if (spec.searchFields.isEmpty()) fields += ops.flatMap { it.rows }.flatMap { it.keys }
                else fields += spec.searchFields
            }
            entry.modify { edit(ops, bindings.store(name), fields, visible(name) != null) }
        }
    }

    /** Buttons, wheel input and LensSource share the same viewport steps. */
    fun control(key: String, by: Int): Boolean {
        val entry = visible(key) ?: return false
        if (by == 0) return false
        if (entry.node.type != Kind.GRID) return entry.pager.more(by > 0)
        val step = by.coerceIn(-1,1)
        if (state.turnCached(entry.node, step)) {
            // The viewer reversed course before a remote turn completed.
            if (entry.turn != 0) {
                entry.turn = 0
                entry.modify { cancel() }
            }
            return true
        }
        if (!entry.pager.more(step > 0)) return false
        entry.turn = step
        return true
    }

    fun tick(prefetch: Boolean = true): Boolean {
        val frame = generation
        var dirty = false
        for ((name,entry) in entries) {
            if (closed || frame != generation) break
            val n = entry.node
            val pager = entry.pager
            val spec = entry.spec
            if (state.layout.node(n.id) == null) {
                if (entry.active) entry.deactivate()
                continue
            }
            val filters = spec.match?.let { mapOf(it.column to bindings.dataset.fields[it.dataKey].orEmpty()) }.orEmpty()
            val query = RemoteQuery(state.values[entry.search].orEmpty().trim(),
                spec.sort?.let { LensSort(it,spec.descending xor state.values[spec.reverseField].toBoolean()) },filters)
            val revision = pager.revision
            entry.modify { change(query) }
            if (closed || frame != generation) break
            if (!entry.active) pager.resume()
            entry.active = true
            if (revision != pager.revision) {
                state.resetWindow(n.id)
                entry.turn = 0
            }

            if (prefetch && n.type == Kind.SCROLL && pager.policy.prefetch > 0) {
                val pitch = (spec.rowHeight + n.gap).toDouble()
                val current = state.offset(n.id)
                pager.lead.observe(pager.status.offset + current / pitch,
                    (state.targetOffset(n.id) - current) / pitch, pager.policy.pageSize)
            } else pager.lead.reset()

            // Publish loading once before polling even when a provider completes inline.
            val completed = if (pager.loading && !entry.loadingAnnounced) null
                else pager.tick(state.layout.ranges[n.id], prefetch && n.type == Kind.SCROLL)
            val status = pager.status
            val edits = if (n.type == Kind.SCROLL) pager.consumeDelta() else null
            val rows = pager.consume()
            val received = rows != null || edits != null
            val previous = entry.published
            val started = pager.loading && !entry.loadingAnnounced
            if (previous == status && !received && !started && completed == null) continue
            entry.loadingAnnounced = pager.loading
            entry.published = status
            publish(entry, status)
            if (edits != null) {
                state.applyUpdates(null,emptySet(),edits)
            } else if (rows != null) {
                val patch = Dataset.read(emptyMap<String,Any>()).withRows(name,rows)
                val gridPage = if (n.type == Kind.GRID) {
                    val capacity = n.columns * spec.rows
                    val page = if (completed == LensPageDirection.NEXT || completed == LensPageDirection.PREVIOUS) {
                        val shift = ((previous?.offset ?: 0L) - status.offset) / capacity
                        (bindings.pages[n.id] ?: 0) + entry.turn + shift.toInt()
                    } else 0
                    n.id to page.coerceIn(0, (rows.size - 1).coerceAtLeast(0) / capacity)
                } else null
                state.applyUpdates(patch,emptySet(),gridPage = gridPage)
            } else state.refresh(key = "load.$name")
            dirty = true

            when {
                completed != null -> {
                    entry.turn = 0
                    notify(LensEventType.SOURCE_LOADED,name)
                    if (!closed && generation == frame && received &&
                        (completed == LensPageDirection.NEXT || completed == LensPageDirection.PREVIOUS)) {
                        notify(LensEventType.PAGE_APPENDED,name)
                    }
                }
                started -> notify(LensEventType.SOURCE_LOADING,name)
                status.state == LensPageState.FAILED && previous?.state != status.state ->
                    notify(LensEventType.SOURCE_FAILED,name)
            }
        }
        return dirty
    }

    private fun publish(entry: Entry, status: LensPageStatus) {
        val n = entry.node
        val pager = entry.pager
        val name = pager.name
        val prefix="load.$name."
        fun put(key:String,value:Any) { bindings.status[prefix+key]=value.toString() }
        put("state",status.state.name.lowercase())
        put("loading",pager.loading)
        put("initial",status.state==LensPageState.INITIAL_LOADING)
        put("skeleton",status.state==LensPageState.INITIAL_LOADING)
        put("ready",status.state==LensPageState.READY)
        put("failed",status.state==LensPageState.FAILED)
        put("retryable",status.state==LensPageState.FAILED)
        put("error",status.error.orEmpty())
        put("empty",status.state==LensPageState.EMPTY)
        put("appending",status.state==LensPageState.APPENDING)
        put("prepending",status.state==LensPageState.PREPENDING)
        put("refreshing",status.state==LensPageState.REFRESHING)
        put("hasNext",status.hasNext); put("hasPrevious",status.hasPrevious)
        put("end",!status.hasNext && status.state==LensPageState.READY)
        put("loadedCount",status.loadedCount); put("totalCount",status.totalCount ?: "")
        put("offset",status.offset)
        bindings.pageStatuses[n.id]=status
        bindings.remoteEdges[n.id]=status.hasPrevious to status.hasNext
    }

    fun close() {
        closed = true
        bindings.turnRemote = null
        entries.values.forEach { it.pager.close() }
    }
}
