package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.assets.*
import com.hiusers.mc.lensui.command.LensCommands
import com.hiusers.mc.lensui.integration.*
import com.hiusers.mc.lensui.official.OfficialPacks
import com.hiusers.mc.lensui.official.OfficialScreens
import com.hiusers.mc.lensui.core.SessionTimeout
import com.hiusers.mc.lensui.platform.MinecraftTarget
import com.hiusers.mc.lensui.platform.PaperBridge
import com.hiusers.mc.lensui.script.KetherBook
import com.hiusers.mc.lensui.runtime.*
import io.papermc.paper.event.connection.configuration.PlayerConnectionInitialConfigureEvent
import io.papermc.paper.event.connection.configuration.PlayerConnectionReconfigureEvent
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.command.CommandSender
import java.util.function.Consumer
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.event.player.*
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.event.server.PluginEnableEvent
import org.bukkit.plugin.java.JavaPlugin
import taboolib.common.platform.Plugin
import java.io.File
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.logging.Level

internal object LensPlugin : Plugin(), Listener {
    lateinit var bridge: PaperBridge
        private set
    // InventoryView changed from a class to an interface in 1.21.
    private val inventoryType = org.bukkit.inventory.InventoryView::class.java.getMethod("getType")
    private lateinit var workers: ThreadPoolExecutor
    @Volatile private var accepting = false
    private val sessions = mutableMapOf<UUID, ScreenSession>()
    private val opening = mutableSetOf<UUID>()
    private var timeout = SessionTimeout()
    private lateinit var host: JavaPlugin
    private lateinit var loader: ScreenLoader
    private data class Installed(val bundle: ScreenBundle, val books: Map<String, KetherBook>)
    @Volatile private lateinit var active: Installed
    private data class Reload(val sender: CommandSender, val target: String?, val work: CompletableFuture<PreparedScreens>)
    private data class Export(val sender: CommandSender, val work: CompletableFuture<File>)
    private var pending: Reload? = null
    private var exporting: Export? = null
    private lateinit var protocols: ClientProtocols
    private lateinit var confirmation: PackReceipt
    lateinit var serverTarget: MinecraftTarget
        private set
    private lateinit var shaderRegistration: SceneRegistrations
    private data class XerrIntegration(val authority: PackAuthority, val apis: Map<MinecraftTarget, XerrShaderApi> = emptyMap())
    private var xerrEnabled = true
    private lateinit var integration: XerrIntegration
    private lateinit var packId: UUID
    private lateinit var renderer: String
    private var ticker: org.bukkit.scheduler.BukkitTask? = null

