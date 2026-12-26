package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.TreeParser
import java.io.File
import java.util.concurrent.CompletableFuture

/** Use the exact sample delivered with the design skill, not a test-only copy. */
internal object AuctionFixture {
    val fixture by lazy { File(".agents/skills/lensui-design/assets/auction.json").readText() }

    fun screen(text: String = fixture) = TreeParser.parse(TreeParser.load(text))

    fun data(offset: Long, limit: Int, size: Int = 100_000): LensPage {
        val end = minOf(size.toLong(), offset + limit)
        val rows = (offset until end).map {
            mapOf("id" to "g$it", "name" to "g$it", "price" to it, "stock" to 30,
                "version" to 1, "icon" to "IRON_INGOT")
        }
        return LensPage(rows, if (end < size) "$end" else null,
            if (offset > 0) "${maxOf(0, offset - limit)}" else null, size.toLong(), 1)
    }

    fun provider(load: (LensPageRequest) -> LensPage) =
        PageProvider(null) { CompletableFuture.completedFuture(load(it)) }
}
