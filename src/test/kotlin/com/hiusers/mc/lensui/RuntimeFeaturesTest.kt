package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.assets.Art
import com.hiusers.mc.lensui.core.*
import java.io.File
import java.util.concurrent.*
import kotlin.test.*

class RuntimeFeaturesTest {
    private val source = File("src/test/fixtures/screens/wardrobe.json").readText()
    private fun model() = TreeParser.parse(TreeParser.load(source))
    private fun TreeState.find(id: String) = layout.layers.single { it.node.id == id }.node
    private class Token(override val label: String): Visual
    private fun data(vararg fields: Pair<String,Any>) = Dataset.read(mapOf(*fields)) { it as? Token }

    @Test fun richValuesStayOutOfScriptsAndSurviveNavigation() {
        val s = TreeState(model())
        val icon = Token("PAPER"); val profile = Token("Pilot")
        fun row(asset: Token) = listOf(mapOf("id" to "badge", "name" to "Badge", "icon" to asset))
        s.refresh(data("gear" to row(icon),"pilot" to profile,"hand" to icon,"badge" to icon))
        val look = s.find("figure").appearance!!
        assertSame(profile,look.profile); assertSame(icon,look.stacks["mainhand"])
        assertSame(icon,s.find("medal").visual)
        val template = s.layout.layers.first { it.node.action == "select" }
        assertSame(icon,s.layout.layers.single { it.node.type == Kind.ITEM && it.node.itemId == "badge" }.node.visual)
        s.pointer.absolute(((template.box.cx-240)/10).toFloat(),((template.box.cy-135)/10).toFloat()); s.click()
        assertEquals("badge",s.bindings.selectedId)
        val variables = s.bindings.variables(null,"click")
        assertEquals("PAPER",variables["selected_icon"]); assertTrue(variables.values.all { it is String })
        s.switchTo("detail"); assertSame(icon,s.find("hero").visual)
        s.refresh(data("points" to 17)); assertSame(icon,s.find("hero").visual)
        s.refresh(data("gear" to row(Token("PAPER")),"badge" to "PAPER"))
        assertFalse(s.layout.layers.any { it.node.id == "hero" })
        s.navigate("back"); assertNull(s.bindings.selectedId); assertNull(s.find("medal").visual)
        assertFails { data("list" to listOf(mapOf("id" to icon))) }
    }

    @Test fun stackLimitsReplaceResetAndEditGuards() {
        val s = TreeState(TreeParser.parse(TreeParser.load(File("src/test/fixtures/screens/hub.json"))))
        assertFalse(s.navigate("back")); assertFalse(s.switchTo("home"))
        s.switchTo("shop"); s.values["search"]="apple"; s.values["quantity"]="3"
        s.switchTo("news"); assertTrue(s.navigate("replace","guide")); assertEquals(listOf("home","shop"),s.history)
        assertTrue(s.navigate("back")); assertEquals("shop",s.page); assertEquals("3",s.values["quantity"])
        assertEquals("apple",s.values["search"]); assertEquals("1",s.bindings.expand("\${session.depth}"))
        val box=s.layout.layers.single { it.node.id=="search" }.box
        s.pointer.absolute(((box.cx-240)/10).toFloat(),((box.cy-135)/10).toFloat()); assertIs<Effect.Edit>(s.click())
        assertFalse(s.navigate("back")); s.finish(false)
        repeat(40) { s.switchTo(if(it%2==0) "home" else "guide") }; assertEquals(32,s.history.size)
        s.navigate("reset","home"); assertFalse(s.canGoBack); assertEquals("false",s.bindings.expand("\${session.canBack}"))
    }

    @Test fun retryAndFixedActionsUseLiveState() {
        val test = source.replace("kether:recover","retry:rank").replace("kether:up","back")
        val s=TreeState(TreeParser.parse(TreeParser.load(test)))
        s.bindings.status["load.rank.failed"]="true"; s.refresh()
        fun click(id: String): Effect? {
            val b=s.layout.layers.single { it.node.id==id }.box
            s.pointer.absolute(((b.cx-240)/10).toFloat(),((b.cy-135)/10).toFloat()); return s.click()
        }
        assertEquals(Effect.Retry("rank"),click("retry"))
        s.switchTo("detail"); assertTrue(s.find("go-back").enabled); click("go-back")
        assertEquals("outfit",s.page); assertFalse(s.canGoBack)
        s.switchTo("detail"); click("home"); assertEquals("outfit",s.page); assertFalse(s.canGoBack)
    }

