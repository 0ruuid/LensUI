package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.core.*
import org.bukkit.entity.Player
import java.util.concurrent.ArrayBlockingQueue

/** No platform packet or mutable network buffer crosses the game-thread boundary. */
internal sealed interface Signal {
    data class Look(val yaw: Float, val pitch: Float) : Signal
    data class Slot(val slot: Int) : Signal
    data class SlotSync(val slot: Int) : Signal
    data class Use(val look: Look?) : Signal
    data class Keys(val shift: Boolean, val jump: Boolean) : Signal
    data class Rename(val name: String) : Signal
    data class Window(val id: Int, val apply: Boolean) : Signal
    data class Ack(val sequence: Int) : Signal
    data object Click : Signal
    data object Release : Signal
    data object Drop : Signal
    data object Exit : Signal
    data object Repair : Signal
}

internal class TimedSignal(val signal: Signal, val received: Long = System.nanoTime())

internal abstract class InputPort(protected val player: Player, protected val config: TreeScreen) {
    abstract val stage: Stage
    protected val local get() = stage.local
    protected val anchor get() = stage.anchor
    protected val id = player.uniqueId
    @Volatile protected var closed = false
    @Volatile var serverRelocated = false
        protected set
    @Volatile var window = -1
    @Volatile var overflow = false
        private set
    val input = ArrayBlockingQueue<TimedSignal>(128)
    var lastSlot = player.inventory.heldItemSlot
    lateinit var pageId: String
    var overlayCanvas: Boolean? = null
    protected val canvas get() = overlayCanvas ?: config.repeaters.getValue(pageId).any { it.type == Kind.CANVAS }
    protected fun offer(signal: Signal) { if (!closed && !input.offer(TimedSignal(signal))) overflow = true }
    protected fun acknowledge(sequence: Int) { if (sequence > 0) offer(Signal.Ack(sequence)) }
    abstract fun attach()
    abstract fun detach()
    abstract fun acknowledgeBlock(sequence: Int)
    abstract fun maskHands()
    abstract fun maskOffhand()
    abstract fun restoreHands()
    abstract fun updateArm(hidden: Boolean)
    abstract fun beginEditor(value: String)
    abstract fun endEditor(window: Int, apply: Boolean, pointer: Pointer)
    abstract fun closeEditor(window: Int)
    abstract fun rotate(edge: EdgeCorrection, pointer: Pointer)
    abstract fun restoreRotation()
    open fun resetLook(reset: Boolean) {}
    open fun changeSlot() {}
}
