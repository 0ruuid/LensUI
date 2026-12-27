package com.hiusers.mc.lensui.core

internal sealed interface Effect {
    data object Close : Effect
    data class Edit(val value: String) : Effect
    data class Retry(val id: String) : Effect
    data class Overlay(val action: String, val source: String) : Effect
    data class Script(val name: String) : Effect
    data class Emit(val page: String, val source: String, val name: String, val values: Map<String,String>, val itemId: String?) : Effect
}

internal interface ScreenView {
    val pointer: Pointer
    fun scroll(by: Int)
    fun click(): Effect?
    fun change(value: String)
    fun finish(apply: Boolean)
    fun tick(age: Int, editing: Boolean): Boolean
    fun render(changed: Boolean, editing: Boolean)
}