    override fun onEnable() {
        host = Bukkit.getPluginManager().getPlugin("LensUI") as JavaPlugin
        serverTarget = MinecraftTarget.resolve(Bukkit.getMinecraftVersion())
        if (serverTarget.flatPrograms) {
            check(Bukkit.getPluginManager().isPluginEnabled("packetevents")) {
                "Paper ${serverTarget.version} requires PacketEvents 2.14.0 for LensUI"
            }
        } else bridge = PaperBridge(serverTarget)
        host.logger.info("LensUI · Paper ${Bukkit.getMinecraftVersion()}, protocol ${serverTarget.protocol}, pack $PACK_FILE")
        if (host.dataFolder.resolve("screen.yml").exists() || host.dataFolder.resolve("screens").listFiles().orEmpty().any { it.extension == "yml" }) {
            host.logger.warning("LensUI ${host.pluginMeta.version} 仅加载 JSON 界面，原有 YAML 界面已保留但不再读取。请备份后迁移。")
        }
        host.saveDefaultConfig()
        timeout = readTimeout()
        packId = UUID.fromString(host.config.getString("pack-id"))
        renderer = host.config.getString("renderer", "auto")!!
        require(renderer in setOf("auto", "local", "compatible")) { "Unknown LensUI renderer" }
        OfficialPacks.seed(host.dataFolder, { id -> host.config.getBoolean("official.$id",true) }) { path ->
            requireNotNull(host.getResource(path)) { "Missing embedded UI package: $path" }
        }
        confirmation = if (serverTarget.flatPrograms) ClassicReceipt(packId,serverTarget.protocol)
        else ServerPackConfirmation(packId, host.logger).also { tracker ->
            if (renderer == "auto") {
                if (serverTarget.protocol <= 771 || Bukkit.getPluginManager().getPlugin("ViaVersion") != null)
                    tracker.trackLegacy()
                else Bukkit.getPluginManager().registerEvents(ConfigurationEvents(tracker), host)
            }
        }
        protocols = ClientProtocols(host.logger)
        shaderRegistration = SceneRegistrations(host.logger)
        xerrEnabled = host.config.getBoolean("xerr.enabled", true)
        integration = findXerr(xerrEnabled)
        loader = ScreenLoader(host.dataFolder, requireNotNull(host.javaClass.classLoader.getResource(BASE_PACK_FILE)))
        active = loader.prepare().use { install(it, integration.apis) }
        reportPack(active.bundle)
        workers = ThreadPoolExecutor(4,4,30,TimeUnit.SECONDS,ArrayBlockingQueue(128),
            java.util.concurrent.ThreadFactory { task -> Thread(task,"LensUI-source").apply { isDaemon=true } })
        workers.allowCoreThreadTimeOut(true)
        accepting = true
        LensCommands(
            catalog = { active.bundle },
            open = { player, id ->
                open(player, id) { options ->
                    val bundle = active.bundle
                    OfficialScreens.command(id, bundle.screens.getValue(id), bundle.art, player, options)
                }
            },
            close = { player -> close(player.uniqueId, reason = LensCloseReason.USER) },
            reload = ::reload,
            export = ::export,
            stats = { sender ->
                sender.sendMessage("LensUI · ${sessions.size} sessions")
                sessions.values.take(16).forEach { sender.sendMessage(it.stats()) }
            }
        ).register(requireNotNull(host.getCommand("lensui")))
        Bukkit.getPluginManager().registerEvents(this, host)
        var ticks = 0
        ticker = Bukkit.getScheduler().runTaskTimer(host, Runnable {
            finishReload()
            finishExport()
            if (++ticks == 20) {
                ticks = 0
                expireEnhancedSessions()
            }
            if (sessions.isEmpty()) return@Runnable
            sessions.values.toList().forEach { session ->
                if (sessions[session.id] === session) guard(session) { session.tick() }
            }
        }, 1L, 1L)
        host.logger.info("LensUI ready: ${active.bundle.screens.size} screens, /lensui")
    }

    private fun <T> background(work: () -> T): CompletableFuture<T> = CompletableFuture.supplyAsync({ work() }) { task ->
        Bukkit.getScheduler().runTaskAsynchronously(host, task)
    }

    private fun reload(sender: CommandSender, target: String?) {
        if (pending != null || exporting != null) return sender.sendMessage("LensUI · 已有重载或导出任务正在执行。")
        val source = loader
        val previous = active.bundle
        pending = Reload(sender, target, background { source.prepare(previous, target) })
        sender.sendMessage("LensUI · 正在后台校验界面并编译素材。")
    }

    private fun export(sender: CommandSender, id: String) {
        if (pending != null || exporting != null) return sender.sendMessage("LensUI · 已有重载或导出任务正在执行。")
        val pack = active.bundle.packages[id] ?: return sender.sendMessage("LensUI · 未知包：$id")
        val source = loader
        exporting = Export(sender, background { source.export(pack) })
        sender.sendMessage("LensUI · 正在后台导出 $id。")
    }

    private fun finishExport() {
        val job = exporting ?: return
        if (!job.work.isDone) return
        exporting = null
        try {
            val file = job.work.join()
            job.sender.sendMessage("LensUI · 已导出 exports/${file.name}")
        } catch (e: CompletionException) {
            val cause = e.cause ?: e
            job.sender.sendMessage("LensUI · 导出失败：${cause.message}")
            host.logger.log(Level.WARNING, "LensUI export rejected", cause)
        }
    }

