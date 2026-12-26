package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.*
import com.hiusers.mc.lensui.LensEventType.*
import com.hiusers.mc.lensui.assets.*
import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.integration.placeholders
import com.hiusers.mc.lensui.platform.MinecraftTarget
import com.hiusers.mc.lensui.platform.SessionScheduler
import com.hiusers.mc.lensui.platform.TextDisplayMetrics
import com.hiusers.mc.lensui.script.KetherBook
import com.hiusers.mc.lensui.script.KetherRuntime
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.Collections
import java.util.function.Consumer
import java.util.logging.Logger

/** Netty only enqueues immutable input. Rendering, config and Bukkit always stay on the player owner thread. */
internal class ScreenSession(private val player: Player, override val screenId: String, private val config: TreeScreen,
                             art: Art, val clientTarget: MinecraftTarget?, viewer: MinecraftTarget?, options: LensOptions, book: KetherBook,
                             private val log: Logger, private val workers: java.util.concurrent.Executor, private val timeout: SessionTimeout,
                             private val terminate: (LensCloseReason) -> Unit) : LensSession {
    val id = player.uniqueId
    private val port = PacketInput(player,config,clientTarget,TextDisplayMetrics.forViewer(viewer))
    private val stage = port.stage
    private val anchor = stage.anchor
    private val input = port.input
    private val window get() = port.window
    private var lastSlot by port::lastSlot
    private val start = player.location
    private val local = stage.local
    private val callbacks = options.callbacks.toMap()
    private val view = TreeView(stage, config, player.name, art, Bindings(config,player.name,
        config.defaults.merge(snapshots(options.fields)),placeholders(player)))
    private val cleanup = options.cleanup.toList()
    private val updates = SessionUpdates()
    private val remoteKeys=options.providers.keys.toSet()
    private val jobs = SourceJobs(options.sources, workers, view.state.bindings.status,
        { patch -> updates.add(patch) }, { data ->
            require(data.keys.none { it in remoteKeys }) { "A source cannot replace a paged list" }
            snapshots(data)
        },
        { source, error -> log.warning("LensUI $screenId source $source: $error") })
    override val sessionId = java.util.UUID.randomUUID()
    override var closeReason: LensCloseReason? = null; private set
    override val isOpen get() = !closed
    override val state get() = when {
        closed -> LensState.CLOSED
        !opening -> LensState.CREATED
        !opened -> LensState.OPENING
        view.state.closing -> LensState.CLOSING
        view.state.field != null -> LensState.EDITING
        else -> LensState.ACTIVE
    }
    override val pageId get() = view.state.page
    override val history get() = view.state.history
    override val canGoBack get() = view.state.canGoBack
    override val values get() = view.state.values.toMap()
    override val selectedId get(): String? {
        SessionScheduler.requireOwner(player)
        if (!closed) applyUpdates()
        return view.state.bindings.selectedId
    }
    override fun sourceState(id: String): com.hiusers.mc.lensui.LensLoadState? {
        SessionScheduler.requireOwner(player)
        val provider = paging.get(id) ?: return jobs.state(id)
        return when (provider.status.state) {
            LensPageState.FAILED -> LensLoadState.FAILED
            LensPageState.READY,LensPageState.EMPTY -> LensLoadState.READY
            LensPageState.IDLE -> null
            else -> LensLoadState.LOADING
        }
    }
    override fun retry(id: String) = active() && (if (id in remoteKeys) paging.retry(id) else jobs.load(id,true))
    override fun reloadSource(id: String) = active() && (if (id in remoteKeys) paging.refresh(id) else jobs.load(id,false))
    internal fun active(): Boolean {
        SessionScheduler.requireOwner(player)
        return state == LensState.ACTIVE
    }
    override fun push(page: String) = navigator.push(page)
    override fun replace(page: String) = navigator.replace(page)
    override fun reset(page: String) = navigator.reset(page)
    override fun back() = navigator.back()

    internal fun exit(reason: LensCloseReason = LensCloseReason.USER) {
        if (closed) return
        if ((reason==LensCloseReason.USER || reason==LensCloseReason.API) && !requestClose(reason)) return
        terminate(reason)
    }
    internal fun requestUserClose() = exit()
    private fun owner() { SessionScheduler.requireOwner(player) }
    private fun live() { owner(); check(!closed) { "Session closed" } }
    private var opening=false
    private var opened=false
    private var approvedClose=false
    override val events = SessionEvents(options.hooks,log,::live)
    override val scope = SessionScope(this,workers,log,::owner)
    override var pageScope = SessionScope(this,workers,log,::owner)
        private set
    private val paging=PageController(view.state,options.providers.toMap(),id,sessionId,workers,::snapshots) { type,name ->
        event(type,source=name)
    }
    private val asyncActions=ActionJobs(options.handlers.toMap(),workers,view.state.bindings.status,
        { updates.add(null) }) { intent, result ->
        result.mapCatching { patch -> if (patch.isNotEmpty()) update(patch) }.onFailure { error ->
            event(ACTION_FAILED, intent.componentId, action = intent.action, rowId = intent.rowId)
            log.warning("LensUI $screenId action ${intent.action} failed: ${(error.cause ?: error).javaClass.simpleName}")
        }
    }
    private val writer=DataWriter(updates,view.state.bindings,::live)
    override fun update(key: String,value: Any) = writer.update(key,value)
    override fun update(values: Map<String,*>) = writer.update(values)
    override fun patchRow(source: String,id: String,fields: Map<String,*>) = writer.patchRow(source,id,fields)
    override fun removeRow(source: String,id: String) = writer.removeRow(source,id)
    override fun appendRows(source: String,rows: List<Map<String,*>>) = writer.appendRows(source,rows)
    override fun prependRows(source: String,rows: List<Map<String,*>>) = writer.prependRows(source,rows)
    override fun upsertRow(source: String,row: Map<String,*>) = writer.upsertRow(source,row)
    override fun batch(changes: Consumer<LensData>) = writer.batch(changes)
    override fun revision(source: String): Long { live(); applyUpdates(); return writer.revision(source) }

    override val sources=LensSources { key ->
        live()
        object : LensSource {
            override val status get(): LensPageStatus? { live(); return paging.get(key)?.status }
            override fun refresh() = reloadSource(key)
            override fun retry() = this@ScreenSession.retry(key)
            private fun turn(by: Int): Boolean {
                if (!active() || !paging.control(key,by)) return false
                dirty = true
                return true
            }
            override fun next() = turn(1)
            override fun previous() = turn(-1)
            override fun seek(offset: Long) = active() && paging.seek(key,offset)
            override fun cancel() {
                live()
                if (key in remoteKeys) paging.cancel(key) else jobs.cancel(key)
            }
        }
    }

    override val components=LensComponents { key ->
        live()
        object : LensComponent {
            override val id = key
            override val visible get(): Boolean { live(); return view.state.layout.node(key)!=null }
            override val value get(): String? { live(); return view.state.values[key] }
            override fun focus() = focusController.focus(key)
            override fun scrollTo(offset: Int): Boolean {
                if (!active() || !view.state.scrollTo(key,offset)) return false
                dirty=true
                return true
            }
        }
    }

    private companion object {
        val scriptEvents = mapOf(
            HOVER_ENTER to "hoverEnter", HOVER_LEAVE to "hoverLeave", DOUBLE_CLICK to "doubleClick",
            FOCUS to "focus", BLUR to "blur", INPUT_CHANGE to "input", DRAG_START to "dragStart", DRAG_END to "dragEnd",
            SCROLL_START to "scrollStart", SCROLL_END to "scrollEnd", REACH_START to "reachStart", REACH_END to "reachEnd",
            SOURCE_LOADING to "sourceLoading", SOURCE_LOADED to "sourceLoaded", SOURCE_FAILED to "sourceFailed",
            SOURCE_CANCELLED to "sourceCancelled", PAGE_APPENDED to "pageAppended", ROWS_CHANGED to "rowsChanged"
        )
    }
    private val scriptNotifications=ArrayDeque<Triple<String,Node?,String?>>()

    internal fun event(type: LensEventType, component: String?=null, before: Boolean=false,
                      action: String?=null, old: String?=null, next: String?=null,
                      source: String?=null, rowId: String?=null, button: LensButton?=null,
                      reason: LensCloseReason?=null, page: String=pageId, cancellable: Boolean=before): Boolean {
        if (!before && !closed && scriptNotifications.size<128) scriptEvents[type]?.let { hook ->
            val target=component?.let(view.state.layout::node)
            val script=if (component==null) config.scripts.events[hook] else target?.behavior?.hooks?.get(hook)
            if (script!=null) scriptNotifications.addLast(Triple(hook,target,source))
        }
        if (!events.observed(type,if (before) LensPhase.BEFORE else LensPhase.AFTER)) return !closed || type==CLOSE
        val node=component?.let { view.state.layout.node(it) }
        val row=rowId ?: node?.itemId
        val data=view.state.bindings.row(component.orEmpty(),row)
        val context=LensEvent(player,this,type,if (before) LensPhase.BEFORE else LensPhase.AFTER,
            page,component,action,row,Collections.unmodifiableMap(data.toMap()),Collections.unmodifiableMap(values),
            LensPointer(pointer.x,pointer.y,button),old,next,source,reason,cancellable)
        return events.emit(context) && (!closed || type==CLOSE)
    }

    private fun requestClose(reason: LensCloseReason): Boolean {
        if (approvedClose) return true
        if (closed) return false
        if (!event(CLOSE,before=true,reason=reason)) return false
        approvedClose=true
        return true
    }

    internal fun activity() {
        dirty = true
        lastActivity = age
    }

    internal fun editorRendered(finished: Boolean) {
        if (finished) lastClick = age
        dirty = false
    }

    override fun refresh() {
        check(owned() && !closed)
        updates.invalidate(null)
    }
    override fun refresh(key:String) {
        check(owned() && !closed); require(key.isNotBlank())
        updates.invalidate(key)
    }
    internal fun applyUpdates() {
        updates.drain()?.let {
            val before = view.state.layoutCount + view.state.contentPasses
            view.state.applyUpdates(it.patch,it.keys,it.edits)
            if (it.edits.isNotEmpty()) paging.edit(it.edits)
            if (closed) return
            if (it.edits.isNotEmpty() || !it.patch?.lists.isNullOrEmpty()) {
                val names=it.edits.mapTo(linkedSetOf()) { edit -> edit.source }
                names.addAll(it.patch?.lists?.keys.orEmpty())
                names.forEach { name -> event(ROWS_CHANGED,source=name) }
            }
            if (view.state.layoutCount+view.state.contentPasses!=before) dirty=true
        }
    }

    internal fun dismiss() {
        if (active() && view.state.dismiss() == Effect.Close) exit()
    }
    override fun close() { check(owned()); if(!closed) exit(LensCloseReason.API) }
    private val tickMicros = MetricSamples()
    private val packetsPerTick = MetricSamples()

    fun owned() = SessionScheduler.owns(player)
    var timer: AutoCloseable? = null
    @Volatile var report = screenId
        private set

    private fun stats() = "$screenId/$pageId · ${clientTarget?.version ?: "compatible"} · $state · ${stage.stats()} · ${view.stats()} · ${view.state.bindings.stats()} ${paging.stats()} visible=${view.state.layout.ranges.values.sumOf { it.count() }} · " +
        "tick_us_p95=${tickMicros.p95()} packets_per_tick_p95=${packetsPerTick.p95()}"
    private val pointer = view.pointer
    private val scripts = KetherRuntime(book,player,screenId,log)
    private val navigator = NavigationController(this, view.state, ::leavePage, ::enterPage)
    private val focusController = FocusController(this, view, port, player)
    private val interaction = InteractionController(this, view, scripts, focusController, navigator)
    internal var age = 0; private set
    private var lastActivity = 0
    private var stageTouched = false
    private var masked = false
    private var lastClick = -10
    private var dirty = true
    @Volatile private var closed = false
    fun open(): Boolean {
        opening=true
        if (!event(OPEN,before=true) || !event(PAGE_ENTER,before=true,next=pageId)) return false
        view.state.allowClose = { requestClose(LensCloseReason.USER) }
        view.state.allowValue = { node,old,next -> event(VALUE_CHANGE,node.id,true,old=old,next=next) }
        port.pageId = pageId
        port.attach()
        masked = true
        port.updateArm(true)
        port.maskHands()
        stageTouched = true
        stage.start()
        jobs.changed = { name,type -> event(type,source=name) }
        jobs.start()
        if (closed) return false
        paging.tick()
        if (closed) return false
        applyUpdates()
        view.render(true, false)
        // The local stage resets both angles in its initial position packet.
        if (!local) port.resetLook(true)
        opened=true
        event(OPEN)
        if (!closed) event(PAGE_ENTER)
        if (!closed) fire("open")
        return true
    }

    fun tick() {
        val started = System.nanoTime()
        val packetsBefore = stage.packetCount
        try { advance() } finally {
            tickMicros.add((System.nanoTime() - started) / 1000)
            packetsPerTick.add(stage.packetCount - packetsBefore)
        }
    }

    private fun advance() {
        age++
        if (age == 1 || age % 20 == 0) report = stats()
        if (port.serverRelocated) return exit(LensCloseReason.INVALIDATED)
        stage.refreshClock(age)
        if (timeout.expired(age, lastActivity)) return exit(LensCloseReason.TIMEOUT)
        if (port.overflow || !player.isOnline || player.isDead || player.isInsideVehicle ||
            (local && (player.passengers.isNotEmpty() || player.isGliding || player.isSleeping)) ||
            player.world != start.world || player.location.distanceSquared(start) > 1.0) return exit(LensCloseReason.INVALIDATED)
        val offsets=view.state.layout.limits.mapValues { view.state.offset(it.key) }
        if (!view.state.closing) scope.tick()
        if (closed) return
        if (!view.state.closing) pageScope.tick()
        if (closed) return
        asyncActions.tick()
        if (closed) return
        port.updateArm(true)
        if (!view.state.closing && window < 0) jobs.tick()
        if (closed) return
        scripts.tick(age)
        if (closed) return
        applyUpdates()
        if (closed) return
        var moved = false
        var repair = false
        var edge: EdgeCorrection? = null
        repeat(input.size) {
            if (closed) return
            val msg = input.poll() ?: return@repeat
            if (msg == Signal.Repair) {
                repair = true
                return@repeat
            }
            if (msg is Signal.Window && msg.id == 0 && msg.apply) {
                exit()
                player.updateInventory()
                return
            }
            if (msg is Signal.Ack) {
                port.acknowledgeBlock(msg.sequence)
                return@repeat
            }
            if (window >= 0) {
                when (msg) {
                    is Signal.Rename -> focusController.rename(msg.name)
                    is Signal.Window -> if (msg.id == window) focusController.finish(msg.apply)
                    else -> Unit
                }
            } else when (msg) {
                is Signal.Look -> {
                    val x = pointer.x
                    val y = pointer.y
                    if (local) {
                        pointer.absolute(msg.yaw, msg.pitch)
                        edge = pointer.correction(msg.yaw, msg.pitch)
                    } else pointer.rotation(msg.yaw, msg.pitch)
                    if (x != pointer.x || y != pointer.y) {
                        lastActivity = age
                        moved = true
                    }
                }
                is Signal.Use -> {
                    msg.look?.let { pointer.absolute(it.yaw,it.pitch) }
                    interaction.pan(PanSource.USE,LensButton.RIGHT,true)
                }
                is Signal.Keys -> {
                    if (msg.shift) return exit()
                    interaction.jump(msg.jump)
                }
                Signal.Release -> interaction.pan(PanSource.USE,LensButton.RIGHT,false)
                Signal.Exit -> return exit()
                Signal.Drop -> { player.updateInventory(); port.maskHands() }
                is Signal.Slot -> if (msg.slot in 0..8) {
                    applyUpdates()
                    if (closed) return
                    val distance = (msg.slot - lastSlot + 9) % 9
                    if (distance != 0) {
                        lastActivity = age
                        interaction.wheel(if (distance <= 4) 1 else -1)
                        if (closed) return
                    }
                    port.changeSlot()
                    lastSlot = msg.slot
                    if (!local) port.maskHands()
                    dirty = true
                }
                Signal.Click -> if (age - lastClick >= 3) {
                    lastActivity = age
                    lastClick = age
                    dirty = true
                    applyUpdates()
                    if (!closed) interaction.click()
                    if (closed) return
                }
                else -> Unit
            }
        }
        if (closed) return
        if (port.serverRelocated) return exit(LensCloseReason.INVALIDATED)
        if (repair) {
            if (!anchor.canRepair(age)) return exit(LensCloseReason.INVALIDATED)
            stage.repairView()
        }
        if (window < 0 && local && edge != null) port.rotate(requireNotNull(edge),pointer)
        if (!local && window < 0) {
            val reset = pointer.nearLimit()
            if (reset) pointer.reset()
            port.resetLook(reset)
        }
        applyUpdates()
        if (view.tick(age, window >= 0)) dirty = true
        drainPendingEffect()
        if (closed) return
        applyUpdates()
        if (closed) return
        if (view.finished) return exit()
        if (!view.state.closing && paging.tick()) dirty=true
        if (closed) return
        interaction.observeScroll(offsets)
        if (!closed && (dirty || moved || interaction.dragging)) interaction.trackPointer()
        if (closed) return
        repeat(scriptNotifications.size) {
            val (hook,node,source)=scriptNotifications.removeFirstOrNull() ?: return@repeat
            fire(hook,node,sourceId=source)
            if (closed) return
        }
        applyUpdates()
        if (closed) return
        if (dirty || moved || view.caretBlinked) view.render(dirty, window >= 0)
        dirty = false
    }

    internal fun accepts(node: Node): Boolean {
        if (node.action == "close") return true
        val action = node.action?.takeIf { it.startsWith("emit:") }?.removePrefix("emit:")
        return asyncActions.allows(pageId, node.id, node.itemId, action)
    }

    internal fun emit(page: String, id: String, name: String, values: Map<String,String>, itemId: String?) {
        if (!asyncActions.allows(page, id, itemId, name)) return
        val captured=view.state.bindings.row(id,itemId)
        if (!event(ACTION,id,true,name,rowId=itemId,page=page) || pageId != page) return
        applyUpdates()
        if (closed || pageId!=page) return
        val row=Collections.unmodifiableMap(view.state.bindings.row(id,itemId).toMap())
        if (itemId!=null && (captured!=row || id.contains('/') && row["id"]!=itemId)) return
        val snapshot=Collections.unmodifiableMap(values.toMap())
        if (asyncActions.contains(name)) {
            if (!asyncActions.submit(LensIntent(player.uniqueId,sessionId,page,name,itemId,row,snapshot,id))) return
        }
        val intent=LensActionEvent(player,screenId,page,id,name,snapshot,itemId,this,row)
        Bukkit.getPluginManager().callEvent(intent)
        if (!closed) callbacks[name]?.let { callback ->
            try { callback.accept(intent) } catch (ex: Exception) {
                log.warning("LensUI action $name failed: ${ex.message}")
                event(ACTION_FAILED,id,action=name,rowId=itemId)
                return
            }
        }
        if (!closed) event(ACTION,id,action=name,rowId=itemId,page=page)
    }

    internal fun drainPendingEffect() {
        while (!closed) {
            when (val effect = view.takePendingEffect()) {
                null -> return
                Effect.Close -> { exit(); return }
                is Effect.Retry -> retry(effect.id)
                is Effect.Emit -> emit(effect.page,effect.source,effect.name,effect.values,effect.itemId)
                is Effect.Script, is Effect.Edit -> Unit
            }
        }
    }

    private fun leavePage() {
        scriptNotifications.clear()
        paging.leave()
        if (closed) return
        interaction.reset()
        pageScope.dispose()
        if (closed) return
        pageScope = SessionScope(this, workers, log, ::owner)
        asyncActions.leave()
    }

    private fun enterPage() {
        port.pageId = pageId
        port.maskOffhand()
        scripts.cancel()
        dirty = true
        fire("page")
    }

    internal fun fire(event: String, node: Node? = null, name: String? =
        if (node==null) config.scripts.events[event] else node.behavior.hooks[event], sourceId: String?=null) {
        if (name == null || closed) return
        val state = view.state
        val page = state.page
        val variables = state.bindings.variables(node,event) + ("source" to sourceId.orEmpty())
        val fields = state.values.toMap()
        scripts.launch(name,variables,age) { output ->
            if (closed || page != state.page || state.closing) return@launch
            val target = output.navigation
            if (window >= 0 && target!=null) return@launch
            val mode = target?.substringBefore(':')
            if (mode in setOf("page","replace","reset","back")) {
                require(event != "page") { "A page hook cannot recursively navigate" }
                require(mode == "back" || target?.substringAfter(':') in config.pages) { "Unknown page: $target" }
            }
            if (output.data.isNotEmpty()) update(output.data)
            if (output.refresh) refresh()
            when {
                target=="close" -> exit()
                mode == "back" -> back()
                mode == "retry" -> retry(target.substringAfter(':'))
                mode == "page" || mode == "replace" || mode == "reset" -> navigator.navigate(mode,target.substringAfter(':'))
                target?.startsWith("emit:")==true -> emit(page,node?.id.orEmpty(),target.drop(5),fields,
                    (variables["itemId"] as String).ifEmpty { null })
            }
        }
    }

    // Retirement can run without an entity owner. Never touch Bukkit or invoke
    // arbitrary player callbacks here. Normal quit/teleport uses close() instead.
    fun retire(reason: LensCloseReason) {
        if (closed) return
        closed = true
        closeReason = reason
        port.detach()
        jobs.close()
        scripts.retire()
        paging.close()
        asyncActions.close()
        pageScope.dispose(true)
        scope.dispose(true)
        events.clear()
        input.clear()
    }

    fun close(restoreRotation: Boolean, reason: LensCloseReason) {
        if (closed) return
        closed = true
        closeReason = reason
        if (!approvedClose) event(CLOSE,before=true,reason=reason,cancellable=false)
        if (opened) event(PAGE_LEAVE,reason=reason)
        if (reason==LensCloseReason.ERROR) event(ERROR,reason=reason)
        if (reason !in setOf(LensCloseReason.USER,LensCloseReason.API,LensCloseReason.ERROR)) event(INVALIDATE,reason=reason)
        val editor = focusController.detach()
        scriptNotifications.clear()
        view.clearPendingEffects()
        input.clear()
        updates.drain()
        // Cleanup steps are independent. A failed send must not leave the camera, slot or Netty bridge behind.
        fun cleanupStep(name: String, action: () -> Unit) {
            try { action() } catch (failure: Exception) {
                log.log(java.util.logging.Level.WARNING, "LensUI $screenId could not clean up $name", failure)
            }
        }
        cleanupStep("timer") { timer?.close() }
        cleanupStep("input bridge") { port.detach() }
        cleanupStep("sources") { jobs.close(); paging.close(); asyncActions.close() }
        cleanupStep("scopes") { pageScope.dispose(); scope.dispose() }
        cleanupStep("scripts") { scripts.cancel(dispose=true) }
        val online = player.isOnline
        if (online && editor >= 0) cleanupStep("editor") { port.closeEditor(editor) }
        if (stageTouched) cleanupStep("stage") { stage.destroy(online) }
        if (online && (masked || editor >= 0)) {
            if (editor >= 0) cleanupStep("inventory") { player.updateInventory() }
            cleanupStep("arm") { port.updateArm(false) }
            cleanupStep("hand slots") { port.restoreHands() }
        }
        if (online && restoreRotation && !port.serverRelocated && stageTouched) cleanupStep("rotation") { port.restoreRotation() }
        if (online && restoreRotation && !port.serverRelocated && stageTouched && reason != LensCloseReason.ERROR) {
            config.scripts.events["close"]?.let { script ->
                cleanupStep("close script") { scripts.immediate(script,view.state.bindings.variables(null,"close")) }
            }
        }
        event(CLOSE,reason=reason)
        events.clear()
        for (callback in cleanup) cleanupStep("close callback") { callback.accept(this) }
    }
}