    @Test fun skinAndSlotValidation() {
        val art=Art(File("src/test/fixtures/art"))
        fun checkSkin(input: String) = art.validate(TreeParser.parse(TreeParser.load(input)))
        checkSkin(source.replace("\${pilot}","pack:pilot"))
        for ((old,bad) in listOf("\${pilot}" to "pack:missing", "\${pilot}" to "https://bad.invalid/skin.png",
            "mainhand" to "saddle", "reset:outfit" to "replace:missing", "\${coat}" to "iron")) {
            assertContains(source,old); assertFails { checkSkin(source.replace(old,bad)) }
        }
    }

    @Test fun failuresRetriesReplacementAndTimeoutAreIsolated() {
        val tasks = ArrayDeque<Runnable>(); var now = 0L; var attempt = 0
        val status = mutableMapOf<String,String>(); val results = mutableListOf<String>()
        val spec = SourceSpec(50) {
            when (++attempt) {
                1 -> error("private diagnostic")
                2 -> mapOf("rows" to listOf("not a row"))
                else -> mapOf("text" to "result$attempt")
            }
        }
        val jobs = SourceJobs(mapOf("d" to spec), { tasks.addLast(it) }, status,
            { it?.fields?.get("text")?.let(results::add) }, { Dataset.read(it) }, { _,_ -> }, { now })
        val events = mutableListOf<LensEventType>()
        jobs.changed = { _, type -> events += type }
        jobs.start(); assertFalse(jobs.load("d",true)); assertEquals("true",status["load.d.loading"])
        tasks.removeFirst().run(); jobs.tick(); assertEquals("failed",status["load.d.error"])
        assertTrue(jobs.load("d",true)); tasks.removeFirst().run(); jobs.tick(); assertEquals("invalid",status["load.d.error"])
        assertTrue(jobs.load("d",true)); now += 51_000_000; jobs.tick(); assertEquals("timeout",status["load.d.error"])
        tasks.removeFirst().run(); assertEquals(2,attempt)
        assertTrue(jobs.load("d",true)); tasks.removeFirst().run(); assertTrue(jobs.load("d",false))
        assertEquals(listOf(LensEventType.SOURCE_CANCELLED,LensEventType.SOURCE_LOADING),events.takeLast(2))
        jobs.tick(); assertTrue(results.isEmpty()); tasks.removeFirst().run(); jobs.tick()
        assertEquals(listOf("result4"),results); assertEquals(LensLoadState.READY,jobs.state("d"))
        assertFalse(jobs.load("d",true)); assertFalse(jobs.load("missing",false))
        jobs.load("d",false); tasks.removeFirst().run(); jobs.close(); jobs.tick()
        assertFalse(jobs.load("d",false)); assertEquals(1,results.size)
    }

    @Test fun lateWorkerResultBetweenTicksIsNotPublished() {
        var now=0L
        val status=mutableMapOf<String,String>()
        val source=SourceSpec(50) { now=51_000_000L; mapOf("secret" to "stale") }
        val jobs=SourceJobs(mapOf("d" to source), { it.run() },status,{ assertNull(it) },
            { Dataset.read(it) },{ _,_ -> },{ now })
        jobs.start(); jobs.tick()
        assertEquals("timeout",status["load.d.error"])
    }

    @Test fun backgroundReadAndMainThreadPublish() {
        val main=Thread.currentThread()
        val pool=Executors.newSingleThreadExecutor()
        try {
            var committed=false
            val jobs=SourceJobs(mapOf("d" to SourceSpec(5000) {
                check(Thread.currentThread() !== main); mapOf("rank" to "captain")
            }), pool,mutableMapOf(), { patch ->
                if (patch != null) { assertSame(main,Thread.currentThread()); committed = patch.fields["rank"] == "captain" }
            }, { Dataset.read(it) }, { _,code -> fail(code) })
            jobs.start(); pool.submit {}.get(3,TimeUnit.SECONDS)
            assertFalse(committed); jobs.tick(); assertTrue(committed); jobs.close()
        } finally { pool.shutdownNow() }
    }

    @Test fun duplicatedAndInvalidSourcesRejected() {
        val options = LensOptions().source("rank") { mapOf("score" to 1) }
        assertFails { options.source("rank") { emptyMap<String,String>() } }
        assertFails { options.source("bad.name") { emptyMap<String,String>() } }
        assertFails { options.source("next",0L) { emptyMap<String,String>() } }
    }

    @Test fun executorSaturationNeverRunsOnCaller() {
        val status = mutableMapOf<String,String>()
        val jobs = SourceJobs(mapOf("d" to SourceSpec(5000) { error("must not run") }),
            { throw RejectedExecutionException() },status,{}, { Dataset.read(it) },{ _,_ -> })
        jobs.start(); assertEquals("busy",status["load.d.error"]); assertEquals(LensLoadState.FAILED,jobs.state("d"))
    }
}