    private fun finishReload() {
        val job = pending ?: return
        if (!job.work.isDone) return
        pending = null
        val next = try {
            job.work.join().use { prepared ->
                if (job.target == null) host.reloadConfig()
                val nextTimeout = if (job.target == null) readTimeout() else timeout
                val enabled = if (job.target == null) host.config.getBoolean("xerr.enabled", true) else xerrEnabled
                val nextIntegration = if (job.target == null) findXerr(enabled) else integration
                install(prepared, nextIntegration.apis, previous = active.takeIf { job.target != null }).also {
                    timeout = nextTimeout
                    xerrEnabled = enabled
                    integration = nextIntegration
                }
            }
        } catch (e: Exception) {
            val cause = if (e is CompletionException) e.cause ?: e else e
            job.sender.sendMessage("LensUI · 重载失败，保留旧界面：${cause.message}")
            host.logger.log(Level.WARNING, "LensUI reload rejected", cause)
            return
        }
        val bundle = next.bundle
        accepting = false
        active = next
        sessions.values.filter { bundle.invalidates(it.screenId) }.forEach { session ->
            if (sessions[session.id] === session) close(session.id, reason=LensCloseReason.RELOAD)
        }
        expireEnhancedSessions()
        accepting = host.isEnabled
        reportPack(bundle)
        val notice = when {
            !bundle.packChanged -> "。"
            integration.apis.isNotEmpty() -> "，资源包已变更，请用 /xerr pack 重新发布并让客户端应用。"
            else -> "，独立资源包已变更，请重新分发并更新 SHA-1。"
        }
        job.sender.sendMessage("LensUI · 已加载 ${bundle.screens.size} 个界面$notice")
    }

    private fun install(prepared: PreparedScreens, apis: Map<MinecraftTarget, XerrShaderApi>, previous: Installed? = null): Installed {
        var compiled = emptyMap<String, KetherBook>()
        val bundle = prepared.commit(
            validateScripts = { trees ->
                compiled = trees.mapValues { (id, tree) ->
                    if (previous != null && previous.bundle.screens[id] === tree) previous.books.getValue(id)
                    else KetherBook(id, tree.scripts)
                }
            },
            publish = { publish -> shaderRegistration.install(apis, prepared.scenes, publish) },
            isItem = { name -> Material.getMaterial(name)?.let { type -> type.isItem && type != Material.AIR } == true }
        )
        return Installed(bundle, compiled)
    }

    private fun findXerr(enabled: Boolean): XerrIntegration {
        val provider = if (enabled) Bukkit.getPluginManager().getPlugin("Xerr") else null
        val api = provider?.takeIf { it.isEnabled }?.let { xerr ->
            try {
                XerrShaderApi.bind(host, xerr).also { groups ->
                    host.logger.info("LensUI · Xerr ${xerr.pluginMeta.version} ShaderExtensions · ${groups.keys.joinToString { it.version }}")
                }
            } catch (failure: Exception) {
                host.logger.warning("LensUI · Xerr ${xerr.pluginMeta.version} 未提供兼容的 ShaderExtensions API：${failure.message}")
                null
            } catch (failure: LinkageError) {
                host.logger.warning("LensUI · Xerr ${xerr.pluginMeta.version} 的 ShaderExtensions API 无法加载：${failure.message}")
                null
            }
        }
        return XerrIntegration(PackAuthority.select(enabled, provider != null, !api.isNullOrEmpty()), api.orEmpty())
    }

    private fun reportPack(bundle: ScreenBundle) {
        if (bundle.packChanged) host.logger.info("LensUI · 已生成独立包 $PACK_FILE，SHA-1=${bundle.sha1}")
        if (renderer != "auto") return
        val advertised = confirmation.advertised() ?: return
        val hashes = MinecraftTarget.values().mapNotNull(::expectedPackSha1).toSet()
        if (hashes.isNotEmpty() && hashes.none { advertised.matches(advertised, it) }) {
            host.logger.warning("LensUI · server.properties 的资源包 SHA-1 与当前发布值不同，登录协商无法启用增强渲染。")
        }
    }

    @EventHandler fun xerrEnabled(event: PluginEnableEvent) {
        if (event.plugin.name != "Xerr" || !xerrEnabled) return
        val next = findXerr(true)
        try {
            shaderRegistration.install(next.apis, active.bundle.scenes) {}
            integration = next
            reportPack(active.bundle)
        } catch (failure: Exception) {
            integration = XerrIntegration(PackAuthority.UNAVAILABLE)
            host.logger.log(Level.WARNING, "LensUI · 注册 Xerr 着色器扩展失败。", failure)
        }
        expireEnhancedSessions()
    }

