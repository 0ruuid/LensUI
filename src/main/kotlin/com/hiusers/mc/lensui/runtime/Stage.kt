package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.LensPlugin.bridge
import com.hiusers.mc.lensui.platform.MinecraftTarget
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
internal class Stage(private val owner: ServerPlayer, scale: Double, clientTarget: MinecraftTarget?, localSensitivity: Int) {
    val local = clientTarget != null
    // Brightness metadata belongs to the viewer's text pipeline, not the server ABI.
    private val mergedBackground = clientTarget?.oit == true
    private val level = bridge.level(owner)
    private val clock = if (clientTarget?.legacyClock == true) LegacyClock(scale,localSensitivity) else null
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

    fun refreshClock(age: Int) {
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
    private val unit = STAGE_UNIT * (clock?.scale ?: scale)
    // Text background alpha 170..250 carries local hover scale without disturbing layer depth.
    private val hoverMarker = 170 + ((scale - 0.5) * 100 + 0.5).toInt()
    private val camera = Display.TextDisplay(bridge.text, level)
    private val actors = mutableMapOf<String, Entity>()
    private val playerKeys = mutableSetOf<String>()
    private val previous = mutableMapOf<String, Any>()
    private val frame = mutableListOf<Packet<in ClientGamePacketListener>>()
    private val visible = mutableSetOf<String>()

    private var packets=0L
    private var bundles=0L
    private val groups=mutableMapOf<String,MutableSet<String>>()
    private var drawing: MutableSet<String>? = null
    var opacity=1.0
    val packetCount get() = packets
    fun stats() = "actors=${actors.size} bundles=$bundles packets=$packets"
    fun beginGroup(key:String, alpha:Double) {
        opacity=alpha
        drawing=mutableSetOf<String>().also { groups[key]=it }
    }
    fun endGroup() { drawing=null; opacity=1.0 }
    fun retain(key:String) { groups[key]?.let { visible.addAll(it) } }
    fun prune(keys:Set<String>) { groups.keys.retainAll(keys) }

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

    fun start() {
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

    fun repairView() {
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

    fun backdrop() {
        if (local) glyph("backdrop", Glyph(" ", 0, 0xff0f0c1a.toInt(), 240.0, 135.0, 120.0, 40.0, 7.5))
    }

    private fun spawn(key: String, e: Entity) {
        actors[key] = e
        frame += ClientboundAddEntityPacket(e.id, e.uuid, e.x, e.y, e.z, e.xRot, e.yRot, e.type, 0, Vec3.ZERO, e.yHeadRot.toDouble())
        update(e)
    }

    private fun update(e: Entity) {
        e.entityData.packDirty()?.let { frame += ClientboundSetEntityDataPacket(e.id, it) }
    }

    private data class Figure(val box: Box, val depth: Double, val look: Appearance, val chest: String?)
    private val slots = listOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
        EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND)

    fun avatar(box: Box, key: String, depth: Double, chest: String?, look: Appearance) {
        drawing?.add(key)
        visible += key
        val state = Figure(box,depth,look,chest)
        val prior = previous.put(key,state) as? Figure
        if (prior == state) return
        val moved = prior?.box != box || prior.depth != depth
        val changed = prior?.look != look || prior.chest != chest
        val pos = project(box.cx, box.y + box.h * 0.80, depth)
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
        if (moved || (usePlayer && changed)) {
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

    private data class Glyph(
        val value: String, val rgb: Int, val background: Int,
        val px: Double, val py: Double, val sx: Double, val sy: Double, val z: Double,
        val font: String? = null, val opacity: Int = 255, val bold: Boolean = false,
        val backgroundVisible: Boolean = true, val component: Component? = null, val lineWidth: Int = 2048,
        val clip: StageClip? = null,
    )

    fun panel(key: String, box: Box, rgb: Int, z: Double = 6.1, feedback: LocalHover = LocalHover.NONE, surface: String = "raised",
              bounds: Rect? = null) {
        val depth = z
        val alpha = when {
            local && opacity>=1.0 && surface=="inset" -> 161
            local && opacity>=1.0 && surface=="flat" -> 162
            local && opacity>=1.0 && surface=="pressed" -> 163
            local && opacity>=1.0 && surface=="disabled" -> 164
            local && opacity>=1.0 && surface=="frame" -> 165
            local && feedback == LocalHover.OUTLINE -> 167
            local && feedback == LocalHover.FACE -> hoverMarker
            opacity >= 1 -> 255
            else -> (opacity * if(local) 160 else 255).toInt().coerceAtLeast(1)
        }
        val visible = Rect(box.x.toDouble(), box.y.toDouble(), box.w.toDouble(), box.h.toDouble())
        // Keep the real edges that are close enough to affect the visible part of the border.
        val geometry = if (bounds != null && local && surface != "flat") {
            bounds.intersect(Rect(visible.x - 16, visible.y - 16, visible.w + 32, visible.h + 32))
        } else null
        val clip = geometry?.let { StageClip.forBox(it, box, unit * depth) }
        val rect = if (clip != null) requireNotNull(geometry) else visible
        // A single default space occupies four pixels plus the TextDisplay background margin.
        glyph(key, Glyph(" ", 0, rgb or (alpha shl 24), rect.x + rect.w / 2, rect.y + rect.h / 2,
            rect.w / 5, rect.h / 10, depth, clip = clip))
    }

    fun label(key: String, text: String, x: Double, y: Double, rgb: Int, size: Double = 1.0, z: Double = 5.6, font: String? = null, bold: Boolean = false) {
        glyph(key, Glyph(text, rgb, 0, x, y, size, size, z, font, textOpacity(), bold))
    }

    fun translatedLabel(key: String, translationKey: String, x: Double, y: Double, rgb: Int, size: Double, z: Double, font: String?, bold: Boolean) {
        val component = Component.translatable(translationKey).withStyle(Style.EMPTY.withColor(net.minecraft.network.chat.TextColor.fromRgb(rgb)))
        glyph(key, Glyph("", rgb, 0, x, y, size, size, z, font, textOpacity(), bold, component = component))
    }

    fun tooltipText(text: Component, x: Double, lastLineY: Double, size: Double, lineWidth: Int) {
        val depth = 1.82
        // Alpha marks the tooltip quad. Green and blue carry the projected glyph size
        // in world units so the shader can add padding at the same scale as the text.
        val glyphUnit = (size * depth * unit * 65536 + 0.5).toInt().coerceIn(1, 65535)
        // Red stores the fade independently of the marker and the glyph projection scale.
        val fade = (opacity * 255).toInt().coerceIn(1,255)
        val background = if (local) 0xa6000000.toInt() or (fade shl 16) or glyphUnit
            else ((opacity * 240).toInt() shl 24) or 0x100611
        glyph("hint.text", Glyph("", 0xffffff, background, x, lastLineY, size, size, depth,
            component = text, lineWidth = lineWidth, opacity = textOpacity()))
    }

    fun itemTooltip(snapshot: StackSnapshot): List<net.kyori.adventure.text.Component> {
        val player = owner.bukkitEntity
        val context = io.papermc.paper.inventory.tooltip.TooltipContext.create(false, player.gameMode == org.bukkit.GameMode.CREATIVE)
        return bridge.copyForTooltip(snapshot.stack).computeTooltipLines(context, player)
    }

    fun caret(box: Rect, depth: Double, alpha: Double, shown: Boolean) {
        // The existing flat fill style uses alpha 162 in the enhanced renderer.
        val coverage = when {
            alpha < 1.0 -> (alpha * if (local) 160 else 255).toInt().coerceAtLeast(1)
            local -> 162
            else -> 255
        }
        val background = (coverage shl 24) or 0xffffff
        glyph("input-caret", Glyph(" ", 0, background, box.x + box.w / 2, box.y + box.h / 2,
            box.w / 5, box.h / 10, depth, backgroundVisible = shown))
    }

    // Values 247..249 carry bitmap clipping; never generate them for ordinary glyphs.
    private fun textOpacity(): Int {
        val alpha = if (opacity >= 1.0) 255 else (opacity * 246).toInt().coerceAtLeast(4)
        return if (mergedBackground && alpha == 166) 165 else alpha
    }

    fun image(key: String, box: Rect, clip: Rect, piece: Piece, depth: Double) {
        // BitmapProvider measures the rightmost non-transparent column, not the full image.
        val sx = box.w * piece.height / (8.0 * piece.width)
        val center = box.x + piece.advance * sx / 2.0
        val (opacity,rgb)=crop(box,box.intersect(clip) ?: return)
        glyph(key, Glyph(piece.symbol, rgb, 0, center, box.y+box.h/2, sx, box.h/8.0, depth, piece.font, opacity=if(opacity==255) textOpacity() else opacity))
    }

    private fun glyph(key: String, g: Glyph) {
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
            bridge.place(this,this@Stage.origin,180f)
            setBrightnessOverride(Brightness.FULL_BRIGHT)
            entityData.set(Display.TextDisplay.DATA_LINE_WIDTH_ID, 2048)
        }
        // 26.3+ draws backgrounds and glyphs through the same program. Mark only
        // private blank displays; real text must keep its original light values.
        if (mergedBackground) {
            e.setBrightnessOverride(if (g.background != 0 && g.component == null) Brightness(7, 7) else Brightness.FULL_BRIGHT)
        }
        val pixel = g.z * unit
        // Vanilla centers a line at +1 glyph pixel and its background at +0.5.
        // Subtract that bearing *before* scaling, otherwise a wide panel moves by 20%.
        val bearing = if (g.background == 0) 1.0 else 0.5
        val offset = Vector3f(
            ((g.px - 240 - g.sx * bearing) * pixel + (g.clip?.x ?: 0)).toFloat(),
            ((135 - g.py - g.sy * 5) * pixel + (g.clip?.y ?: 0)).toFloat(),
            (-g.z + (g.clip?.z ?: 0)).toFloat()
        )
        e.setTransformation(bridge.transform(offset, Vector3f((g.sx * pixel * 40).toFloat(), (g.sy * pixel * 40).toFloat(), 1f), null))
        val component = g.component ?: Component.literal(g.value).withColor(g.rgb).also { literal ->
            if (g.bold) literal.withStyle(net.minecraft.ChatFormatting.BOLD)
            g.font?.let { literal.withStyle(bridge.font(it)) }
        }
        e.setFlags(if (g.component == null) 0 else (Display.TextDisplay.FLAG_ALIGN_LEFT.toInt() or Display.TextDisplay.FLAG_SHADOW.toInt()).toByte())
        e.entityData.set(Display.TextDisplay.DATA_LINE_WIDTH_ID, g.lineWidth)
        e.setTextOpacity(g.opacity.toByte())
        e.setText(component)
        e.entityData.set(Display.TextDisplay.DATA_BACKGROUND_COLOR_ID, if (g.backgroundVisible) g.background else 0)
        if (existing == null) spawn(key, e) else update(e)
    }

    private fun stack(material: String, visual: Visual?, emptyOnInvalid: Boolean = false): net.minecraft.world.item.ItemStack {
        if (visual is StackSnapshot) return visual.stack.copy()
        if (material == "AIR") return net.minecraft.world.item.ItemStack.EMPTY
        val type = Material.getMaterial(material)?.takeIf { it.isItem && !it.isAir }
        if (type == null && emptyOnInvalid) return net.minecraft.world.item.ItemStack.EMPTY
        return CraftItemStack.asNMSCopy(ItemStack(type ?: Material.BARRIER))
    }

    private data class Item(val bounds: Rect, val visual: Any, val depth: Double, val clip: StageClip?)

    fun treeItem(key: String, bounds: Rect, material: String, depth: Double, visual: Visual?, clip: StageClip?) {
        drawing?.add(key)
        visible += key
        val state = Item(bounds, visual ?: material, depth, clip)
        val prior = previous.put(key, state) as? Item
        if (prior==state) return
        val existing=actors[key] as Display.ItemDisplay?
        val e = existing ?: Display.ItemDisplay(bridge.item, level).apply {
            bridge.place(this,this@Stage.origin,180f)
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

    fun cursor(pointer: Pointer, text: Boolean, hand: Boolean = false) {
        if (local) {
            // The GPU moves this single constant quad; pointer movement causes no metadata packets.
            val stamp = when { text -> 0xfffd0fc6.toInt(); hand -> 0xfffd0fc7.toInt(); else -> 0xfffd0fc5.toInt() }
            glyph("cursor", Glyph(" ", 0, stamp, 240.0, 135.0, 16.0 / 5, 18.0 / 10, 1.45))
            return
        }
        val symbol = when { text -> "Ⅰ"; hand -> "✦"; else -> "◥" }
        label("cursor-shadow", symbol, pointer.x + 0.5, pointer.y + 0.6, 0x101010, 1.19, 1.5)
        label("cursor", symbol, pointer.x, pointer.y, 0xffffff, 1.07, 1.48)
    }

    fun paint(commands: List<DrawCommand>) {
        for (command in commands) when (command) {
            is DrawCommand.Panel -> panel(command.key,command.box,command.rgb,command.depth,
                command.feedback,command.surface,command.bounds)
            is DrawCommand.Text -> {
                if (command.translate) translatedLabel(command.key,command.text,command.x,command.y,command.rgb,
                    command.size,command.depth,command.font,command.bold)
                else label(command.key,command.text,command.x,command.y,command.rgb,
                    command.size,command.depth,command.font,command.bold)
            }
            is DrawCommand.Bitmap -> image(command.key,command.box,command.clip,command.piece,command.depth)
            is DrawCommand.Item -> treeItem(command.key,command.bounds,command.material,command.depth,
                command.visual,command.clip)
            is DrawCommand.Avatar -> avatar(command.box,command.key,command.depth,command.chest,command.look)
        }
    }

    fun flush(full: Boolean) {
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

    fun destroy(online: Boolean = true) {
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
