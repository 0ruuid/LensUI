package com.hiusers.mc.lensui.platform

/** Wire indices always use the server ABI. Only choose effects supported on both ends. */
internal class PacketLayout(server: MinecraftTarget, viewer: MinecraftTarget?) {
    val spawnPlayer = server.protocol == 763
    val translation = if (spawnPlayer) 10 else 11
    val content = translation + 12
    val skinLayers = if (server.mannequin) 16 else 17
    val mannequin = server.mannequin && viewer?.mannequin != false
    val itemComponents = server.protocol >= 766
    val scale = itemComponents && viewer?.inverseView != true
    // Crafter (1.20.3) and jukebox (26.4) were inserted before the anvil.
    val anvil = when {
        server.protocol < 765 -> 7
        server == MinecraftTarget.V264 -> 9
        else -> 8
    }
    val input = !server.flatPrograms
    val useAngles = server.protocol >= 767 && viewer != null && viewer.protocol >= 767
    val panModel = input && viewer != null && !viewer.flatPrograms
    val useEffects = !server.legacyClock
    val relativeRotation = server.protocol >= 773 && viewer != null && viewer.protocol >= 773
}
