package com.hiusers.mc.lensui

import java.util.UUID
import java.util.concurrent.CompletionStage
import java.util.function.Function

enum class LensPageDirection { INITIAL, NEXT, PREVIOUS, REFRESH, SEEK }
enum class LensPageState { IDLE, INITIAL_LOADING, READY, EMPTY, REFRESHING, APPENDING, PREPENDING, FAILED }
enum class LensPaging { CURSOR, OFFSET }
data class LensSort(val field: String, val descending: Boolean)
fun interface LensCancellation { fun isCancelled(): Boolean }
class LensPageRequest internal constructor(
    val viewerId: UUID, val sessionId: UUID, val sourceId: String,
    val cursor: String?, val offset: Long, val limit: Int,
    val search: String, val sort: LensSort?, val filters: Map<String, String>,
    val direction: LensPageDirection, val revision: Long, val requestId: Long,
    val cancellation: LensCancellation
)

/** Cursors are opaque; null means the respective boundary. Rows require unique stable IDs. */
class LensPage @JvmOverloads constructor(
    val rows: List<Map<String, *>>, val nextCursor: String? = null, val previousCursor: String? = null,
    val total: Long? = null, val version: Long? = null
)

data class LensPageStatus(
    val state: LensPageState, val loadedCount: Int, val totalCount: Long?,
    val hasNext: Boolean, val hasPrevious: Boolean, val error: String?, val revision: Long,
    val offset: Long
)

data class LensPagePolicy @JvmOverloads constructor(
    val pageSize: Int = 32, val prefetch: Int = 8, val debounceMillis: Long = 250,
    val timeoutMillis: Long = 8000, val cachePages: Int = 5, val mode: LensPaging = LensPaging.CURSOR,
    val cacheBytes: Long = 2_097_152
) {
    init {
        require(pageSize in 1..256 && prefetch in 0..256 && debounceMillis in 0..5000)
        require(timeoutMillis in 50..120000 && cachePages in 2..32 && cacheBytes in 4096..16777216)
    }
}

internal class PageProvider(val policy: LensPagePolicy?,
    val load: Function<LensPageRequest, out CompletionStage<LensPage>>)

interface LensSource {
    val status: LensPageStatus?
    fun refresh(): Boolean
    fun retry(): Boolean
    fun next(): Boolean
    fun previous(): Boolean
    fun seek(offset: Long): Boolean
    fun cancel()
}
fun interface LensSources { operator fun get(id: String): LensSource }
