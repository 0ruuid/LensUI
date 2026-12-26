package com.hiusers.mc.lensui.core

/** A private rendering snapshot. Only its label can enter text, searches or scripts. */
internal interface Visual { val label: String }
internal class VisualRow(val visuals: Map<String,Visual>) : LinkedHashMap<String,String>()
internal fun Row.visuals(): Map<String,Visual> = (this as? VisualRow)?.visuals.orEmpty()
internal data class Appearance(
    val skin: String?, val model: String?, val inherit: Boolean,
    val equipment: Map<String,String>, val profile: Visual? = null,
    val stacks: Map<String,Visual> = emptyMap()
)
internal val gearKeys = setOf("head", "chest", "legs", "feet", "mainhand", "offhand")
internal val skinName = Regex("[a-zA-Z0-9_]{1,16}")
internal val skinUuid = Regex("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")
internal val packSkin = Regex("pack:[a-z][a-z0-9_-]{0,47}")
internal val materialName = Regex("[A-Z][A-Z0-9_]{0,79}")
