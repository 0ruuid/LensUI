package com.hiusers.mc.lensui.runtime

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.protocol.entity.data.EntityData
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes.*
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes
import com.github.retrooper.packetevents.protocol.entity.type.EntityType
import com.github.retrooper.packetevents.protocol.item.ItemStack
import com.github.retrooper.packetevents.protocol.player.*
import com.github.retrooper.packetevents.util.*
import com.github.retrooper.packetevents.wrapper.PacketWrapper
import com.github.retrooper.packetevents.wrapper.play.server.*
import com.hiusers.mc.lensui.LensPlugin
import com.hiusers.mc.lensui.core.*
import com.hiusers.mc.lensui.platform.MinecraftTarget
import io.github.retrooper.packetevents.util.SpigotConversionUtil
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import java.util.Optional
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.floor

/** PacketEvents encodes the server ABI. Via translates after that; projection follows the viewer. */
internal class ClassicStage(private val player: Player, config: TreeScreen, target: MinecraftTarget?) :
    Stage(config.scale,target,config.localSensitivity) {
    companion object { private val ids = AtomicInteger(Int.MAX_VALUE) }
    val user = requireNotNull(PacketEvents.getAPI().playerManager.getUser(player))
    private val oldest = LensPlugin.serverTarget.protocol == 763
    // 1.20.2 inserted teleport duration before the transformation metadata.
    private val translation = if (oldest) 10 else 11
    private val content = translation + 12
    private val location = player.location
    private val x = floor(location.x) + 0.1875 + (config.localSensitivity-10)/128.0 + (config.scale-0.9)*0.001
    private val z = floor(location.z) + 0.6875
    private val origin = Vector3d(x,511.3125,z)
    override val anchor = StageAnchor(x,511.3125-player.eyeHeight,z)
    private val actors = mutableMapOf<String,Int>()
    private val profiles = mutableMapOf<String,UUID>()
    private val frame = mutableListOf<PacketWrapper<*>>()
    @Volatile var marker: Long? = null
        private set
    private var editing = false

    override fun stats() = "actors=${actors.size} bundles=$bundles packets=$packets"
    fun write(packet: PacketWrapper<*>) { frame += packet }
    fun send(packet: PacketWrapper<*>) { user.sendPacketSilently(packet) }

    @Suppress("DEPRECATION")
    private fun time(value: Long) {
        val ticking = player.isPlayerTimeRelative && player.world.getGameRuleValue(org.bukkit.GameRule.DO_DAYLIGHT_CYCLE) != false
        val day = player.playerTime
        write(WrapperPlayServerTimeUpdate(value, if (ticking) day else -day.coerceAtLeast(1)))
    }

    fun edit(active: Boolean) {
        editing = active
        marker = clock?.ticks(active)
        marker?.let(::time)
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
        write(WrapperPlayServerChangeGameState(7,0f))
        write(WrapperPlayServerChangeGameState(8,0f))
        lock(false)
        edit(false)
    }

    override fun repairView() { lock(true); flush(false) }

    private fun actor(key: String, type: EntityType, state: Any, metadata: () -> List<EntityData<*>>) {
        drawing?.add(key)
        visible += key
        if (previous.put(key,state) == state) return
        val id = actors.getOrPut(key) {
            val next = ids.decrementAndGet()
            write(WrapperPlayServerSpawnEntity(next,Optional.of(UUID.randomUUID()),type,origin,0f,180f,180f,0,Optional.empty()))
            next
        }
        write(WrapperPlayServerEntityMetadata(id,metadata()))
    }

    override fun glyph(key: String, g: Glyph) = actor(key,EntityTypes.TEXT_DISPLAY,g) {
        val pose = transform(g)
        val offset = Vector3f(pose.x, pose.y, pose.z)
        val scale = Vector3f(pose.width, pose.height, 1f)
        val text = g.component as? Component ?: run {
            var value: Component = if (g.translate) Component.translatable(g.value) else Component.text(g.value)
            if (g.bold) value = value.decorate(TextDecoration.BOLD)
            if (g.font != null) value = value.font(Key.key(g.font))
            value.color(TextColor.color(g.rgb))
        }
        val light = if (mergedBackground && g.background != 0 && g.component == null) 7 else 15
        listOf(EntityData(translation,VECTOR3F,offset), EntityData(translation+1,VECTOR3F,scale),
            EntityData(translation+5,INT,(light shl 4) or (light shl 20)),
            EntityData(content,ADV_COMPONENT,text),EntityData(content+1,INT,g.lineWidth),
            EntityData(content+2,INT,if (g.backgroundVisible) g.background else 0),
            EntityData(content+3,BYTE,g.opacity.toByte()),EntityData(content+4,BYTE,if (g.component == null) 0.toByte() else 9.toByte()))
    }

    private fun stack(name: String?, visual: Visual?): ItemStack {
        val item = (visual as? StackSnapshot)?.bukkit ?: name?.let(Material::getMaterial)
            ?.takeIf { it.isItem && it != Material.AIR }?.let { org.bukkit.inventory.ItemStack(it) } ?: return ItemStack.EMPTY
        return SpigotConversionUtil.fromBukkitItemStack(item)
    }

    override fun treeItem(key: String, bounds: Rect, material: String, depth: Double, visual: Visual?, clip: StageClip?) =
        actor(key,EntityTypes.ITEM_DISPLAY,Item(bounds,visual ?: material,depth,clip)) {
            val u = unit * depth
            val size = (minOf(bounds.w,bounds.h)*u*0.86).toFloat()
            val offset = Vector3f(((bounds.x+bounds.w/2-240)*u+(clip?.x ?: 0)).toFloat(),
                ((135-bounds.y-bounds.h/2)*u+(clip?.y ?: 0)).toFloat(),(-depth+(clip?.z ?: 0)).toFloat())
            listOf(EntityData(translation,VECTOR3F,offset), EntityData(translation+1,VECTOR3F,Vector3f(size,size,size*0.004f)),
                EntityData(translation+3,QUATERNION,Quaternion4f(0f,1f,0f,0f)),EntityData(translation+5,INT,0xf000f0),
                EntityData(content,ITEMSTACK,stack(material,visual)),EntityData(content+1,BYTE,6.toByte()))
        }

    private fun remove(key: String) {
        actors.remove(key)?.let { write(WrapperPlayServerDestroyEntities(it)) }
        profiles.remove(key)?.let { write(WrapperPlayServerPlayerInfoRemove(listOf(it))) }
    }

    override fun avatar(box: Box, key: String, depth: Double, chest: String?, look: Appearance) {
        drawing?.add(key)
        visible += key
        val state = Figure(box,depth,look,chest)
        val old = previous.put(key,state) as? Figure
        if (old == state) return
        // The oldest protocols have no scale attribute. Choose the matching perspective depth.
        val distance = 1.8 / (unit * minOf(box.h.toDouble(),box.w*2.3) * 0.67)
        val pos = Vector3d(x+(240-box.cx)*unit*distance,511.3125+(135-box.y-box.h*0.8)*unit*distance,z+distance)
        if (old != null && old.look == look && old.chest == chest) {
            write(WrapperPlayServerEntityTeleport(actors.getValue(key),pos,163f,0f,false))
            return
        }
        remove(key)
        val id = ids.decrementAndGet()
        val name = look.skin.orEmpty()
        val online = when {
            skinUuid.matches(name) -> Bukkit.getPlayer(UUID.fromString(name))
            skinName.matches(name) -> Bukkit.getPlayerExact(name)
            else -> null
        } ?: player
        val seed = online.uniqueId
        val bits = UUID.randomUUID().mostSignificantBits
        val uuid = UUID(seed.mostSignificantBits xor bits,seed.leastSignificantBits xor bits)
        actors[key] = id
        profiles[key] = uuid
        val custom = (look.profile as? ProfileSnapshot)?.bukkit as? com.destroystokyo.paper.profile.PlayerProfile
        val textures = custom?.properties?.map { TextureProperty(it.name,it.value,it.signature) }
            ?: PacketEvents.getAPI().playerManager.getUser(online)?.profile?.textureProperties.orEmpty()
        val info = WrapperPlayServerPlayerInfoUpdate.PlayerInfo(UserProfile(uuid," ",textures))
        info.isListed = false
        write(WrapperPlayServerPlayerInfoUpdate(WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER,info))
        if (oldest) write(WrapperPlayServerSpawnPlayer(id,uuid,pos,163f,0f,emptyList()))
        else write(WrapperPlayServerSpawnEntity(id,Optional.of(uuid),EntityTypes.PLAYER,pos,0f,163f,170f,0,Optional.empty()))
        write(WrapperPlayServerEntityHeadLook(id,170f))
        write(WrapperPlayServerEntityMetadata(id,listOf(EntityData(17,BYTE,127.toByte()))))
        val inv = player.inventory
        val gear = listOf<Triple<String,EquipmentSlot,org.bukkit.inventory.ItemStack?>>(Triple("head",EquipmentSlot.HELMET,inv.helmet),Triple("chest",EquipmentSlot.CHEST_PLATE,inv.chestplate),
            Triple("legs",EquipmentSlot.LEGGINGS,inv.leggings),Triple("feet",EquipmentSlot.BOOTS,inv.boots),
            Triple("mainhand",EquipmentSlot.MAIN_HAND,inv.itemInMainHand),Triple("offhand",EquipmentSlot.OFF_HAND,inv.itemInOffHand))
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

    override fun itemTooltip(snapshot: StackSnapshot) = listOf(snapshot.bukkit.displayName()) + snapshot.bukkit.lore().orEmpty()

    fun tooltip(lines: List<Component>, size: Double, pointer: Pointer): (() -> Unit)? {
        if (lines.isEmpty()) return null
        val text = lines.take(20).reduce { a,b -> a.append(Component.newline()).append(b) }
        return { tooltipText(text,pointer.x + 12,pointer.y - 10,size,220) }
    }

    override fun flush(full: Boolean) {
        if (full) for (key in previous.keys - visible) { previous.remove(key); remove(key) }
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
        frame.clear()
        if (!online) return
        if (clock != null) time(player.world.gameTime)
        write(WrapperPlayServerEntityMetadata(player.entityId,listOf(EntityData(5,BOOLEAN,!player.hasGravity()))))
        val creative = player.gameMode == org.bukkit.GameMode.CREATIVE
        write(WrapperPlayServerPlayerAbilities(creative,player.isFlying,player.allowFlight,creative,player.flySpeed/2,player.walkSpeed/2))
        val rain = player.playerWeather?.let { it == org.bukkit.WeatherType.DOWNFALL } ?: player.world.hasStorm()
        write(WrapperPlayServerChangeGameState(7,if (rain) 1f else 0f))
        write(WrapperPlayServerChangeGameState(8,if (rain && player.world.isThundering) 1f else 0f))
        actors.keys.toList().forEach(::remove)
        flush(false)
    }
}