    @EventHandler fun xerrDisabled(event: PluginDisableEvent) {
        if (event.plugin.name != "Xerr" || !xerrEnabled) return
        integration = XerrIntegration(PackAuthority.UNAVAILABLE)
        shaderRegistration.close()
        expireEnhancedSessions()
    }

    fun hasScreen(id: String): Boolean = accepting && id in active.bundle.screens

    fun session(player: Player): LensSession? {
        check(Bukkit.isPrimaryThread())
        return sessions[player.uniqueId]
    }

    private fun readTimeout() = SessionTimeout(
        host.config.getInt("session.idle-seconds", 180), host.config.getInt("session.max-seconds", 1800)
    )

    fun open(player: Player, screen: String, configure: Consumer<LensOptions>? = null): LensSession? {
        val result = tryOpen(player, screen, configure)
        result.failure?.let { player.sendMessage("LensUI · ${it.message}${if (it == LensOpenFailure.UNKNOWN_SCREEN) "：$screen" else ""}") }
        return result.session
    }

    @Suppress("DEPRECATION") // Paper exposes the client ground flag for admission to the UI.
    fun tryOpen(player: Player, screen: String, configure: Consumer<LensOptions>?): LensOpenResult {
        check(Bukkit.isPrimaryThread()) { "LensUI.tryOpen requires the main thread" }
        fun failure(reason: LensOpenFailure) = LensOpenResult(null, reason)
        if (!accepting || !::host.isInitialized || !host.isEnabled) return failure(LensOpenFailure.NOT_READY)
        if (!player.hasPermission("lensui.open")) return failure(LensOpenFailure.NO_PERMISSION)
        val installed = active
        val definition = installed.bundle.screens[screen] ?: return failure(LensOpenFailure.UNKNOWN_SCREEN)
        if (!player.isOnline || player.isDead || player.gameMode == org.bukkit.GameMode.SPECTATOR)
            return failure(LensOpenFailure.PLAYER_UNAVAILABLE)
        if (player.uniqueId in sessions || player.uniqueId in opening) return failure(LensOpenFailure.ALREADY_OPEN)
        if (inventoryType.invoke(player.openInventory) != org.bukkit.event.inventory.InventoryType.CRAFTING || player.itemOnCursor.type != Material.AIR)
            return failure(LensOpenFailure.INVENTORY_OPEN)
        if (player.isInsideVehicle || player.isSleeping || player.isGliding || (!player.isOnGround && !player.isFlying))
            return failure(LensOpenFailure.UNSTABLE_POSITION)
        val localPose = kotlin.math.abs(player.eyeHeight - 1.62) < 0.01 && player.passengers.isEmpty()
        // Vanilla text geometry depends on the viewer even in the no-pack fallback.
        val viewer = protocols.target(player)
        val client = viewer?.takeIf { localPose && renderer != "compatible" }
        val enhanced = client?.takeIf {
            renderer == "local" || automaticPackApplied(player, it, confirmation.advertised())
        }
        if ((definition.requiresPack || serverTarget.flatPrograms) && enhanced == null) {
            return failure(when {
                !localPose || renderer == "compatible" -> LensOpenFailure.RENDERER_UNAVAILABLE
                client == null -> LensOpenFailure.UNSUPPORTED_PROTOCOL
                else -> LensOpenFailure.RESOURCE_PACK_REQUIRED
            })
        }

        opening.add(player.uniqueId)
        var session: ScreenSession? = null
        try {
            val options = LensOptions()
            OfficialScreens.defaults(screen,definition.defaults,player,options,
                canJump = !serverTarget.flatPrograms && enhanced?.flatPrograms == false)
            configure?.accept(options)
            if (!accepting || active !== installed) return failure(LensOpenFailure.NOT_READY)
            if (!player.isOnline) return failure(LensOpenFailure.PLAYER_UNAVAILABLE)
            val created = ScreenSession(player, screen, definition, installed.bundle.art, enhanced, viewer, options,
                installed.books.getValue(screen), host.logger, workers, timeout) { reason -> close(player.uniqueId,reason=reason) }
            session = created
            sessions[created.id] = created
            created.open()
            return if (created.isOpen) LensOpenResult(created, null) else failure(LensOpenFailure.START_FAILED)
        } catch (failure: Exception) {
            host.logger.log(Level.SEVERE, "LensUI could not open $screen", failure)
            if (session != null && sessions[session.id] === session) close(session.id, reason=LensCloseReason.ERROR)
            return LensOpenResult(null, LensOpenFailure.START_FAILED)
        } finally {
            opening.remove(player.uniqueId)
        }
    }

