package com.hiusers.mc.lensui.authoring

import com.google.gson.GsonBuilder
import com.hiusers.mc.lensui.LensViewport
import com.hiusers.mc.lensui.core.*
import java.io.File

/** Inspect the actual hit map, not the browser's approximation of a TextDisplay. */
internal class VisualAudit {
    private data class Finding(val code: String, val scene: String, val node: String,
                               val message: String, val other: String?)
    private val entries = linkedSetOf<Finding>()
    private val scenes = linkedSetOf<String>()
    val warnings get() = entries.map { f ->
        f.scene + " / " + f.node + (f.other?.let { " ↔ $it" } ?: "") + "：" + f.message
    }
    fun clear() { entries.clear(); scenes.clear() }

    fun report(code: String, scene: String, id: String, message: String, other: String? = null) {
        entries.add(Finding(code,scene,id,message,other))
    }

    fun inspect(view: Layout, scene: String) {
        scenes += scene
        val controls = view.layers.filter { !it.passive && !it.retired &&
            (it.node.type.control && it.node.meter == null || it.node.action != null) }
        val scroll = view.layers.filter { it.node.type == Kind.SCROLL || it.node.type == Kind.CANVAS }
            .mapTo(hashSetOf()) { it.node.id }
        for (p in view.layers) {
            if (!p.whole && p.parents.none(scroll::contains) && !p.bleed)
                report("bounds",scene,p.node.id,"部分超出裁剪区域")
        }
        for ((i,a) in controls.withIndex()) {
            val box = a.box
            for (j in i+1 until controls.size) {
                val b = controls[j]
                if (a.node.id in b.parents || b.node.id in a.parents) continue
                if (box.overlaps(b.box)) report("overlap",scene,a.node.id,"点击区重叠",b.node.id)
            }
            if (!a.node.enabled || a.parents.any(scroll::contains) && !a.whole) continue
            val probes = listOf(.1,.5,.9)
            val reachable = probes.any { dx -> probes.any { dy ->
                val x = box.x+box.w*dx
                val y = box.y+box.h*dy
                x in 0.0..479.999 && y in 0.0..269.999 &&
                    view.scrollbars.values.none { it.track.contains(x,y) } &&
                    view.hit(x,y,true)?.node?.id == a.node.id
            } }
            if (!reachable) report("occluded",scene,a.node.id,"九个采样点均无法命中")
        }
        // A decorative opaque panel can hide a button without intercepting its clicks.
        for (control in controls) {
            val start = view.layers.indexOf(control)
            val cover = view.layers.drop(start+1).firstOrNull { top ->
                val a = control.box
                val b = top.box
                top.alpha >= 1.0 && top.node.type.container && top.node.action == null &&
                    !top.node.blockInput && control.node.id !in top.parents &&
                    (top.node.background != null || top.node.type == Kind.PANEL) &&
                    b.x <= a.x && b.y <= a.y && b.x+b.w >= a.x+a.w && b.y+b.h >= a.y+a.h
            }
            if (cover != null) report("covered",scene,control.node.id,"控件被不透明面板覆盖",cover.node.id)
        }
    }

    fun write(output: File, screen: TreeScreen) {
        val samples = listOf(LensViewport(1280,960,2),LensViewport(1280,720,3),
            LensViewport(1920,1080,3),LensViewport(2560,1080,3),LensViewport(3840,2160,4))
        val data = mapOf("format" to "lensui/audit-v1","scenes" to scenes,
            "viewports" to samples.map { v -> mapOf("width" to v.width,"height" to v.height,
                "guiScale" to v.guiScale,"layout" to screen.forViewport(v).layoutId) },
            "warnings" to entries.size,"findings" to entries)
        output.resolveSibling(output.nameWithoutExtension+".audit.json")
            .writeText(GsonBuilder().setPrettyPrinting().create().toJson(data)+"\n")
    }
}
