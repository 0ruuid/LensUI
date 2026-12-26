package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.integration.placeholders
import com.hiusers.mc.lensui.LensPlugin.bridge
import com.hiusers.mc.lensui.platform.MinecraftTarget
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
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelDuplexHandler
import io.netty.channel.ChannelPromise
import net.minecraft.core.component.DataComponents
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemUseAnimation
import net.minecraft.world.item.component.Consumable
import net.minecraft.world.item.component.UseEffects
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.*
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import org.bukkit.Bukkit
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.entity.Player
import java.util.concurrent.ArrayBlockingQueue

/** Netty only enqueues immutable input. Rendering, config and Bukkit always stay on the server thread. */
internal class ScreenSession(private val player: Player, override val screenId: String, private val config: TreeScreen,
                             art: Art, val clientTarget: MinecraftTarget?, options: LensOptions, book: KetherBook,
                             private val log: Logger, workers: java.util.concurrent.Executor, private val timeout: SessionTimeout,
                             private val terminate: (LensCloseReason) -> Unit) : LensSession {
    val id = player.uniqueId
    private val owner = (player as CraftPlayer).handle
    private val ownerId = owner.id
    private val connection = owner.connection
    private val pipeline = connection.connection.channel.pipeline()
    private val start = player.location
    private val local = clientTarget != null
    private val stage = Stage(owner, config.scale, clientTarget, config.localSensitivity)
    private val anchor = stage.freeLook?.anchor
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
        check(Bukkit.isPrimaryThread()) { "LensSession requires the main thread" }
        if (!closed) applyUpdates()
        return view.state.bindings.selectedId
    }
    override fun sourceState(id: String) = sources.state(id)
    override fun retry(id: String) = active() && sources.load(id,true)
    override fun reloadSource(id: String) = active() && sources.load(id,false)
    private fun active(): Boolean {
        check(Bukkit.isPrimaryThread()) { "LensSession requires the main thread" }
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
        check(Bukkit.isPrimaryThread() && !closed) { "LensSession.update requires a live session on the main thread" }
        updates.add(snapshots(values))
    }
    override fun refresh() {
        check(Bukkit.isPrimaryThread() && !closed)
        updates.invalidate(null)
    }
    override fun refresh(key:String) {
        check(Bukkit.isPrimaryThread() && !closed); require(key.isNotBlank())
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
    override fun close() { check(Bukkit.isPrimaryThread()); if(!closed) exit(LensCloseReason.API) }
    private val tickMicros = MetricSamples()
    private val packetsPerTick = MetricSamples()

    fun stats() = "$screenId/$pageId · ${clientTarget?.version ?: "compatible"} · $state · ${stage.stats()} · ${view.stats()} · " +
        "tick_us_p95=${tickMicros.p95()} packets_per_tick_p95=${packetsPerTick.p95()}"
    private val pointer = view.pointer
    private val scripts = KetherRuntime(book,player,screenId,log)
    private val cooldowns = Cooldowns()
    private var editingNode: Node? = null
    // Paper 26.2: the first entity metadata byte holds shared flags; bit 5 hides the arm.
    // This only changes the viewing client's copy. Never edit the player's server-side flags.
    private val flags = EntityDataAccessor(0, EntityDataSerializers.BYTE)
    private var lastFlags: Byte? = null
    private val input = ArrayBlockingQueue<Any>(128)
    private var age = 0
    private var lastActivity = 0
    private var stageTouched = false
    private var masked = false
    private var lastClick = -10
    private var jumping = false
    private var lastSlot = player.inventory.heldItemSlot
    private var dirty = true
    @Volatile private var closed = false
    @Volatile private var window = -1
    @Volatile private var overflow = false

    // A client-only, invisible long use supplies the vanilla RELEASE_USE_ITEM edge.
    // Never insert it in the real inventory or call the server's use-item handler.
    private val panHandle = if (local && config.nodes.any { it.type == Kind.CANVAS }) ItemStack(Items.PAPER).apply {
        set(DataComponents.ITEM_MODEL,Identifier.parse("lensui:pan_handle"))
        set(DataComponents.CONSUMABLE,Consumable.builder().consumeSeconds(3600f)
            .animation(ItemUseAnimation.NONE).hasConsumeParticles(false).build())
        set(DataComponents.USE_EFFECTS,UseEffects(true,false,1f))
    } else ItemStack.EMPTY
    @Volatile private var offhand = ItemStack.EMPTY
    private fun maskOffhand() {
        offhand = if (!panHandle.isEmpty && config.repeaters.getValue(pageId).any { it.type == Kind.CANVAS })
            panHandle else ItemStack.EMPTY
        connection.send(ClientboundSetPlayerInventoryPacket(40,offhand))
    }

    private val channelBridge = object : ChannelDuplexHandler() {
        override fun write(ctx: ChannelHandlerContext, msg: Any, promise: ChannelPromise) {
            // A grant can trigger a full inventory resync while this viewer is in the stage.
            // Replace only their outgoing hand slots; leave server stacks and editor windows intact.
            val outgoing = if (closed || !local) msg else when (msg) {
                // Preserve the local lock across unrelated ability/velocity resyncs.
                // Only the session's own client is masked; restore uses current server state.
                is ClientboundPlayerAbilitiesPacket -> FreeLook.stationary(msg)
                is ClientboundGameEventPacket -> when (msg.event) {
                    ClientboundGameEventPacket.START_RAINING, ClientboundGameEventPacket.STOP_RAINING,
                    ClientboundGameEventPacket.RAIN_LEVEL_CHANGE ->
                        ClientboundGameEventPacket(ClientboundGameEventPacket.RAIN_LEVEL_CHANGE,0f)
                    ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE -> ClientboundGameEventPacket(msg.event,0f)
                    else -> msg
                }
                is ClientboundSetEntityMotionPacket -> if (bridge.motionId(msg) == ownerId)
                    ClientboundSetEntityMotionPacket(ownerId, net.minecraft.world.phys.Vec3.ZERO) else msg
                is ClientboundContainerSetContentPacket -> if (msg.containerId != 0) msg else
                    ClientboundContainerSetContentPacket(0, msg.stateId, msg.items.mapIndexed { index, item ->
                        when (index) { 45 -> offhand; in 36..44 -> ItemStack.EMPTY; else -> item }
                    }, msg.carriedItem)
                is ClientboundContainerSetSlotPacket -> if (msg.containerId == 0 && msg.slot in 36..45)
                    ClientboundContainerSetSlotPacket(0, msg.stateId, msg.slot, if (msg.slot == 45) offhand else ItemStack.EMPTY) else msg
                is ClientboundSetPlayerInventoryPacket -> if (msg.slot in 0..8 || msg.slot == 40)
                    ClientboundSetPlayerInventoryPacket(msg.slot, if (msg.slot == 40) offhand else ItemStack.EMPTY) else msg
                else -> msg
            }
            ctx.write(outgoing, promise)
        }

        override fun channelRead(ctx: ChannelHandlerContext, msg: Any) {
            if (closed) { ctx.fireChannelRead(msg); return }
            if (local) when (msg) {
                is ServerboundAcceptTeleportationPacket -> if (bridge.teleportId(msg) == anchor?.teleportId) return
                is ServerboundPlayerCommandPacket -> return
            }
            if (bridge.isAttack(msg)) return
            val editor = window
            val consume = when (msg) {
                is ServerboundMovePlayerPacket.Rot,
                is ServerboundSetCarriedItemPacket, is ServerboundPlayerInputPacket,
                is ServerboundPlayerActionPacket -> true
                is ServerboundMovePlayerPacket -> {
                    if (local && !msg.hasRotation() && !msg.hasPosition()) return
                    local
                }
                is ServerboundPlayerAbilitiesPacket -> local
                is ServerboundContainerClickPacket -> msg.containerId() == 0 || (msg.containerId() == editor && editor >= 0)
                is ServerboundContainerClosePacket -> msg.containerId == editor && editor >= 0
                is ServerboundRenameItemPacket -> editor >= 0
                is ServerboundUseItemPacket, is ServerboundUseItemOnPacket -> true
                is ServerboundInteractPacket -> return
                is ServerboundSetCreativeModeSlotPacket -> true
                else -> bridge.isSwing(msg)
            }
            if (!consume) ctx.fireChannelRead(msg) else if (!input.offer(msg)) overflow = true
        }
    }

    private fun updateArm(hidden: Boolean) {
        val actual = owner.entityData.get(flags)
        if (hidden && actual == lastFlags) return
        lastFlags = actual
        val value = if (hidden) (actual.toInt() or 0x20).toByte() else actual
        connection.send(ClientboundSetEntityDataPacket(owner.id, listOf(SynchedEntityData.DataValue.create(flags, value))))
    }

    private fun maskHands() {
        if (local) {
            // The free-look stage still has a vanilla hotbar. Hide its item icons only
            // in this client's inventory. The avatar reads the original server stacks.
            for (slot in 0..8) connection.send(ClientboundSetPlayerInventoryPacket(slot, ItemStack.EMPTY))
        } else connection.send(ClientboundSetPlayerInventoryPacket(lastSlot, ItemStack.EMPTY))
        maskOffhand()
    }

    fun open() {
        pipeline.addBefore("packet_handler", "lensui-$id", channelBridge)
        masked = true
        updateArm(true)
        maskHands()
        stageTouched = true
        stage.start()
        sources.start()
        applyUpdates()
        view.render(true, false)
        // FreeLook resets both angles atomically in the initial position packet.
        if (!local) connection.send(ClientboundPlayerRotationPacket(0f, false, 0f, false))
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
        if (timeout.expired(age, lastActivity)) return exit(LensCloseReason.TIMEOUT)
        if (overflow || !player.isOnline || player.isDead || player.isInsideVehicle ||
            (local && (player.passengers.isNotEmpty() || player.isGliding || player.isSleeping)) ||
            player.world != start.world || player.location.distanceSquared(start) > 1.0) return exit(LensCloseReason.INVALIDATED)
        updateArm(true)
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
            if (anchor != null) {
                if (msg is ServerboundPlayerAbilitiesPacket) {
                    repair = true
                    return@repeat
                }
                if (msg is ServerboundMovePlayerPacket && msg.hasPosition()) {
                    if (!anchor.contains(msg.getX(0.0), msg.getY(0.0), msg.getZ(0.0))) repair = true
                    if (!msg.hasRotation()) return@repeat
                }
            }
            if (msg is ServerboundSetCreativeModeSlotPacket || (msg is ServerboundContainerClickPacket && msg.containerId() == 0)) {
                exit()
                player.updateInventory()
                return
            }
            // Release client-side prediction even though no real use/break is performed.
            val sequence = when (msg) {
                is ServerboundUseItemPacket -> bridge.sequence(msg)
                is ServerboundUseItemOnPacket -> bridge.sequence(msg)
                is ServerboundPlayerActionPacket -> msg.sequence
                else -> 0
            }
            if (sequence > 0) connection.send(ClientboundBlockChangedAckPacket(sequence))
            if (window >= 0) {
                when (msg) {
                    is ServerboundRenameItemPacket -> {
                        val text = msg.name.take(50).filter { it >= ' ' && it != '§' && it != '\u007f' }
                            .dropLastWhile { it.isHighSurrogate() }
                        val field = view.state.field
                        if (field != null && view.state.values[field] != text) {
                            lastActivity = age
                            view.change(text)
                            dirty = true
                        }
                    }
                    is ServerboundContainerClickPacket -> if (msg.containerId() == window) finishEditing(true)
                    is ServerboundContainerClosePacket -> if (msg.containerId == window) finishEditing(false)
                }
            } else when (msg) {
                is ServerboundMovePlayerPacket -> {
                    val x = pointer.x
                    val y = pointer.y
                    if (local) {
                        pointer.absolute(msg.getYRot(0f), msg.getXRot(0f))
                        edge = pointer.correction(msg.getYRot(0f), msg.getXRot(0f))
                    } else pointer.rotation(msg.getYRot(0f), msg.getXRot(0f))
                    if (x != pointer.x || y != pointer.y) {
                        lastActivity = age
                        moved = true
                    }
                }
                is ServerboundUseItemPacket -> if (bridge.offhand(msg) && !offhand.isEmpty) {
                    pointer.absolute(bridge.yaw(msg), bridge.pitch(msg))
                    if (view.state.pan(PanSource.USE,true)) { dirty = true; lastActivity = age }
                }
                is ServerboundPlayerInputPacket -> {
                    if (msg.input().shift()) return exit()
                    val jump = msg.input().jump()
                    if (jump != jumping) {
                        jumping = jump
                        if (view.state.pan(PanSource.JUMP,jump)) { dirty = true; lastActivity = age }
                    }
                }
                is ServerboundPlayerActionPacket -> when (msg.action) {
                    ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM -> {
                        if (view.state.pan(PanSource.USE,false)) { dirty = true; lastActivity = age }
                    }
                    ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND -> return exit()
                    ServerboundPlayerActionPacket.Action.DROP_ITEM, ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS -> {
                        player.updateInventory()
                        maskHands()
                    }
                    else -> Unit
                }
                is ServerboundSetCarriedItemPacket -> if (msg.slot in 0..8) {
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
                    if (!local) connection.send(ClientboundSetPlayerInventoryPacket(lastSlot, owner.inventory.getItem(lastSlot).copy()))
                    lastSlot = msg.slot
                    if (!local) maskHands()
                    dirty = true
                }
                else -> if (bridge.mainHandClick(msg) && age - lastClick >= 3) {
                    lastActivity = age
                    lastClick = age
                    dirty = true
                    applyUpdates()
                    click()
                    if (closed) return
                }
            }
        }
        if (closed) return
        if (repair && anchor != null) {
            if (!anchor.canRepair(age)) return exit(LensCloseReason.INVALIDATED)
            stage.repairView()
        }
        if (window < 0 && local) edge?.let { (yaw, pitch) ->
            // Correct only the overshooting axis. Replaying an old absolute angle on
            // the other axis would drag the local cursor backwards on every reply.
            connection.send(ClientboundPlayerRotationPacket(yaw ?: 0f, yaw == null, pitch ?: 0f, pitch == null))
        }
        if (!local && window < 0) {
            val reset = pointer.nearLimit()
            if (reset) pointer.reset()
            connection.send(ClientboundPlayerRotationPacket(0f, true, 0f, !reset))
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
        if (!panHandle.isEmpty) maskOffhand()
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
        val slots = MutableList(39) { ItemStack.EMPTY }
        slots[0] = ItemStack(Items.PAPER).apply { set(DataComponents.CUSTOM_NAME, Component.literal(value)) }
        slots[2] = ItemStack(Items.EMERALD).apply { set(DataComponents.CUSTOM_NAME, Component.literal("应用输入")) }
        window = owner.nextContainerCounter()
        stage.beginEditor(
            ClientboundOpenScreenPacket(window, MenuType.ANVIL, Component.literal("输入 · 点槽位应用 / Esc 取消")),
            ClientboundContainerSetContentPacket(window, 0, slots, ItemStack.EMPTY)
        )
        view.render(true, true)
        dirty = false
    }

    private fun finishEditing(apply: Boolean) {
        val editor = window
        lastActivity = age
        window = -1
        applyUpdates()
        view.finish(apply)
        stage.endEditor(if (apply) ClientboundContainerClosePacket(editor) else null, pointer)
        pointer.reset()
        lastClick = age
        view.render(true, false)
        player.updateInventory()
        maskHands()
        dirty = false
        val node = editingNode
        editingNode = null
        if (node!=null) fire(if (apply) "submit" else "cancel",node)
    }

    fun close(restoreRotation: Boolean, reason: LensCloseReason) {
        if (closed) return
        closed = true
        closeReason = reason
        val editor = window
        window = -1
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
        cleanupStep("input bridge") { if (pipeline.context(channelBridge) != null) pipeline.remove(channelBridge) }
        cleanupStep("sources") { sources.close() }
        cleanupStep("scripts") { scripts.cancel(dispose=true) }
        val online = player.isOnline
        if (online && editor >= 0) cleanupStep("editor") { connection.send(ClientboundContainerClosePacket(editor)) }
        if (stageTouched) cleanupStep("stage") { stage.destroy(online) }
        if (online && (masked || editor >= 0)) {
            if (editor >= 0) cleanupStep("inventory") { player.updateInventory() }
            cleanupStep("arm") { updateArm(false) }
            // Restore authoritative contents. The inventory can change while a screen is open.
            val slots = if (local) 0..8 else lastSlot..lastSlot
            for (slot in slots) cleanupStep("slot $slot") {
                connection.send(ClientboundSetPlayerInventoryPacket(slot, owner.inventory.getItem(slot).copy()))
            }
            cleanupStep("off hand") { connection.send(ClientboundSetPlayerInventoryPacket(40, owner.offhandItem.copy())) }
            cleanupStep("held slot") { connection.send(ClientboundSetHeldSlotPacket(player.inventory.heldItemSlot)) }
        }
        if (online && restoreRotation && stageTouched) cleanupStep("rotation") {
            if (local) connection.internalTeleport(owner.x, owner.y, owner.z, owner.yRot, owner.xRot)
            else connection.send(ClientboundPlayerRotationPacket(owner.yRot, false, owner.xRot, false))
        }
        if (online && restoreRotation && stageTouched && reason != LensCloseReason.ERROR) {
            config.scripts.events["close"]?.let { script ->
                cleanupStep("close script") { scripts.immediate(script,view.state.bindings.variables(null,"close")) }
            }
        }
        for (callback in cleanup) cleanupStep("close callback") { callback.accept(this) }
    }
}
