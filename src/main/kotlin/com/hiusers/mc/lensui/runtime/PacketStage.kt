package com.hiusers.mc.lensui.runtime

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.protocol.attribute.Attributes
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemProfile
import com.github.retrooper.packetevents.protocol.entity.data.EntityData
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes.*
import com.github.retrooper.packetevents.protocol.entity.type.EntityType
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes
import com.github.retrooper.packetevents.protocol.item.ItemStack
import com.github.retrooper.packetevents.protocol.player.*
import com.github.retrooper.packetevents.resources.ResourceLocation
import com.github.retrooper.packetevents.util.*
import com.github.retrooper.packetevents.wrapper.PacketWrapper
import com.github.retrooper.packetevents.wrapper.play.server.*
import com.hiusers.mc.lensui.LensPlugin
import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.platform.MinecraftTarget
import com.hiusers.mc.lensui.platform.PacketLayout
import com.hiusers.mc.lensui.platform.TextDisplayMetrics
import io.github.retrooper.packetevents.util.SpigotConversionUtil
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.entity.Player
import java.util.Optional
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.floor

/** PacketEvents encodes the server ABI. Via translates after that; projection follows the viewer. */
internal class PacketStage(private val player: Player, config: TreeScreen, target: MinecraftTarget?, metrics: TextDisplayMetrics) :
    Stage(config.scale,target,config.localSensitivity,metrics) {
    companion object { private val ids = AtomicInteger(Int.MAX_VALUE) }
    val user = requireNotNull(PacketEvents.getAPI().playerManager.getUser(player))
    val layout = PacketLayout(LensPlugin.serverTarget,target)
    private val translation = layout.translation
    private val content = layout.content
    private val location = player.location
    private val x = if (local) floor(location.x) + 0.1875 + (config.localSensitivity-10)/128.0 + (config.scale-0.9)*0.001 else location.x
    private val z = if (local) floor(location.z) + 0.6875 else location.z
    private val y = if (local) 511.3125 else maxOf(player.world.maxHeight + 12.0,location.y + 8.0)
    private val origin = Vector3d(x,y,z)
    override val anchor = StageAnchor(x,y-player.eyeHeight,z)
    private val camera = ids.decrementAndGet()
    private val actors = mutableMapOf<String,Int>()
    private val displayTypes = mutableMapOf<String,EntityType>()
    private data class Draw(val type: EntityType, val state: Any, val interpolate: Boolean, val metadata: (Any?) -> List<EntityData<*>>)
    private val draws = linkedMapOf<String,Draw>()
    private val interpolation = InterpolationClock()
    private val tweenTargets = hashSetOf<Int>()
    private val diff = MetadataDiff<EntityData<*>>({ it.index },{ it.value })
    private var spawned=0L
    private var destroyed=0L
    private var reused=0L
    private var unchanged=0L
    private var timingFields = 0L
    private var estimated=0L
    private val profiles = mutableMapOf<String,UUID>()
    private val frame = mutableListOf<PacketWrapper<*>>()
    @Volatile var marker: Long? = null
        private set
    private var editing = false

    override fun stats() = "actors=${actors.size} bundles=$bundles packets=$packets " +
        "metadata_fields=${diff.fields + timingFields} interpolation_starts=${interpolation.starts} skipped_fields=${diff.skipped} retained_actors=$unchanged " +
        "spawned=$spawned destroyed=$destroyed reused=$reused metadata_bytes_est=$estimated"
    fun write(packet: PacketWrapper<*>) { frame += packet }
    fun send(packet: PacketWrapper<*>) { user.sendPacketSilently(packet) }

    @Suppress("DEPRECATION")
    private fun time(value: Long) {
        val ticking = player.isPlayerTimeRelative && player.world.getGameRuleValue(org.bukkit.GameRule.DO_DAYLIGHT_CYCLE) != false
        val day = player.playerTime
        write(WrapperPlayServerTimeUpdate(value, day, ticking))
    }

    fun edit(active: Boolean) {
        editing = active
        marker = clock?.ticks(active)
        if (clock != null) marker?.let(::time)
        else if (local) write(WrapperPlayServerCamera(if (active) camera else player.entityId))
    }

    override fun refreshClock(age: Int) {
        if (clock != null && age % LegacyClock.REFRESH == 0) {
            edit(editing)
            flush(false)
        }
    }

    private fun lock(preserve: Boolean) {
        write(WrapperPlayServerEntityMetadata(player.entityId,listOf(EntityData(5,BOOLEAN,true))))
        val creative = player.gameMode == org.bukkit.GameMode.CREATIVE
        write(WrapperPlayServerPlayerAbilities(creative,true,false,creative,0f,player.walkSpeed/2))
        write(WrapperPlayServerPlayerPositionAndLook(Vector3d(anchor.x,anchor.y,anchor.z),0f,0f,
            (if (preserve) 24 else 0).toByte(),anchor.teleportId))
    }

    override fun start() {
        if (local) {
            write(WrapperPlayServerChangeGameState(7,0f))
            write(WrapperPlayServerChangeGameState(8,0f))
            lock(false)
            if (clock != null) return edit(false)
        }
        val pos = if (local) Vector3d(x,y,z+0.03125) else origin
        write(WrapperPlayServerSpawnEntity(camera,Optional.of(UUID.randomUUID()),EntityTypes.TEXT_DISPLAY,
            pos,0f,0f,0f,0,Optional.empty()))
        if (!local) write(WrapperPlayServerCamera(camera))
    }

    override fun repairView() { if (local) { lock(true); flush(false) } }

    private fun actor(key: String, type: EntityType, state: Any, metadata: (Any?) -> List<EntityData<*>>) {
        drawing?.add(key)
        visible += key
        if (previous[key] == state && displayTypes[key] == type) {
            draws.remove(key)
            unchanged++
        } else draws[key]=Draw(type,state,interpolateGroup,metadata)
    }

    // Reuse only real, already spawned displays of the same wire type, never profiles.
    // Reset the full metadata on reassignment, before publishing the new hit map.
    private fun commitDraws(full: Boolean) {
        val spare = mutableMapOf<EntityType,ArrayDeque<Int>>()
        if (full) for (key in previous.keys - visible) {
            previous.remove(key)
            val type = displayTypes.remove(key)
            if (type == null) remove(key) else {
                val id = actors.remove(key) ?: continue
                diff.forget(id)
                spare.getOrPut(type) { ArrayDeque() }.addLast(id)
            }
        }
        for ((key,draw) in draws) {
            if (key in actors && displayTypes[key] != draw.type) {
                remove(key)
                previous.remove(key)
            }
            val prior = previous.put(key,draw.state)
            displayTypes[key]=draw.type
            val id = actors.getOrPut(key) {
                spare[draw.type]?.removeFirstOrNull()?.also { reused++ } ?: run {
                    val next=ids.decrementAndGet()
                    write(WrapperPlayServerSpawnEntity(next,Optional.of(UUID.randomUUID()),draw.type,origin,0f,180f,180f,0,Optional.empty()))
                    spawned++
                    next
                }
            }
            if (draw.interpolate && canTween(prior, draw.state)) tweenTargets += id
            diff.write(id,draw.metadata(prior))
        }
        draws.clear()
        val unused=spare.values.flatten()
        unused.forEach(interpolation::forget)
        if (unused.isNotEmpty()) {
            destroyed+=unused.size
            write(WrapperPlayServerDestroyEntities(*unused.toIntArray()))
        }
        diff.flush { id,changed ->
            val animate = id in tweenTargets && changed.any { it.index == translation || it.index == translation + 1 }
            var withClock: MutableList<EntityData<*>>? = null
            interpolation.apply(id,animate) { index, value ->
                if (withClock == null) withClock = changed.toMutableList()
                withClock.add(EntityData(index,INT,value))
                timingFields++
            }
            val fields = withClock ?: changed
            estimated+=6+fields.sumOf { field ->
                2L+when (val v=field.value) {
                    is Vector3f -> 12
                    is Quaternion4f -> 16
                    is Byte -> 1
                    is net.kyori.adventure.text.TextComponent -> 16+v.content().length*2
                    is Component -> 64
                    is ItemStack -> 32
                    else -> 5
                }
            }
            write(WrapperPlayServerEntityMetadata(id,fields))
        }
        tweenTargets.clear()
    }

    private fun canTween(old: Any?, next: Any): Boolean = when {
        old is Item && next is Item -> old.clip == null && next.clip == null && old.visual == next.visual
        old is Glyph && next is Glyph -> old.clip == null && next.clip == null &&
            old.value == next.value && old.component == next.component && old.font == next.font &&
            old.background == next.background && old.opacity == next.opacity &&
            old.opacity !in 247..249 && old.backgroundVisible == next.backgroundVisible
        else -> false
    }

    override fun glyph(key: String, g: Glyph) = actor(key,EntityTypes.TEXT_DISPLAY,g) { prior ->
        val pose = transform(g)
        val offset = Vector3f(pose.x, pose.y, pose.z)
        val scale = Vector3f(pose.width, pose.height, 1f)
        val last = prior as? Glyph
        fun light(value: Glyph) = if (mergedBackground && value.background != 0 && value.component == null) 7 else 15
        fun flags(value: Glyph): Byte = if (value.component == null && !value.translate) 0 else 9
        fun background(value: Glyph) = if (value.backgroundVisible) value.background else 0
        buildList {
            add(EntityData(translation,VECTOR3F,offset))
            add(EntityData(translation+1,VECTOR3F,scale))
            if (last == null || light(last) != light(g)) {
                val brightness = light(g)
                add(EntityData(translation+5,INT,(brightness shl 4) or (brightness shl 20)))
            }
            if (last == null || g.component != last.component || g.value != last.value || g.font != last.font ||
                g.bold != last.bold || g.translate != last.translate || g.rgb != last.rgb) {
                val text = g.component as? Component ?: run {
                    var value: Component = if (g.translate) Component.translatable(g.value) else Component.text(g.value)
                    if (g.bold) value = value.decorate(TextDecoration.BOLD)
                    if (g.font != null) value = value.font(Key.key(g.font))
                    value.color(TextColor.color(g.rgb))
                }
                add(EntityData(content,ADV_COMPONENT,text))
            }
            if (last?.lineWidth != g.lineWidth) add(EntityData(content+1,INT,g.lineWidth))
            if (last == null || background(last) != background(g)) add(EntityData(content+2,INT,background(g)))
            if (last?.opacity != g.opacity) add(EntityData(content+3,BYTE,g.opacity.toByte()))
            if (last == null || flags(last) != flags(g)) add(EntityData(content+4,BYTE,flags(g)))
        }
    }

    private fun stack(name: String?, visual: Visual?): ItemStack {
        val item = (visual as? StackSnapshot)?.bukkit ?: name?.let(Material::getMaterial)
            ?.takeIf { it.isItem && it != Material.AIR }?.let { org.bukkit.inventory.ItemStack(it) } ?: return ItemStack.EMPTY
        return SpigotConversionUtil.fromBukkitItemStack(item)
    }

    override fun treeItem(key: String, bounds: Rect, material: String, depth: Double, visual: Visual?, clip: StageClip?) =
        actor(key,EntityTypes.ITEM_DISPLAY,Item(bounds,visual ?: material,depth,clip)) { prior ->
            val u = unit * depth
            val size = (minOf(bounds.w,bounds.h)*u*0.86).toFloat()
            val offset = Vector3f(((bounds.x+bounds.w/2-240)*u+(clip?.x ?: 0)).toFloat(),
                ((135-bounds.y-bounds.h/2)*u+(clip?.y ?: 0)).toFloat(),(-depth+(clip?.z ?: 0)).toFloat())
            buildList {
                add(EntityData(translation,VECTOR3F,offset))
                add(EntityData(translation+1,VECTOR3F,Vector3f(size,size,size*0.004f)))
                if (prior !is Item) {
                    add(EntityData(translation+3,QUATERNION,Quaternion4f(0f,1f,0f,0f)))
                    add(EntityData(translation+5,INT,0xf000f0))
                    add(EntityData(content+1,BYTE,6.toByte()))
                }
                // Panning a canvas must not re-encode every visible item's component patch.
                if (prior !is Item || prior.visual != (visual ?: material))
                    add(EntityData(content,ITEMSTACK,stack(material,visual)))
            }
        }

    override fun discard(key: String) {
        draws.remove(key)
        previous.remove(key)
        remove(key)
    }

    private fun remove(key: String) {
        displayTypes.remove(key)
        actors.remove(key)?.let { diff.forget(it); interpolation.forget(it); destroyed++; write(WrapperPlayServerDestroyEntities(it)) }
        profiles.remove(key)?.let { write(WrapperPlayServerPlayerInfoRemove(listOf(it))) }
    }

    override fun avatar(box: Box, key: String, depth: Double, chest: String?, look: Appearance) {
        drawing?.add(key)
        visible += key
        val state = Figure(box,depth,look,chest)
        val old = previous.put(key,state) as? Figure
        if (old == state) return
        // The oldest protocols have no scale attribute. Choose the matching perspective depth.
        val distance = if (layout.scale) depth else 1.8 / (unit * minOf(box.h.toDouble(),box.w*2.3) * 0.67)
        val pos = Vector3d(x+(240-box.cx)*unit*distance,y+(135-box.y-box.h*0.8)*unit*distance,z+distance)
        if (old != null && old.look == look && old.chest == chest) {
            write(WrapperPlayServerEntityTeleport(actors.getValue(key),pos,163f,0f,false))
            if (old.box.w != box.w || old.box.h != box.h || old.depth != depth) scale(actors.getValue(key),box,depth)
            return
        }
        remove(key)
        val id = ids.decrementAndGet()
        actors[key] = id
        spawned++
        val profile = figureProfile(look)
        if (layout.mannequin) {
            write(WrapperPlayServerSpawnEntity(id,Optional.of(UUID.randomUUID()),EntityTypes.MANNEQUIN,pos,0f,163f,170f,0,Optional.empty()))
            write(WrapperPlayServerEntityMetadata(id,listOf(
                EntityData(5,BOOLEAN,true), EntityData(layout.skinLayers,BYTE,127.toByte()),
                EntityData(17,RESOLVABLE_PROFILE,profile), EntityData(18,BOOLEAN,true),
                EntityData(19,OPTIONAL_ADV_COMPONENT,Optional.empty<Component>()))))
        } else {
            val seed = profile.id ?: player.uniqueId
            val bits = UUID.randomUUID().mostSignificantBits
            val uuid = UUID(seed.mostSignificantBits xor bits,seed.leastSignificantBits xor bits)
            profiles[key] = uuid
            val textures = profile.properties.map { TextureProperty(it.name,it.value,it.signature) }
            val info = WrapperPlayServerPlayerInfoUpdate.PlayerInfo(UserProfile(uuid," ",textures))
            info.isListed = false
            write(WrapperPlayServerPlayerInfoUpdate(WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER,info))
            if (layout.spawnPlayer) write(WrapperPlayServerSpawnPlayer(id,uuid,pos,163f,0f,emptyList()))
            else write(WrapperPlayServerSpawnEntity(id,Optional.of(uuid),EntityTypes.PLAYER,pos,0f,163f,170f,0,Optional.empty()))
            write(WrapperPlayServerEntityMetadata(id,listOf(EntityData(layout.skinLayers,BYTE,127.toByte()))))
        }
        write(WrapperPlayServerEntityHeadLook(id,170f))
        scale(id,box,depth)
        val inv = player.inventory
        val gear = listOf<Triple<String,EquipmentSlot,org.bukkit.inventory.ItemStack?>>(
            Triple("head",EquipmentSlot.HELMET,inv.helmet),
            Triple("chest",EquipmentSlot.CHEST_PLATE,inv.chestplate),
            Triple("legs",EquipmentSlot.LEGGINGS,inv.leggings),
            Triple("feet",EquipmentSlot.BOOTS,inv.boots),
            Triple("mainhand",EquipmentSlot.MAIN_HAND,inv.itemInMainHand),
            Triple("offhand",EquipmentSlot.OFF_HAND,inv.itemInOffHand)
        )
        write(WrapperPlayServerEntityEquipment(id,gear.map { (slot,equipment,item) ->
            val value = when {
                slot in look.equipment -> stack(look.equipment[slot],look.stacks[slot])
                look.inherit && item != null && item.type != Material.AIR -> SpigotConversionUtil.fromBukkitItemStack(item)
                slot == "chest" -> stack(chest,null)
                else -> ItemStack.EMPTY
            }
            Equipment(equipment,value)
        }))
    }

    private fun scale(id: Int, box: Box, depth: Double) {
        if (!layout.scale) return
        val size = depth * unit * minOf(box.h.toDouble(),box.w*2.3) * 0.67 / 1.8
        write(WrapperPlayServerUpdateAttributes(id,listOf(
            WrapperPlayServerUpdateAttributes.Property(Attributes.SCALE,size,emptyList()))))
    }

    @Suppress("DEPRECATION") // Bukkit profile UUID on Spigot.
    private fun figureProfile(look: Appearance): ItemProfile {
        val custom = (look.profile as? ProfileSnapshot)?.bukkit
        if (custom != null) {
            val properties = custom.serialize()["properties"] as? Iterable<*>
            val values = (properties ?: emptyList<Any>()).mapNotNull { entry ->
                val data = entry as? Map<*,*> ?: return@mapNotNull null
                ItemProfile.Property(data["name"] as? String ?: return@mapNotNull null,
                    data["value"] as? String ?: return@mapNotNull null, data["signature"] as? String)
            }
            return ItemProfile(custom.name,custom.uniqueId,values)
        }
        val key = look.skin.orEmpty()
        val connections = PacketEvents.getAPI().protocolManager
        val online = when {
            skinUuid.matches(key) -> connections.getChannel(UUID.fromString(key))?.let(connections::getUser)
            skinName.matches(key) -> connections.users.firstOrNull { key.equals(it.profile?.name,ignoreCase = true) }
            else -> null
        }
        if (layout.mannequin && online == null) {
            if (skinUuid.matches(key)) return ItemProfile(null,UUID.fromString(key),emptyList())
            if (skinName.matches(key)) return ItemProfile(key,null,emptyList())
        }
        // Read the connection profile, never a different region's entity or inventory.
        val profile = online?.profile ?: user.profile
        val properties = profile.textureProperties.map { ItemProfile.Property(it.name,it.value,it.signature) }
        val result = ItemProfile(profile.name,profile.uuid,properties)
        if (layout.mannequin && local && packSkin.matches(key)) {
            val texture = ResourceLocation("lensui:generated/skin/${key.substringAfter(':')}/0")
            val model = if (look.model == "slim") PlayerModelType.SLIM else PlayerModelType.WIDE
            result.skinPatch = ItemProfile.SkinPatch(texture,null,null,model)
        }
        return result
    }

    fun materialTooltip(name: String?): StackSnapshot? {
        if (name == null || !materialName.matches(name)) return null
        val type = Material.getMaterial(name)?.takeIf { it.isItem && it != Material.AIR } ?: return null
        return StackSnapshot(org.bukkit.inventory.ItemStack(type))
    }

    override fun itemTooltip(snapshot: StackSnapshot) = packetTooltip(snapshot.bukkit, player)

    override fun flush(full: Boolean) {
        commitDraws(full)
        visible.clear()
        if (frame.isEmpty()) return
        bundles++
        packets += frame.size
        user.writePacketSilently(WrapperPlayServerBundle())
        try { frame.forEach { user.writePacketSilently(it) } }
        finally { frame.clear(); send(WrapperPlayServerBundle()) }
    }

    override fun destroy(online: Boolean) {
        marker = null
        draws.clear()
        diff.clear()
        interpolation.clear()
        tweenTargets.clear()
        frame.clear()
        if (!online) return
        if (clock != null) time(player.world.gameTime)
        if (clock == null) {
            write(WrapperPlayServerCamera(player.entityId))
            write(WrapperPlayServerDestroyEntities(camera))
        }
        if (local) restoreView()
        actors.keys.toList().forEach(::remove)
        flush(false)
    }

    private fun restoreView() {
        write(WrapperPlayServerEntityMetadata(player.entityId,listOf(EntityData(5,BOOLEAN,!player.hasGravity()))))
        val creative = player.gameMode == org.bukkit.GameMode.CREATIVE
        write(WrapperPlayServerPlayerAbilities(creative,player.isFlying,player.allowFlight,creative,player.flySpeed/2,player.walkSpeed/2))
        val rain = player.playerWeather?.let { it == org.bukkit.WeatherType.DOWNFALL } ?: player.world.hasStorm()
        write(WrapperPlayServerChangeGameState(7,if (rain) 1f else 0f))
        write(WrapperPlayServerChangeGameState(8,if (rain && player.world.isThundering) 1f else 0f))
    }
}
