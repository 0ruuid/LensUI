package com.hiusers.mc.lensui

import java.util.function.Consumer

enum class LensOverlayKind { MODAL, POPOVER }
enum class LensPlacement { BOTTOM_START, BOTTOM_END, TOP_START, TOP_END, LEFT, RIGHT }
enum class LensOverlayReason { RESOLVED, DISMISSED, OUTSIDE, BACK, ANCHOR_LOST, SOURCE_CHANGED, NAVIGATION, SESSION_CLOSED, BUDGET }

/** Extension SAM: Kotlin gets a receiver DSL, Java sees a single options argument. */
fun interface LensOverlayBuilder {
    fun LensOverlayOptions.configure()
}

class LensOverlayOptions {
    internal val fields = linkedMapOf<String, Any>()
    internal var target: String? = null
    internal var position: LensPlacement? = null
    internal var dx: Int? = null
    internal var dy: Int? = null

    fun data(key: String, value: Any) = apply { fields[key] = value }
    fun anchor(component: String) = apply { require(component.isNotBlank()); target = component }
    fun placement(value: LensPlacement) = apply { position = value }
    fun offset(x: Int, y: Int) = apply {
        require(x in -480..480 && y in -270..270)
        dx = x
        dy = y
    }
}

class LensOverlayResult internal constructor(
    val id: String, val instanceId: Long, val reason: LensOverlayReason, val value: String?,
    val values: Map<String, String>, val rowId: String?
) {
    val confirmed get() = reason == LensOverlayReason.RESOLVED && value == "confirm"
    @JvmName("intValue") fun int(key: String) = values[key]?.toIntOrNull()
}

/** Session-local handle. Mutations and callbacks run on the player owner thread. */
interface LensOverlay {
    val id: String
    val instanceId: Long
    val kind: LensOverlayKind
    val isOpen: Boolean
    val scope: LensScope
    val values: Map<String, String>
    fun update(key: String, value: Any): Boolean = update(mapOf(key to value))
    fun update(values: Map<String, *>): Boolean
    fun onResult(listener: Consumer<LensOverlayResult>): LensOverlay
    fun resolve(value: String): Boolean
    fun close(): Boolean
}

interface LensOverlays {
    val depth: Int
    fun top(): LensOverlay?
    fun closeTop(): Boolean
    fun closeAll()
    fun show(kind: LensOverlayKind, id: String, options: LensOverlayOptions): LensOverlay
}
