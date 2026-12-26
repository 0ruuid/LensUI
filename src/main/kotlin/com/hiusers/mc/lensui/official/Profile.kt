package com.hiusers.mc.lensui.official

import com.hiusers.mc.lensui.LensOptions
import org.bukkit.Statistic
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Player
import org.bukkit.inventory.meta.Damageable
import java.util.Locale
import kotlin.math.roundToInt

internal fun durability(maximum: Int, damage: Int): Pair<String,Int>? {
    if (maximum <= 0 || damage <= 0) return null
    val left = ((1.0 - damage.toDouble()/maximum)*100).roundToInt().coerceIn(1,100)
    return when {
        left < 25 -> "low"
        left < 60 -> "mid"
        else -> "good"
    } to left
}

/** Snapshot before the client-only hand mask. No UI operation writes to the real inventory. */
internal fun profile(player: Player, options: LensOptions) {
    fun number(value: Double) = String.format(Locale.ROOT,"%.1f",value).removeSuffix(".0")
    fun vital(key: String, current: Double, maximum: Double) {
        options.data(key,number(current)+"/"+number(maximum))
            .data(key+"Ratio",(current/maximum.coerceAtLeast(1.0)*100).roundToInt().coerceIn(0,100))
    }
    val oldAttributes = com.hiusers.mc.lensui.LensPlugin.serverTarget.flatPrograms
    fun attribute(name: String): Attribute = Attribute::class.java
        .getField(if (oldAttributes) "GENERIC_$name" else name).get(null) as Attribute
    vital("life",player.health,player.getAttribute(attribute("MAX_HEALTH"))?.value ?: 20.0)
    vital("food",player.foodLevel.toDouble(),20.0)
    vital("armor",player.getAttribute(attribute("ARMOR"))?.value ?: 0.0,20.0)
    val minutes = player.getStatistic(Statistic.PLAY_ONE_MINUTE)/1200
    val next = player.expToLevel
    options.data("level",player.level)
        .data("xp","${(player.exp*next).roundToInt()} / $next")
        .data("progress",(player.exp*100).roundToInt())
        .data("time","${minutes/60} 小时 ${minutes%60} 分")
        .data("step",number(player.getStatistic(Statistic.WALK_ONE_CM)/100000.0)+" km")
        .data("blades",player.getStatistic(Statistic.MOB_KILLS))
        .data("skull",player.getStatistic(Statistic.DEATHS))
    val inv = player.inventory
    // Older CraftInventoryPlayer implementations return null for empty armour slots.
    val equipment = listOf<org.bukkit.inventory.ItemStack?>(inv.helmet,inv.chestplate,inv.leggings,inv.boots,inv.itemInMainHand,inv.itemInOffHand)
    for ((index,item) in equipment.withIndex()) {
        if (item == null || item.type == org.bukkit.Material.AIR || item.amount <= 0) continue
        val key = "gear$index"
        options.data(key,item)
        val meta = item.itemMeta as? Damageable ?: continue
        if (meta.isUnbreakable) continue
        val maximum = if (!com.hiusers.mc.lensui.LensPlugin.serverTarget.inverseView && meta.hasMaxDamage()) meta.maxDamage else item.type.maxDurability.toInt()
        val (color,left) = durability(maximum,meta.damage) ?: continue
        options.data("$key-left",left).data("$key-$color",true)
    }
}
