package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.LensPlugin.bridge
import com.hiusers.mc.lensui.platform.MinecraftTarget
import com.hiusers.mc.lensui.platform.TextDisplayMetrics
import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.assets.*
import com.mojang.datafixers.util.Pair as Equipment
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.*
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Brightness
import net.minecraft.world.entity.*
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.phys.Vec3
import org.bukkit.Material
import org.bukkit.craftbukkit.inventory.CraftItemStack
import org.bukkit.inventory.ItemStack
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.floor

/** Entities are never added to the level. Each scene has exactly one receiver. */
internal class PaperStage(private val owner: ServerPlayer, scale: Double, clientTarget: MinecraftTarget?, localSensitivity: Int,
                          metrics: TextDisplayMetrics) : Stage(scale, clientTarget, localSensitivity, metrics) {
    private val level = bridge.level(owner)
    @Volatile private var clockPacket: ClientboundSetTimePacket? = null
    private var editing = false
    private val usePlayer = !bridge.target.mannequin || clientTarget?.mannequin == false

    fun rewriteTime(packet: ClientboundSetTimePacket) = clockPacket ?: packet
    private fun markClock() {
        if (clock == null) return
        val packet = bridge.time(owner, clock.ticks(editing))
        clockPacket = packet
        frame += packet
    }

    override fun refreshClock(age: Int) {
        if (clock != null && age % LegacyClock.REFRESH == 0) {
            markClock()
            flush(false)
        }
    }
    // The X fraction carries pointer gain and the finer screen scale used by shader clipping.
    private val origin = if (local) {
        val x = floor(owner.x) + 0.1875 + (localSensitivity - 10) / 128.0 + (scale - 0.9) * 0.001
        Vec3(x, 511.3125, floor(owner.z) + 0.6875)
    } else {
        Vec3(owner.x, maxOf(level.maxY + 12.0, owner.y + 8.0), owner.z)
    }
    val freeLook = if (local) FreeLook(owner, origin) else null
    override val anchor get() = freeLook?.anchor
    override fun stats() = "actors=${actors.size} bundles=$bundles packets=$packets"
    private val camera = Display.TextDisplay(bridge.text, level)
    private val actors = mutableMapOf<String, Entity>()
    private val playerKeys = mutableSetOf<String>()
    private val frame = mutableListOf<Packet<in ClientGamePacketListener>>()
    // At the virtual altitude even warm biomes can render precipitation as snow in
    // front of the UI. Never change world weather or the player's Bukkit override.
    private fun weather(restore: Boolean) {
        val current = bridge.level(owner)
        val override = owner.bukkitEntity.playerWeather
        val rain = when {
            !restore || override == org.bukkit.WeatherType.CLEAR -> 0f
            override == org.bukkit.WeatherType.DOWNFALL -> 1f
            else -> current.rainLevel
        }
        val thunder = if (restore && override != org.bukkit.WeatherType.CLEAR) current.thunderLevel else 0f
        frame += ClientboundGameEventPacket(ClientboundGameEventPacket.RAIN_LEVEL_CHANGE,rain)
        frame += ClientboundGameEventPacket(ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE,thunder)
    }

    override fun start() {
        if (local) weather(restore=false)
        if (freeLook != null) {
            freeLook.lock(frame, preserveLook = false)
            if (clock != null) return markClock()
            bridge.place(camera,origin.add(0.0, 0.0, 0.03125), 0f)
            spawn("camera", camera)
            return
        }
        bridge.place(camera,origin,0f)
        spawn("camera", camera)
        frame += ClientboundSetCameraPacket(camera)
    }

    override fun repairView() {
        freeLook?.lock(frame, preserveLook = true)
        flush(false)
    }

    // The client processes a bundle in one main-thread task. Keep the native screen,
    // camera marker and the display diff (notably the cursor) in the same frame.
    fun beginEditor(screen: ClientboundOpenScreenPacket, slots: ClientboundContainerSetContentPacket) {
        editing = true
        if (clock != null) markClock() else if (local) frame += ClientboundSetCameraPacket(camera)
        frame += screen
        frame += slots
    }

    fun endEditor(closeWindow: ClientboundContainerClosePacket?, pointer: Pointer) {
        if (closeWindow != null) frame += closeWindow
        if (local) {
            editing = false
            frame += bridge.rotate(pointer.viewYaw,pointer.viewPitch)
            if (clock != null) markClock() else frame += ClientboundSetCameraPacket(owner)
        }
    }

    private fun spawn(key: String, e: Entity) {
        actors[key] = e
        frame += ClientboundAddEntityPacket(e.id, e.uuid, e.x, e.y, e.z, e.xRot, e.yRot, e.type, 0, Vec3.ZERO, e.yHeadRot.toDouble())
        update(e)
    }

    private fun update(e: Entity) {
        e.entityData.packDirty()?.let { frame += ClientboundSetEntityDataPacket(e.id, it) }
    }

    private val slots = listOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
        EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND)

    override fun avatar(box: Box, key: String, depth: Double, chest: String?, look: Appearance) {
        drawing?.add(key)
        visible += key
        val state = Figure(box,depth,look,chest)
        val prior = previous.put(key,state) as? Figure
        if (prior == state) return
        val moved = prior?.box != box || prior.depth != depth
        val changed = prior?.look != look || prior.chest != chest
        // Before the scale attribute, choose depth to obtain the same projected height.
        val actorDepth = if (clientTarget?.inverseView == true) 1.8 / (unit * minOf(box.h.toDouble(),box.w*2.3) * 0.67) else depth
        val pos = project(box.cx, box.y + box.h * 0.80, actorDepth)
        val size = depth * unit * minOf(box.h.toDouble(),box.w*2.3) * 0.67 / 1.8
        val figure = if (usePlayer) {
            val existing = actors[key]
            if (existing != null && changed) {
                frame += ClientboundRemoveEntitiesPacket(existing.id)
                frame += ClientboundPlayerInfoRemovePacket(listOf(existing.uuid))
            }
            if (existing == null || changed) {
                val proxy = Display.TextDisplay(bridge.text,level)
                playerKeys += key
                actors[key] = proxy
                PlayerFigure.spawn(owner,proxy,look,pos,frame)
                proxy
            } else {
                if (moved) {
                    bridge.place(existing,pos,163f)
                    frame += ClientboundEntityPositionSyncPacket.of(existing)
                }
                existing
            }
        } else {
            val existing = actors[key]
            val avatar = MannequinFigure.prepare(existing,level,owner,look,local,pos,moved,changed)
            if (existing == null) spawn(key,avatar) else {
                if (moved) frame += ClientboundEntityPositionSyncPacket.of(avatar)
                if (changed) update(avatar)
            }
            avatar
        }
        if (clientTarget?.inverseView != true && (moved || (usePlayer && changed))) {
            val attribute = net.minecraft.world.entity.ai.attributes.AttributeInstance(Attributes.SCALE) {}
            attribute.baseValue = size
            frame += ClientboundUpdateAttributesPacket(figure.id, listOf(attribute))
        }
        if (!changed) return
        // Explicit empty entries clear equipment from an earlier appearance on this same entity.
        val gear = slots.map { slot ->
            val name = slot.name.lowercase()
            val override = look.equipment[name]
            val stack = when {
                override != null -> stack(override,look.stacks[name],emptyOnInvalid=true)
                look.inherit && !owner.getItemBySlot(slot).isEmpty -> owner.getItemBySlot(slot).copy()
                slot == EquipmentSlot.CHEST && chest != null -> stack(chest,null)
                else -> net.minecraft.world.item.ItemStack.EMPTY
            }
            Equipment.of(slot,stack)
        }
        frame += ClientboundSetEquipmentPacket(figure.id,gear)
    }

    private fun project(x: Double, y: Double, z: Double) = origin.add((240 - x) * unit * z, (135 - y) * unit * z, z)

    override fun itemTooltip(snapshot: StackSnapshot): List<net.kyori.adventure.text.Component> {
        val player = owner.bukkitEntity
        val context = io.papermc.paper.inventory.tooltip.TooltipContext.create(false, player.gameMode == org.bukkit.GameMode.CREATIVE)
        return bridge.copyForTooltip(snapshot.stack).computeTooltipLines(context, player)
    }

    override fun glyph(key: String, g: Glyph) {
        drawing?.add(key)
        visible += key
        val prior = previous.put(key, g) as? Glyph
        if (prior == g) return
        // A blink changes only the background metadata. Preserve the quad's transform and text.
        if (prior != null && prior.backgroundVisible != g.backgroundVisible &&
            prior.copy(backgroundVisible = g.backgroundVisible) == g) {
            val entity = actors.getValue(key) as Display.TextDisplay
            entity.entityData.set(Display.TextDisplay.DATA_BACKGROUND_COLOR_ID, if (g.backgroundVisible) g.background else 0)
            update(entity)
            return
        }
        val existing = actors[key] as Display.TextDisplay?
        val e = existing ?: Display.TextDisplay(bridge.text, level).apply {
            bridge.place(this,this@PaperStage.origin,180f)
            setBrightnessOverride(Brightness.FULL_BRIGHT)
            entityData.set(Display.TextDisplay.DATA_LINE_WIDTH_ID, 2048)
        }
        // 26.3+ draws backgrounds and glyphs through the same program. Mark only
        // private blank displays; real text must keep its original light values.
        if (mergedBackground) {
            e.setBrightnessOverride(if (g.background != 0 && g.component == null) Brightness(7, 7) else Brightness.FULL_BRIGHT)
        }
        val pose = transform(g)
        val offset = Vector3f(pose.x, pose.y, pose.z)
        e.setTransformation(bridge.transform(offset, Vector3f(pose.width, pose.height, 1f)))
        val component = g.component as? Component ?: if (g.translate) Component.translatable(g.value).withColor(g.rgb)
            else Component.literal(g.value).withColor(g.rgb).also { literal ->
            if (g.bold) literal.withStyle(net.minecraft.ChatFormatting.BOLD)
            g.font?.let { literal.withStyle(bridge.font(it)) }
        }
        e.setFlags(if (g.component == null && !g.translate) 0 else (Display.TextDisplay.FLAG_ALIGN_LEFT.toInt() or Display.TextDisplay.FLAG_SHADOW.toInt()).toByte())
        e.entityData.set(Display.TextDisplay.DATA_LINE_WIDTH_ID, g.lineWidth)
        e.setTextOpacity(g.opacity.toByte())
        e.setText(component)
        e.entityData.set(Display.TextDisplay.DATA_BACKGROUND_COLOR_ID, if (g.backgroundVisible) g.background else 0)
        if (existing == null) spawn(key, e) else update(e)
    }

    private fun stack(material: String, visual: Visual?, emptyOnInvalid: Boolean = false): net.minecraft.world.item.ItemStack {
        if (visual is StackSnapshot) return visual.stack.copy()
        if (material == "AIR") return net.minecraft.world.item.ItemStack.EMPTY
        val type = Material.getMaterial(material)?.takeIf { it.isItem && it != Material.AIR }
        if (type == null && emptyOnInvalid) return net.minecraft.world.item.ItemStack.EMPTY
        return CraftItemStack.asNMSCopy(ItemStack(type ?: Material.BARRIER))
    }

    override fun treeItem(key: String, bounds: Rect, material: String, depth: Double, visual: Visual?, clip: StageClip?) {
        drawing?.add(key)
        visible += key
        val state = Item(bounds, visual ?: material, depth, clip)
        val prior = previous.put(key, state) as? Item
        if (prior==state) return
        val existing=actors[key] as Display.ItemDisplay?
        val e = existing ?: Display.ItemDisplay(bridge.item, level).apply {
            bridge.place(this,this@PaperStage.origin,180f)
            setBrightnessOverride(Brightness.FULL_BRIGHT)
            setItemTransform(ItemDisplayContext.GUI)
        }
        if (prior?.visual != state.visual) e.setItemStack(stack(material,visual))
        val u = unit * depth
        val offset = Vector3f(((bounds.x + bounds.w / 2 - 240) * u + (clip?.x ?: 0)).toFloat(),
            ((135 - bounds.y - bounds.h / 2) * u + (clip?.y ?: 0)).toFloat(), (-depth + (clip?.z ?: 0)).toFloat())
        val size = (minOf(bounds.w, bounds.h) * u * 0.86).toFloat()
        // 26.2 ItemDisplayRenderer adds a Y half-turn before drawing the GUI model.
        // Cancel it in model space, before depth compression, without rotating the slot offset.
        val undoDisplayYaw = Quaternionf(0f, 1f, 0f, 0f)
        e.setTransformation(bridge.transform(offset, Vector3f(size, size, size * 0.004f), undoDisplayYaw))
        if (existing==null) spawn(key,e) else update(e)
    }

    override fun flush(full: Boolean) {
        if (full) {
            val unused = previous.keys - visible
            if (unused.isNotEmpty()) {
                val profiles = unused.filter { playerKeys.remove(it) }.mapNotNull { actors[it]?.uuid }
                if (profiles.isNotEmpty()) frame += ClientboundPlayerInfoRemovePacket(profiles)
                val removed = unused.mapNotNull { previous.remove(it); actors.remove(it)?.id }
                frame += ClientboundRemoveEntitiesPacket(*removed.toIntArray())
            }
        }
        if (frame.isNotEmpty()) {
            bundles++; packets+=frame.size
            owner.connection.send(ClientboundBundlePacket(frame.toList()))
        }
        visible.clear()
        frame.clear()
    }

    override fun destroy(online: Boolean) {
        frame.clear()
        try {
            if (online) {
                if (clock != null) {
                    clockPacket = null
                    frame += bridge.time(owner, owner.bukkitEntity.world.gameTime)
                }
                freeLook?.restore(frame)
                if (local) weather(restore=true)
                frame += ClientboundSetCameraPacket(owner)
                if (actors.isNotEmpty()) frame += ClientboundRemoveEntitiesPacket(*actors.values.map { it.id }.toIntArray())
                if (playerKeys.isNotEmpty()) frame += ClientboundPlayerInfoRemovePacket(playerKeys.mapNotNull { actors[it]?.uuid })
                flush(false)
            }
        } finally {
            actors.clear()
            groups.clear()
            previous.clear()
            visible.clear()
            frame.clear()
        }
    }
}
