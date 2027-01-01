package com.hiusers.mc.lensui

import java.util.UUID

enum class LensState { CREATED, OPENING, ACTIVE, EDITING, CLOSING, CLOSED }
enum class LensCloseReason { USER, API, TIMEOUT, INVALIDATED, DISCONNECT, RELOAD, DISABLE, ERROR }
enum class LensLoadState { LOADING, READY, FAILED }

/** Player-owner-thread handle (entity scheduler on Folia). Collection getters return detached snapshots, never mutable session internals. */
interface LensSession : LensData, LensNavigation {
    val data: LensData get() = this
    val navigation: LensNavigation get() = this
    val overlays: LensOverlays
    fun showModal(id: String) = overlays.show(LensOverlayKind.MODAL, id, LensOverlayOptions())
    fun showModal(id: String, builder: LensOverlayBuilder): LensOverlay =
        overlays.show(LensOverlayKind.MODAL, id, LensOverlayOptions().apply { with(builder) { configure() } })
    fun showPopover(id: String) = overlays.show(LensOverlayKind.POPOVER, id, LensOverlayOptions())
    fun showPopover(id: String, builder: LensOverlayBuilder): LensOverlay =
        overlays.show(LensOverlayKind.POPOVER, id, LensOverlayOptions().apply { with(builder) { configure() } })

    val events: LensEvents
    val sources: LensSources
    val components: LensComponents
    val scope: LensScope
    val pageScope: LensScope
    val sessionId: UUID
    val screenId: String
    val isOpen: Boolean
    val state: LensState
    val closeReason: LensCloseReason?
    val pageId: String
    val history: List<String>
    val canGoBack: Boolean
    val values: Map<String, String>
    val selectedId: String?
    fun sourceState(id: String): LensLoadState?
    fun retry(id: String): Boolean
    fun reloadSource(id: String): Boolean
    /** State belongs to the current page tree or top overlay, never to another viewer. */
    fun uiState(key: String): String?
    fun setUiState(key: String, value: String): Boolean
    /** Explicit business feedback; emitting an intent alone does not imply success. */
    fun feedback(success: Boolean)
    fun refresh()
    fun refresh(key: String)
    fun close()
}