    private inline fun guard(session: ScreenSession, work: () -> Unit) {
        try { work() } catch (e: Exception) {
            host.logger.log(Level.SEVERE, "LensUI session failed", e)
            if (sessions[session.id] === session) close(session.id,reason=LensCloseReason.ERROR)
        }
    }

    private fun close(id: UUID, restoreRotation: Boolean = true, reason: LensCloseReason = LensCloseReason.INVALIDATED) {
        val session = sessions.remove(id) ?: return
        runCatching { session.close(restoreRotation,reason) }.onFailure { host.logger.log(Level.SEVERE, "LensUI cleanup failed", it) }
    }

    private fun expectedPackSha1(target: MinecraftTarget) =
        integration.authority.expectedSha1(active.bundle.sha1) { shaderRegistration.publishedSha1(target) }

    private fun automaticPackApplied(player: Player, target: MinecraftTarget, advertised: ServerPackIdentity?): Boolean {
        val expected = expectedPackSha1(target) ?: return false
        return integration.authority.permitsRendering(confirmation.matches(player, target.protocol, advertised, expected)) {
            shaderRegistration.isApplied(target, player.uniqueId) ||
                (confirmation as? ClassicReceipt)?.appliedWithoutId(player,expected) == true
        }
    }

    private fun expireEnhancedSessions() {
        if (sessions.isEmpty()) return
        val advertised = confirmation.advertised()
        for (session in sessions.values.toList()) {
            val target = session.clientTarget ?: continue
            val player = Bukkit.getPlayer(session.id)
            if (player == null || protocols.target(player) != target ||
                (renderer == "auto" && !automaticPackApplied(player, target, advertised))) {
                close(session.id)
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun packStatus(e: PlayerResourcePackStatusEvent) {
        // The play-phase status contains no hash. A later push can reuse the UUID.
        if (confirmation is ServerPackConfirmation && !(confirmation as ServerPackConfirmation).tracksChannel && e.id == packId) confirmation.forget(e.player)
    }
    @EventHandler fun quit(e: PlayerQuitEvent) {
        confirmation.forget(e.player)
        close(e.player.uniqueId, false, LensCloseReason.DISCONNECT)
    }
    @EventHandler fun death(e: PlayerDeathEvent) = close(e.entity.uniqueId, false)
    @EventHandler fun world(e: PlayerChangedWorldEvent) = close(e.player.uniqueId, false)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun teleport(e: PlayerTeleportEvent) = close(e.player.uniqueId, false)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun damaged(e: EntityDamageEvent) { if (e.entity is Player) close(e.entity.uniqueId) }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun container(e: InventoryOpenEvent) = close(e.player.uniqueId)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun mode(e: PlayerGameModeChangeEvent) = close(e.player.uniqueId)

    override fun onDisable() {
        accepting = false
        ticker?.cancel()
        // Do not publish a late result. Release a staged file even if the worker is still busy.
        pending?.work?.thenAccept { it.close() }
        pending = null
        exporting = null
        sessions.keys.toList().forEach { close(it,reason=LensCloseReason.DISABLE) }
        if (::confirmation.isInitialized) confirmation.close()
        if (::shaderRegistration.isInitialized) shaderRegistration.close()
        if (::workers.isInitialized) workers.shutdownNow()
        HandlerList.unregisterAll(this)
    }
}

private class ConfigurationEvents(private val confirmation: ServerPackConfirmation) : Listener {
    @EventHandler(priority = EventPriority.MONITOR)
    fun configurePack(e: PlayerConnectionInitialConfigureEvent) {
        confirmation.observe(e.connection)
    }
    @EventHandler fun reconfigure(e: PlayerConnectionReconfigureEvent) {
        confirmation.forget(e.connection)
    }
}
