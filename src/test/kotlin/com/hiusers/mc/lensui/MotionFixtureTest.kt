package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.*
import java.io.File
import kotlin.test.*
import kotlin.system.measureNanoTime

/** Exercise the large dataset in memory; this fixture must not become an installable screen. */
class MotionFixtureTest {
    companion object {
        private val screen by lazy {
            val model = TreeParser.parse(TreeParser.load(File("src/test/fixtures/screens/motion.json")))
            val rows = model.defaults.lists.getValue("lots")
            val lots = List(10_000) { i -> rows[i % rows.size] + ("id" to (i+1).toString().padStart(5,'0')) }
            model.copy(defaults=model.defaults.merge(Dataset.read(mapOf("lots" to lots))))
        }
    }

    private fun TreeState.settle() {
        repeat(12) { if (!advance()) return }
        fail("page $page did not settle")
    }
    private fun open() = TreeState(screen, clipItems = true).apply { settle() }
    private fun TreeState.layer(id: String) = layout.layers.single { it.node.id == id && !it.retired }
    private fun TreeState.row(id: String) = layout.layers.single { it.node.itemId == id && it.node.action == "select" }
    private fun TreeState.aim(x: Double, y: Double) {
        pointer.absolute(((x-240)/screen.localSensitivity).toFloat(), ((y-135)/screen.localSensitivity).toFloat())
    }
    private fun TreeState.press(id: String, wait: Boolean = true, fraction: Double = 0.5) {
        val box = layer(id).box
        aim(box.x + box.w*fraction, box.cy)
        markPresented()
        assertEquals(id, presentedControl()?.id)
        clickPresented { true }
        if (wait) settle()
    }

    @Test fun sortMovesTheSameProductsAndSelectionFollowsTheRow() = with(open()) {
        val order = listOf("bread","lamp","map","pick","apple","blade")
        fun products() = layout.layers.filter { it.node.action == "select" }.map { it.node.itemId }
        assertEquals(order, products())
        press(row("lamp").node.id)
        val origin = row("lamp").box
        press("shop-reverse", false)
        repeat(2) { advance() }
        val midway = row("lamp").box
        assertTrue(midway.y > origin.y)
        assertNull(layout.hit(midway.cx,midway.cy)?.node?.action)
        settle()
        assertTrue(row("lamp").box.y > midway.y)
        assertEquals(order.reversed(), products())
        assertEquals("lamp", bindings.selectedId)
        assertEquals("LANTERN", layer("shop-hero").node.src)
        press("shop-reverse")
        assertEquals(order, products())
        assertEquals(origin, row("lamp").box)
    }

    @Test fun nestedShelfChangesBothAxesAndCanReverseInFlight() = with(open()) {
        val small = layer("shop-goods").box
        press("shop-details", false)
        repeat(3) { advance() }
        val mid = layer("shop-goods").box
        assertTrue(mid.w > small.w && mid.h > small.h)
        assertTrue(layer("shop-shelf").box.w == mid.w)
        assertTrue(layout.layers.any { it.retired && it.node.id == "shop-inspect" })
        press("shop-details", false)
        assertEquals(mid, layer("shop-goods").box)
        settle()
        assertEquals(small, layer("shop-goods").box)
        press("shop-details")
        assertEquals(layer("shop-body").box, layer("shop-goods").box)
        assertNull(layout.node("shop-summary"))
        assertTrue(layout.layers.none { it.retired })
    }

    @Test fun skinShapeAndEquipmentChangeOnOnePreviewAndClearAllSlots() = with(open()) {
        press("shop-fit")
        fun figure() = layout.layers.single { it.node.type == Kind.PLAYER }
        fun look() = requireNotNull(figure().node.appearance)
        val key = figure().paintKey
        assertEquals("pack:pilot", look().skin)
        assertEquals("wide", look().model)
        press("wear-slim-switch")
        assertEquals("slim", look().model)
        press(row("guard").node.id)
        assertEquals("SHIELD", look().equipment["offhand"])
        assertEquals("IRON_CHESTPLATE", look().equipment["chest"])
        press("wear-custom")
        assertNull(look().skin)
        assertNull(look().model)
        assertFalse(layer("wear-slim-switch").node.enabled)
        assertEquals("IRON_SWORD", look().equipment["mainhand"])
        press(row("scout").node.id)
        assertEquals("AIR", look().equipment["head"])
        assertEquals("BOW", look().equipment["mainhand"])
        press("wear-custom")
        assertEquals("slim", look().model)
        assertEquals(key, figure().paintKey)
        press(row("plain").node.id)
        assertFalse(look().inherit)
        assertEquals(gearKeys.associateWith { "AIR" }, look().equipment)
    }

    @Test fun controlsDriveMeterAndSurviveThreeBackStepsAndReset() = with(open()) {
        press(row("apple").node.id)
        press("shop-fit")
        press(row("scout").node.id)
        press("wear-pack")
        assertEquals(65,layer("pack-fill").node.value)
        for ((fraction, value) in listOf(.001 to 0, .799 to 80, .999 to 100)) {
            press("pack-weight", fraction=fraction)
            assertEquals(value,layer("pack-fill").node.value)
        }
        val meter = layer("pack-fill").box
        assertNull(layout.hit(meter.cx,meter.cy))
        press("pack-extras")
        press("pack-tools")
        assertNull(layout.node("pack-food"))
        assertNull(layout.node("pack-pick"))
        assertEquals(layer("pack-group").box,layer("pack-bag").box)
        press("pack-warehouse")
        assertEquals(listOf("market","fitting","packing"),history)
        assertTrue(layer("store-header-depth").node.text.endsWith("3"))
        press("store-links-back")
        assertEquals("packing",page)
        assertEquals(100,layer("pack-fill").node.value)
        assertEquals("false",values["pack-extras"])
        press("pack-links-back")
        assertEquals("scout",bindings.selectedId)
        press("wear-links-back")
        assertEquals("apple",bindings.selectedId)
        assertFalse(canGoBack)
        press("shop-fit")
        press("wear-pack")
        press("pack-links-home")
        assertEquals("market",page)
        assertFalse(canGoBack)
    }

