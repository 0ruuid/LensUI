package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.integration.placeholders
import com.hiusers.mc.lensui.platform.MinecraftTarget
import com.hiusers.mc.lensui.platform.SessionScheduler
import com.hiusers.mc.lensui.platform.TextDisplayMetrics
import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.assets.*
import com.hiusers.mc.lensui.script.KetherBook
import com.hiusers.mc.lensui.script.KetherRuntime
import java.util.logging.Logger
import com.hiusers.mc.lensui.LensState
import com.hiusers.mc.lensui.LensCloseReason
import com.hiusers.mc.lensui.LensActionEvent
import com.hiusers.mc.lensui.LensSession
import com.hiusers.mc.lensui.LensOptions
import org.bukkit.Bukkit
import org.bukkit.entity.Player

/** Netty only enqueues immutable input. Rendering, config and Bukkit always stay on the player owner thread. */
internal class ScreenSession(private val player: Player, override val screenId: String, private val config: TreeScreen,
                             art: Art, val clientTarget: MinecraftTarget?, viewer: MinecraftTarget?, options: LensOptions, book: KetherBook,
                             private val log: Logger, workers: java.util.concurrent.Executor, private val timeout: SessionTimeout,
                             private val terminate: (LensCloseReason) -> Unit) : LensSession {
    val id = player.uniqueId
    private val port: InputPort = if (com.hiusers.mc.lensui.LensPlugin.nativeComparison)
        PaperInput(player,config,clientTarget,TextDisplayMetrics.forViewer(viewer))
    else PacketInput(player,config,clientTarget,TextDisplayMetrics.forViewer(viewer))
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
    private val sources = SourceJobs(options.sources, workers, view.state.bindings.status,
        { patch -> updates.add(patch) }, ::snapshots,
        { source, error -> log.warning("LensUI $screenId source $source: $error") })
    override val sessionId = java.util.UUID.randomUUID()
    override var closeReason: LensCloseReason? = null; private set
    override val isOpen get() = !closed
    override val state get() = when {
        closed -> LensState.CLOSED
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
        return sources.state(id)
    }
    override fun retry(id: String) = active() && sources.load(id,true)
    override fun reloadSource(id: String) = active() && sources.load(id,false)
    private fun active(): Boolean {
        SessionScheduler.requireOwner(player)
        return state == LensState.ACTIVE
    }
    override fun push(page: String) = navigate("page",page)
    override fun replace(page: String) = navigate("replace",page)
    override fun reset(page: String) = navigate("reset",page)
    override fun back() = navigate("back","")
    private fun navigate(mode: String, target: String): Boolean {
        if (!active() || mode != "back" && target !in config.pages) return false
        applyUpdates()
        val old = pageId
        if (!view.state.navigate(mode,target)) return false
        if (pageId != old) pageEntered() else dirty = true
        return true
    }
    private fun exit(reason: LensCloseReason = LensCloseReason.USER) = terminate(reason)
    override fun update(key:String, value:Any) = update(mapOf(key to value))
    override fun update(values:Map<String,*>) {
        check(owned() && !closed) { "LensSession.update requires a live session on the player owner thread" }
        updates.add(snapshots(values))
    }
    override fun refresh() {
        check(owned() && !closed)
        updates.invalidate(null)
    }
    override fun refresh(key:String) {
        check(owned() && !closed); require(key.isNotBlank())
        updates.invalidate(key)
    }
    private fun applyUpdates() {
        updates.drain()?.let {
            view.state.applyUpdates(it.patch, it.keys)
            dirty = true
        }
    }

    internal fun dismiss() {
        if (active() && view.state.dismiss() == Effect.Close) close()
    }
    override fun close() { check(owned()); if(!closed) exit(LensCloseReason.API) }
    private val tickMicros = MetricSamples()
    private val packetsPerTick = MetricSamples()

    fun owned() = SessionScheduler.owns(player)
    var timer: AutoCloseable? = null
    @Volatile var report = screenId
        private set

    private fun stats() = "$screenId/$pageId · ${clientTarget?.version ?: "compatible"} · $state · ${stage.stats()} · ${view.stats()} · " +
        "tick_us_p95=${tickMicros.p95()} packets_per_tick_p95=${packetsPerTick.p95()}"
    private val pointer = view.pointer
    private val scripts = KetherRuntime(book,player,screenId,log)
    private val cooldowns = Cooldowns()
    private var editingNode: Node? = null
    private var age = 0
    private var lastActivity = 0
    private var stageTouched = false
    private var masked = false
    private var lastClick = -10
    private var jumping = false
    private var dirty = true
    @Volatile private var closed = false
    fun open() {
        port.pageId = pageId
        port.attach()
        masked = true
        port.updateArm(true)
        port.maskHands()
        stageTouched = true
        stage.start()
        sources.start()
        applyUpdates()
        view.render(true, false)
        // FreeLook resets both angles atomically in the initial position packet.
        if (!local) port.resetLook(true)
        fire("open")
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
        port.updateArm(true)
        if (!view.state.closing && window < 0) sources.tick()
        scripts.tick(age)
        if (closed) return
        applyUpdates()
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
                    is Signal.Rename -> {
                        val text = msg.name.take(50).filter { it >= ' ' && it != '§' && it != '\u007f' }
                            .dropLastWhile { it.isHighSurrogate() }
                        val field = view.state.field
                        if (field != null && view.state.values[field] != text) {
                            lastActivity = age
                            view.change(text)
                            dirty = true
                        }
                    }
                    is Signal.Window -> if (msg.id == window) finishEditing(msg.apply)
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
                    if (view.state.pan(PanSource.USE,true)) { dirty = true; lastActivity = age }
                }
                is Signal.Keys -> {
                    if (msg.shift) return exit()
                    val jump = msg.jump
                    if (jump != jumping) {
                        jumping = jump
                        if (view.state.pan(PanSource.JUMP,jump)) { dirty = true; lastActivity = age }
                    }
                }
                Signal.Release -> if (view.state.pan(PanSource.USE,false)) { dirty = true; lastActivity = age }
                Signal.Exit -> return exit()
                Signal.Drop -> { player.updateInventory(); port.maskHands() }
                is Signal.Slot -> if (msg.slot in 0..8) {
                    applyUpdates()
                    val distance = (msg.slot - lastSlot + 9) % 9
                    if (distance != 0) {
                        lastActivity = age
                        val slider = view.state.focus()?.node?.takeIf { it.type == Kind.SLIDER && it.meter == null }
                        val old = view.state.values[slider?.id]
                        if (slider == null || (view.state.presentedControl()?.id == slider.id && allowed(slider))) {
                            view.scroll(if (distance <= 4) 1 else -1)
                            drainPendingEffect()
                            if (slider!=null && old != view.state.values[slider.id]) fire("change",slider)
                        }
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
                    click()
                    if (closed) return
                }
                else -> Unit
            }
        }
        if (closed) return
        if (port.serverRelocated) return exit(LensCloseReason.INVALIDATED)
        if (repair && anchor != null) {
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
        if (view.finished) return exit()
        if (dirty || moved || view.caretBlinked) view.render(dirty, window >= 0)
        dirty = false
    }

    private fun allowed(node: Node): Boolean {
        if (!node.enabled || !cooldowns.accept(node,age)) return false
        val guard = node.behavior.condition ?: return true
        val passed = scripts.immediate(guard,view.state.bindings.variables(node,"condition"))
        if (!passed && !closed) fire("denied",node,node.behavior.denied)
        return passed && !closed
    }

    private fun emit(page: String, id: String, name: String, values: Map<String,String>, item: String?) {
        val event = LensActionEvent(player,screenId,page,id,name,java.util.Collections.unmodifiableMap(values),item,this)
        Bukkit.getPluginManager().callEvent(event)
        if (!closed) callbacks[name]?.accept(event)
    }

    private fun drainPendingEffect() {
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

    private fun pageEntered() {
        port.pageId = pageId
        port.maskOffhand()
        scripts.cancel()
        dirty = true
        fire("page")
    }

    private fun fire(event: String, node: Node? = null, name: String? =
        if (node==null) config.scripts.events[event] else node.behavior.hooks[event]) {
        if (name == null || closed) return
        val state = view.state
        val page = state.page
        val variables = state.bindings.variables(node,event)
        val fields = state.values.toMap()
        scripts.launch(name,variables,age) { output ->
            if (closed || page != state.page || window >= 0 || state.closing) return@launch
            val target = output.navigation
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
                mode == "page" || mode == "replace" || mode == "reset" -> navigate(mode,target.substringAfter(':'))
                target?.startsWith("emit:")==true -> emit(page,node?.id.orEmpty(),target.drop(5),fields,
                    (variables["itemId"] as String).ifEmpty { null })
            }
        }
    }

    private fun click() {
        val state = view.state
        val oldPage = state.page
        var accepted: Node? = null
        var oldValue: String? = null
        val result = state.clickPresented { node ->
            if (!allowed(node)) return@clickPresented false
            accepted = node
            oldValue = state.values[node.id]
            true
        }
        when (result) {
            Effect.Close -> exit()
            is Effect.Retry -> retry(result.id)
            is Effect.Edit -> { editingNode = accepted; beginEditing(result.value) }
            is Effect.Script -> accepted?.let { fire("click", it, result.name) }
            is Effect.Emit -> emit(result.page,result.source,result.name,result.values,result.itemId)
            null -> {
                val node = accepted ?: return
                when {
                    state.page != oldPage -> pageEntered()
                    node.action == "select" -> fire("select", node)
                    node.action?.startsWith("clear:") == true -> fire("clear", node)
                    oldValue != state.values[node.id] -> fire("change",node)
                }
            }
        }
    }

    // This container exists on the client only. No AnvilMenu or placeholder stack enters the real inventory.
    private fun beginEditing(value: String) {
        port.beginEditor(value)
        view.render(true, true)
        dirty = false
    }

    private fun finishEditing(apply: Boolean) {
        val editor = window
        lastActivity = age
        port.window = -1
        applyUpdates()
        view.finish(apply)
        port.endEditor(editor, apply, pointer)
        pointer.reset()
        lastClick = age
        view.render(true, false)
        player.updateInventory()
        port.maskHands()
        dirty = false
        val node = editingNode
        editingNode = null
        if (node!=null) fire(if (apply) "submit" else "cancel",node)
    }

    // Retirement can run without an entity owner. Never touch Bukkit or invoke
    // arbitrary player callbacks here. Normal quit/teleport uses close() instead.
    fun retire(reason: LensCloseReason) {
        if (closed) return
        closed = true
        closeReason = reason
        port.detach()
        sources.close()
        scripts.retire()
        input.clear()
    }

    fun close(restoreRotation: Boolean, reason: LensCloseReason) {
        if (closed) return
        closed = true
        closeReason = reason
        val editor = window
        port.window = -1
        editingNode = null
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
        cleanupStep("sources") { sources.close() }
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
        for (callback in cleanup) cleanupStep("close callback") { callback.accept(this) }
    }
}
