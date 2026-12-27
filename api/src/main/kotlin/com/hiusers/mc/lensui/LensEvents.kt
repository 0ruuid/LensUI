package com.hiusers.mc.lensui

import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.HandlerList
import org.bukkit.event.player.PlayerEvent
import java.util.function.Consumer

enum class LensPhase { BEFORE, AFTER }
enum class LensEventType {
    OPEN, CLOSE, INVALIDATE, ERROR, NAVIGATE, PAGE_ENTER, PAGE_LEAVE,
    CLICK, DOUBLE_CLICK, HOVER_ENTER, HOVER_LEAVE, FOCUS, BLUR, VALUE_CHANGE, SELECTION_CHANGE,
    INPUT_START, INPUT_CHANGE, INPUT_SUBMIT, INPUT_CANCEL, SCROLL, SCROLL_START, SCROLL_END,
    REACH_START, REACH_END, DRAG_START, DRAG, DRAG_END, SOURCE_LOADING, SOURCE_LOADED,
    SOURCE_FAILED, SOURCE_CANCELLED, PAGE_APPENDED, ROWS_CHANGED, ACTION, ACTION_FAILED,
    OVERLAY_OPEN, OVERLAY_CLOSE, OVERLAY_RESULT
}
enum class LensButton { LEFT, RIGHT, WHEEL, JUMP }
data class LensPointer(val x: Double, val y: Double, val button: LensButton?)

/** The same envelope is used by local listeners and the optional Bukkit bridge. */
class LensEvent internal constructor(
    viewer: Player, val session: LensSession, val type: LensEventType, val phase: LensPhase,
    val pageId: String, val componentId: String?, val action: String?, val rowId: String?,
    val row: Map<String, String>, val values: Map<String, String>, val pointer: LensPointer,
    val oldValue: String?, val newValue: String?, val sourceId: String?,
    val reason: LensCloseReason?, val cancellable: Boolean,
    val overlayId: String? = null, val overlayInstanceId: Long? = null, val overlayResult: LensOverlayResult? = null
) : PlayerEvent(viewer), Cancellable {
    val screenId get() = session.screenId
    private var veto = false
    fun cancel() = setCancelled(true)
    override fun isCancelled() = veto
    override fun setCancelled(cancel: Boolean) { if (cancellable) veto = cancel }
    override fun getHandlers() = HANDLERS
    companion object {
        private val HANDLERS = HandlerList()
        @JvmStatic fun getHandlerList() = HANDLERS
    }
}

fun interface LensSubscription : AutoCloseable { override fun close() }
fun interface LensEvents {
    fun listen(type: LensEventType, phase: LensPhase, listener: Consumer<LensEvent>): LensSubscription
}
internal data class Hook(val type: LensEventType, val phase: LensPhase, val listener: Consumer<LensEvent>)
