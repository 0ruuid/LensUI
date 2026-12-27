package com.hiusers.mc.lensui

import java.util.UUID
import java.util.concurrent.CompletionStage
import java.util.function.Function

enum class LensActionPolicy { IGNORE, LATEST, QUEUE, PARALLEL }

/** Lock keys are private to one viewer session. ROW groups by page and stable row ID. */
enum class LensLockScope { SESSION, PAGE, COMPONENT, ROW, ACTION, CUSTOM }

class LensActionOptions @JvmOverloads constructor(
    val policy: LensActionPolicy = LensActionPolicy.IGNORE,
    val scope: LensLockScope = LensLockScope.ACTION,
    val timeoutMillis: Long = 15000,
    val key: Function<LensIntent, String>? = null
) {
    init {
        require(timeoutMillis in 50..300000) { "Action timeout must be 50..300000 ms" }
        require((scope == LensLockScope.CUSTOM) == (key != null)) { "Only CUSTOM requires a key function" }
    }
}

/** Detached intent. Validate rowId, permissions, price and idempotency in the service. */
class LensIntent internal constructor(
    val playerId: UUID, val sessionId: UUID, val pageId: String, val action: String,
    val rowId: String?, val row: Map<String, String>, val values: Map<String, String>,
    val componentId: String = "", val overlayInstanceId: Long? = null
)
internal class AsyncHandler(val options: LensActionOptions,
    val work: Function<LensIntent, out CompletionStage<out Map<String, *>>>)