    @Test fun warehouseScrollSelectionAndFilteringUseRealTenThousandRows() = with(open()) {
        press("shop-stockroom")
        assertEquals("共 10000 批",layer("store-count").node.text)
        press("store-next")
        assertEquals(23,offset("store-bins"))
        press("store-prev")
        assertEquals(0,offset("store-bins"))
        val track = layout.scrollbars.getValue("store-bins").track
        aim(track.cx,track.y+track.h-1.0)
        click()
        settle()
        assertEquals(layout.limits.getValue("store-bins"),offset("store-bins"))
        press(row("10000").node.id)
        val end = offset("store-bins")
        press("store-query")
        change("00003")
        assertEquals("共 1 批",layer("store-count").node.text)
        assertEquals(0,offset("store-bins"))
        change("99999")
        assertNotNull(layout.node("store-none"))
        assertNull(layout.node("store-sample"))
        finish(false)
        assertEquals(end,offset("store-bins"))
        assertEquals("10000",bindings.selectedId)
        press("store-query")
        change("00003")
        finish(true)
        assertEquals("DIAMOND",layer("store-sample").node.src)
        press("store-clear")
        assertEquals("共 10000 批",layer("store-count").node.text)
        assertEquals(0,offset("store-bins"))
    }

    @Test fun scrollCostStaysBoundedAcrossTheEntireDataset() = with(open()) {
        press("shop-stockroom")
        val id = "store-bins"
        val list = layer(id).node
        val rows = bindings.rows(list)
        assertEquals(10_000,rows.size)
        val limit = layout.limits.getValue(id)
        // Smooth scroll keys follow the row across viewport boundaries. Only live
        // groups are retained; accumulating every key ever seen counts data IDs.
        val template = requireNotNull(list.repeat).template.walk()
        val capacity = 8 * template.size
        var peak = 0
        fun keys(offset: Int) = Layout(screen,page,10,mapOf(id to offset),bindings=bindings)
            .layers.filter { it.node.itemId != null }.associate { it.node.id to it.paintKey }
        val before = keys(0)
        val after = keys(23)
        val shared = before.keys.intersect(after.keys)
        assertTrue(shared.isNotEmpty())
        shared.forEach { assertEquals(before[it],after[it]) }
        val samples = LongArray(500)
        repeat(samples.size + 50) { i ->
            val offset = (i * 7919) % limit
            lateinit var result: Layout
            val elapsed = measureNanoTime {
                result = Layout(screen,page,10,mapOf(id to offset),bindings=bindings)
            }
            if (i >= 50) samples[i - 50] = elapsed
            assertSame(rows, bindings.rows(list))
            val visible = result.layers.filter { it.node.itemId != null }
            assertTrue(visible.size <= 8 * 4)
            assertTrue(visible.any { it.node.itemId == rows[offset/23]["id"] } || offset%23 >= 21)
            val keys = visible.map { it.paintKey }.toSet()
            assertEquals(visible.size,keys.size)
            peak = maxOf(peak,keys.size)
        }
        assertTrue(peak in 1..capacity)
        samples.sort()
        println("10k virtual list: 500 layouts, median=${samples[250]/1000}us p95=${samples[474]/1000}us, $peak peak live row keys")
        val idle = layoutCount
        repeat(100) { assertFalse(advance()) }
        assertEquals(idle,layoutCount)
    }

    @Test fun instantScrollReusesViewportKeysAcrossTheEntireDataset() {
        val source = File("src/test/fixtures/screens/motion.json").readText()
        val instant = TreeParser.parse(TreeParser.load(source.replace("""smoothTicks":3""", """smoothTicks":0""")))
            .copy(defaults=screen.defaults)
        val bindings = Bindings(instant)
        val id = "store-bins"
        assertFalse(id in instant.movingLists)
        val limit = Layout(instant,"warehouse",10,emptyMap(),bindings=bindings).limits.getValue(id)
        val keys = mutableSetOf<String>()
        repeat(500) { i ->
            val frame = Layout(instant,"warehouse",10,mapOf(id to i * 7919 % limit),bindings=bindings)
            frame.layers.filter { it.node.itemId != null }.forEach { keys += it.paintKey }
        }
        assertTrue(keys.size in 1..8 * 4)
    }

    @Test fun sortSwitchRequiresAnActualLocalCheckboxAndSortKey() {
        val source = File("src/test/fixtures/screens/motion.json").readText()
        val token = "${'$'}{field.shop-reverse}"
        for (invalid in listOf(source.replace(token,"${'$'}{field.shop-fit}"),source.replace(token,"${'$'}{field.pack-tools}"),
            source.replace("\"sort\":\"price\",",""))) {
            assertFailsWith<IllegalArgumentException> { TreeParser.parse(TreeParser.load(invalid)) }
        }
        val inverse = TreeState(TreeParser.parse(TreeParser.load(source.replace(token,"!$token"))))
        assertEquals("blade",inverse.layout.layers.first { it.node.itemId != null }.node.itemId)
    }
}
