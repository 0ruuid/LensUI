package com.hiusers.mc.lensui.core

import com.hiusers.mc.lensui.*
import com.hiusers.mc.lensui.LensPageDirection.*
import com.hiusers.mc.lensui.LensPageState.*
import java.util.UUID
import java.util.concurrent.*

internal data class RemoteQuery(val search: String, val sort: LensSort?, val filters: Map<String,String>)

/** A contiguous, bounded window. Only one call is current per source; replacing the
 * call revokes its right to publish even if the database ignores interruption. */
internal class PagedRows(
    val name: String, private val viewer: UUID, private val session: UUID,
    val policy: LensPagePolicy, private val provider: PageProvider, private val workers: Executor,
    private val decode: (Map<String,*>) -> Dataset, private val now: () -> Long = System::nanoTime
) {
    private data class Block(val offset: Long, val rows: List<Row>, val next: String?, val prev: String?, val bytes: Long)
    private data class Target(val direction: LensPageDirection, val offset: Long, val cursor: String?)
    private val blocks = ArrayDeque<Block>()
    private var query: RemoteQuery? = null
    private var request: Target? = null
    private var call: WorkerCall<LensPage>? = null
    private var waitUntil: Long? = null
    private var orderDirty = false
    var revision = 0L; private set
    private var sequence = 0L
    private var version: Long? = null
    private var total: Long? = null
    private var state = IDLE
    private var error: String? = null
    private var lastFirst = 0
    private var lastEnd = 0
    private var forward = true
    private var paused = false
    private var disposed = false
    private val offsetMode get() = policy.mode == LensPaging.OFFSET
    private val first get() = blocks.firstOrNull()
    private val last get() = blocks.lastOrNull()
    private val count get() = blocks.sumOf { it.rows.size }
    private val hasNext get() = last?.let {
        if (offsetMode) !exhausted && it.offset+it.rows.size < (total ?: Long.MAX_VALUE) && it.rows.size == policy.pageSize
        else it.next != null
    } == true
    private val hasPrev get() = first?.let { if (offsetMode) it.offset > 0 else it.prev != null } == true
    val status get() = LensPageStatus(state,count,total,hasNext,hasPrev,error,revision,first?.offset ?: 0)
    val loading get() = call != null || waitUntil != null
    private var launchedAt = 0L
    val requestMicros = MetricSamples()
    val lead = PrefetchLead()
    val cachedBytes get() = blocks.sumOf { it.bytes }
    var hits = 0L; private set
    var cancelled = 0L; private set
    private val stale = java.util.concurrent.atomic.AtomicLong()
    val discarded get() = stale.get()
    private var exhausted=false
    private var pendingLimit=0
    private var seenRange=false
    private var waitForMotion=false
    val inFlight get() = call != null
    val requests get() = sequence
    val rows get() = blocks.flatMap { it.rows }
    private var changed = false
    private var delta: List<RowEdit>? = null
    fun consumeDelta(): List<RowEdit>? {
        val batch = delta ?: return null
        delta=null
        changed=false
        return batch
    }
    fun consume(): List<Row>? = if (changed) rows.also { changed=false; delta=null } else null

    fun change(next: RemoteQuery) {
        if (query == next || disposed) return
        val debounce = query?.search?.let { it != next.search } == true
        cancel()
        revision++
        orderDirty = false
        query = next
        lead.reset()
        request = null
        error = null
        blocks.clear()
        delta=null
        version = null
        total = null
        changed = true
        lastFirst=0; lastEnd=0; forward=true; exhausted=false; seenRange=false; waitForMotion=false
        paused=false
        if (debounce && policy.debounceMillis > 0) {
            waitUntil = now() + TimeUnit.MILLISECONDS.toNanos(policy.debounceMillis)
            state = INITIAL_LOADING
        } else launch(Target(INITIAL,0,null))
    }

    /** Cancel work, not its last stable result. An empty block is a completed
     * query; a failed target belongs to retry(), even after leaving the page. */
    fun cancel(): Boolean {
        if (!loading) return false
        cancelled++
        call?.cancel()
        call = null
        waitUntil = null
        request = null
        paused = true
        state = when {
            blocks.isEmpty() -> IDLE
            count == 0 -> EMPTY
            else -> READY
        }
        return true
    }

    fun resume() {
        if (!paused || disposed) return
        paused = false
        if (orderDirty) launch(Target(REFRESH,0,null))
        else if (state == IDLE) launch(Target(INITIAL,0,null))
    }

    fun close() {
        disposed = true
        cancel()
        blocks.clear()
        delta = null
        changed = false
    }
    fun refresh(): Boolean {
        if (disposed || query == null) return false
        cancel()
        revision++
        return launch(Target(REFRESH,0,null))
    }
    fun seek(offset: Long): Boolean {
        if (disposed || !offsetMode || query == null || offset < 0 || offset > Long.MAX_VALUE-policy.pageSize ||
            total?.let { offset >= it && offset != 0L } == true) return false
        cancel()
        revision++
        return launch(Target(SEEK,offset,null))
    }
    fun retry() = state == FAILED && request?.let(::launch) == true

    fun more(next: Boolean): Boolean {
        if (loading || state == FAILED || orderDirty || (if (next) !hasNext else !hasPrev)) return false
        val target = if (next) last!!.let { Target(NEXT,it.offset+it.rows.size,it.next) }
            else first!!.let { Target(PREVIOUS,(it.offset-policy.pageSize).coerceAtLeast(0),it.prev) }
        return launch(target)
    }

    private fun launch(target: Target): Boolean {
        val q=query ?: return false
        if (disposed || loading) return false
        paused=false
        error=null
        request=target
        state=when(target.direction) {
            INITIAL -> INITIAL_LOADING
            REFRESH, SEEK -> if (count==0) INITIAL_LOADING else REFRESHING
            NEXT -> APPENDING
            PREVIOUS -> PREPENDING
        }
        launchedAt=now()
        val rev=revision
        val id=++sequence
        val source=name
        val player=viewer
        val sessionId=session
        val limit=if (offsetMode && target.direction==PREVIOUS)
            minOf(policy.pageSize.toLong(),first!!.offset).toInt() else policy.pageSize
        pendingLimit=limit
        val load=provider.load
        val staleResults=stale
        call=WorkerCall(workers,now,policy.timeoutMillis,{ staleResults.incrementAndGet() }) { token ->
            load.apply(LensPageRequest(player,sessionId,source,target.cursor,target.offset,limit,q.search,q.sort,
                q.filters,target.direction,rev,id,token))
        }
        return true
    }

    /** Only a successfully accepted response can produce a load event. */
    fun tick(range: IntRange?, auto: Boolean = true): LensPageDirection? {
        if (disposed || paused) return null
        waitUntil?.let {
            if (now() - it >= 0) {
                waitUntil = null
                launch(Target(if (orderDirty) REFRESH else INITIAL, 0, null))
            }
            return null
        }
        val pending = call
        if (pending != null) {
            val result=pending.poll() ?: return null
            call=null
            val elapsed = now() - launchedAt
            requestMicros.add(elapsed / 1000)
            try {
                val target = requireNotNull(request)
                accept(target,result.getOrThrow())
                lead.measured(elapsed)
                return target.direction
            } catch (failure: Exception) {
                state=FAILED
                error=when (if (failure is CompletionException) failure.cause else failure) {
                    is TimeoutException -> "timeout"
                    is RejectedExecutionException -> "busy"
                    is IllegalArgumentException -> "invalid"
                    else -> "failed"
                }
            }
            return null
        }
        if (!auto || state != READY || range == null || range.isEmpty()) return null
        val first=range.first
        val end=range.last+1
        if (first!=lastFirst) {
            forward=first>lastFirst
            waitForMotion=false
        }
        if (seenRange && (end!=lastEnd || first!=lastFirst)) hits++
        seenRange=true
        lastFirst=first
        lastEnd=end
        // An undersized cache must never walk the entire database while idle.
        if (waitForMotion) return null
        val prediction = if (policy.prefetch > 0) lead.extra else 0
        if (prediction != 0) forward = prediction > 0
        val margin = minOf(policy.prefetch + kotlin.math.abs(prediction), policy.pageSize-1)
        // Avoid prefetching into the visible region when a small cache is full.
        val keep = if (blocks.size >= policy.cachePages) {
            if (forward) first >= blocks.first().rows.size else count-end >= blocks.last().rows.size
        } else true
        if (!keep) return null
        if ((forward || !hasPrev) && hasNext && count-end <= margin) more(true)
        else if (!forward && hasPrev && first <= margin) more(false)
        return null
    }

    private fun weight(rows: List<Row>) = rows.sumOf { row ->
        96L + row.visuals().size*1024L + row.entries.sumOf { 64L + 2L*(it.key.length+it.value.length) }
    }

    private fun accept(target: Target, page: LensPage) {
        require(page.rows.size<=pendingLimit && (page.total ?: 0)>=0)
        for (cursor in listOfNotNull(page.nextCursor,page.previousCursor)) require(cursor.length in 1..2048)
        val incoming = decode(mapOf(name to page.rows)).lists.getValue(name)
        val append=target.direction==NEXT
        val prepend=target.direction==PREVIOUS
        val replace=!append && !prepend
        if (!replace) {
            require(version == null || page.version == version) { "Changed snapshot" }
            if (append && incoming.isEmpty() && page.nextCursor==null) {
                if (offsetMode) exhausted=true
                else blocks[blocks.lastIndex]=blocks.last().copy(next=null)
                total=page.total ?: total
                state=READY
                request=null
                return
            }
            require(incoming.isNotEmpty()) { "Empty continuation" }
            val ids=blocks.flatMapTo(hashSetOf()) { block -> block.rows.map { it.getValue("id") } }
            require(incoming.none { it["id"] in ids }) { "Repeated row" }
            if (!offsetMode) require((if (append) page.nextCursor else page.previousCursor) != target.cursor)
        }
        require(incoming.isNotEmpty() || page.nextCursor == null)
        if (replace && target.direction==REFRESH && version!=null && page.version!=null && page.version<version!!)
            throw IllegalArgumentException("Stale snapshot")
        if (prepend && offsetMode) require(incoming.size==pendingLimit) { "Non-contiguous previous page" }
        val offset = if (prepend && !offsetMode) maxOf(0,first!!.offset-incoming.size) else target.offset
        val block=Block(offset,incoming,page.nextCursor,page.previousCursor,weight(incoming))
        require(block.bytes <= policy.cacheBytes)
        val priorOffset=first?.offset ?: 0L
        val removed=mutableListOf<Row>()
        val window = if (replace) ArrayDeque<Block>() else ArrayDeque(blocks)
        if (prepend) window.addFirst(block) else window.addLast(block)
        while (window.size>policy.cachePages || window.sumOf { it.bytes }>policy.cacheBytes) {
            removed += (if (prepend) window.removeLast() else window.removeFirst()).rows
        }
        if (!offsetMode && window.first().offset>0) require(window.first().prev != null) {
            "A bounded reversible cursor window needs previousCursor"
        }
        if (replace) {
            lead.reset()
            orderDirty = false
            version=page.version; total=page.total; forward=true
            lastFirst=0; lastEnd=0; seenRange=false; waitForMotion=false; exhausted=false
        }
        else if (page.total != null) total=page.total
        val evicted=!replace && window.size <= blocks.size
        if (prepend && evicted) exhausted=false
        delta=if (replace || changed || window.size==1) null else buildList {
            if (removed.isNotEmpty()) add(RowEdit(name,RowOp.REMOVE,removed))
            add(RowEdit(name,if (append) RowOp.APPEND else RowOp.PREPEND,incoming))
        }
        blocks.clear(); blocks.addAll(window)
        changed=true
        error=null
        state=if (count==0) EMPTY else READY
        request=null
        if (append || prepend) {
            lastFirst = maxOf(0,lastFirst + (priorOffset-window.first().offset).toInt())
            forward=append
            if (evicted) {
                waitForMotion=true
                seenRange=true
            }
        }
    }

    /** Project local stock updates into resident blocks; never revive a deleted row
     * from a pending fetch. Structural/order changes require an authoritative reload. */
    fun edit(edits: List<RowEdit>, store: RowStore, dependencies: Set<String>, active: Boolean) {
        if (disposed || query == null) return
        val dirty = hashSetOf<String>()
        var reorder = false
        for (edit in edits) {
            if (edit.op != RowOp.PATCH) {
                invalidate(active)
                return
            }
            for (row in edit.rows) {
                if (row.keys.any(dependencies::contains)) reorder = true
                val id = row.getValue("id")
                if (store.get(id) != null) dirty += id
            }
        }
        // Non-query fields outside this window will be read on demand. Never
        // clear the viewport or queue a full reload for an off-window stock tick.
        if (dirty.isEmpty() && !reorder) return
        if (!reorder && !orderDirty && loading && (request?.direction == REFRESH || request?.direction == SEEK)) {
            cancel()
            revision++
            paused = false
        }
        for (i in blocks.indices) {
            val old = blocks[i]
            if (old.rows.any { it["id"] in dirty }) {
                val updated = old.rows.map { store.get(it.getValue("id")) ?: it }
                blocks[i] = old.copy(rows = updated, bytes = weight(updated))
            }
        }
        if (cachedBytes > policy.cacheBytes) return invalidate(active)
        if (reorder || orderDirty && inFlight && dirty.isNotEmpty()) scheduleReorder(active)
    }

    /** Keep locally patched rows visible while the provider recomputes order.
     * A burst extends one timer, not a sequence of cancelled database reads. */
    private fun scheduleReorder(active: Boolean) {
        if (!orderDirty || waitUntil == null) {
            cancel()
            revision++
            orderDirty = true
            error = null
            request = null
        }
        paused = !active
        state = if (count == 0) INITIAL_LOADING else REFRESHING
        if (!active) {
            waitUntil = null
            state = if (blocks.isEmpty()) IDLE else if (count == 0) EMPTY else READY
        } else if (policy.debounceMillis == 0L) {
            launch(Target(REFRESH,0,null))
        } else {
            waitUntil = now() + TimeUnit.MILLISECONDS.toNanos(policy.debounceMillis)
        }
    }

    private fun invalidate(active: Boolean) {
        cancel()
        orderDirty = false
        blocks.clear()
        delta = null
        changed = true
        total = null
        request = null
        error = null
        state = IDLE
        paused = !active
        revision++
        if (active) launch(Target(REFRESH,0,null))
    }
}
