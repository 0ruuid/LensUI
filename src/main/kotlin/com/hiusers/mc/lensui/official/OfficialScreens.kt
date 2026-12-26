package com.hiusers.mc.lensui.official

import com.hiusers.mc.lensui.LensOptions
import com.hiusers.mc.lensui.LensSession
import com.hiusers.mc.lensui.core.Dataset
import com.hiusers.mc.lensui.assets.Art
import com.hiusers.mc.lensui.core.TreeScreen
import com.hiusers.mc.lensui.runtime.ScreenSession
import org.bukkit.entity.Player

internal class Offers(data: Dataset) {
    private val sets = listOf("offers","second","third").map { data.lists.getValue(it) }
    private var index = 0
    fun find(id: String?) = sets[index].firstOrNull { it["id"] == id }
    fun reroll(): Map<String,Any>? {
        if (index >= sets.lastIndex) return null
        index++
        return mapOf("offers" to sets[index],"remaining" to sets.lastIndex-index,"round" to index+1)
    }
}

internal object OfficialScreens {
    fun defaults(id: String, data: Dataset, viewer: Player, options: LensOptions, canJump: Boolean) {
        if (id=="skills:main" && data.fields["preset"]=="skills") options.data("canJump",canJump)
        if (id=="profile:main" && data.fields["preset"]=="profile") profile(viewer,options)
    }

    private fun dismiss(session: LensSession) {
        if (session is ScreenSession) session.dismiss() else session.close()
    }

    fun command(id: String, screen: TreeScreen, art: Art, viewer: Player, options: LensOptions) {
        val data = screen.defaults
        if (id != data.fields["preset"]+":main") return
        when (id) {
            "augments:main" -> {
                val draft = Offers(data)
                options.on("choose") { event ->
                    val offer = draft.find(event.itemId) ?: return@on
                    viewer.sendMessage("LensUI · 演示选择：${offer["name"]}（未改变属性或装备）")
                    dismiss(event.session)
                }
                options.on("roll") { event -> draft.reroll()?.let { event.session.update(it) } }
                options.on("skip") { dismiss(it.session) }
            }
            "skills:main" -> {
                val face = screen.nodes.find { it.id == "line0" }?.font
                val demo = SkillDemo(data) { art.advance(face,it) }
                options.on("inspect") { e -> e.itemId?.let { e.session.update(demo.inspect(it)) } }
                options.on("dismiss") { e -> e.session.update(demo.inspect("")) }
                options.on("apply") { e -> e.session.update(demo.apply()) }
            }
        }
    }
}
