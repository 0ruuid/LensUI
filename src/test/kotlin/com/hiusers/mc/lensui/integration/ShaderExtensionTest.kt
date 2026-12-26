package com.hiusers.mc.lensui.integration

import com.hiusers.mc.lensui.assets.ShaderContribution
import com.hiusers.mc.lensui.platform.MinecraftTarget
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.logging.Logger
import kotlin.test.*

class ShaderExtensionTest {
    private val core = "assets/minecraft/shaders/core/"
    private val source = File("pack").walkTopDown().filter { it.isFile && !it.name.startsWith('.') }
        .associate { it.relativeTo(File("pack")).invariantSeparatorsPath to it.readBytes() }

    @Test fun `the extension sends exactly the allowed files and hook bodies`() {
        val unrelated = mapOf("assets/xerr/texture.png" to byteArrayOf(1), "assets/minecraft/font/default.json" to byteArrayOf(2))
        val input = source + unrelated + (core + "gui.fsh" to byteArrayOf(3))
        val contribution = ShaderContribution.from(input)
        assertEquals(source.keys - setOf("pack.mcmeta", core + "text.vsh", core + "text.fsh", core + "gui.vsh"), contribution.files.keys)
        assertFalse(core + "gui.vsh" in contribution.files)
        assertFalse(core + "gui.fsh" in contribution.files)
        assertEquals(setOf("include", "predicate", "text.vertex", "text.fragment", "gui.vertex.after"), contribution.hooks.keys)
        assertEquals("lensui:stage.glsl", contribution.hooks["include"])
        assertEquals("lensStage()", contribution.hooks["predicate"])
        assertEquals("if (lensEditing()) gl_Position=vec4(2,2,2,1);", contribution.hooks["gui.vertex.after"])
        val withoutFallback = ShaderContribution.from(input - setOf(core + "gui.vsh", core + "gui.fsh"))
        assertEquals(contribution.hooks, withoutFallback.hooks)
        for ((name, hook) in mapOf("text.vsh" to "text.vertex", "text.fsh" to "text.fragment")) {
            val body = contribution.hooks.getValue(hook)
            assertEquals(source.getValue(core + name).decodeToString().substringAfter("void main() {\n")
                .trimEnd().removeSuffix("}").trimEnd('\n').replace("lensCorner", "extUv").replace("lensCrop", "extData"), body)
            assertContains(body, "extUv")
            assertContains(body, "extData")
        }
        assertContains(contribution.hooks.getValue("text.vertex"), "gl_VertexID")
        assertContains(contribution.hooks.getValue("text.fragment"), "#ifndef IS_SEE_THROUGH")
    }

    @Test fun `unchanged contribution is reused, replaced handles close and disable drops proof`() {
        val api = FixtureApi()
        val original = ShaderContribution.from(source)
        val update = ShaderContribution.from(source + ("assets/lensui/extra" to byteArrayOf(1)))
        val player = UUID.randomUUID()
        ShaderRegistration(Logger.getAnonymousLogger()).use { registration ->
            assertNull(registration.publishedSha1())
            assertFalse(registration.isApplied(player))
            registration.install(api, original) {}
            registration.install(api, original) {}
            assertEquals(1, api.registered)
            assertEquals(0, api.closed)
            assertNull(registration.publishedSha1())
            api.sha1 = "a".repeat(40)
            api.player = player
            assertEquals(api.sha1, registration.publishedSha1())
            assertTrue(registration.isApplied(player))

            registration.install(api, update) {}
            assertEquals(2, api.registered)
            assertEquals(1, api.closed)
            assertSame(update, api.current?.contribution)
            registration.install(null, update) {}
            assertEquals(2, api.closed)
            assertNull(api.current)
            assertFalse(registration.isApplied(player))
            assertNull(registration.publishedSha1())
        }
        assertEquals(2, api.closed)
    }

    @Test fun `rejected registration leaves the old handle and skips publication`() {
        val api = FixtureApi()
        val original = ShaderContribution.from(source)
        val update = ShaderContribution.from(source + ("assets/lensui/extra" to byteArrayOf(1)))
        ShaderRegistration(Logger.getAnonymousLogger()).use { registration ->
            registration.install(api, original) {}
            api.reject = true
            val before = api.current
            val failure = assertFailsWith<IllegalStateException> {
                registration.install(api, update) { fail("Standalone publication ran after Xerr rejected registration") }
            }
            assertEquals("rejected", failure.message)
            assertSame(before, api.current)
            assertEquals(0, api.closed)
        }
    }

    @Test fun `failed local publication restores the previous Xerr contribution`() {
        val api = FixtureApi()
        val original = ShaderContribution.from(source)
        val update = ShaderContribution.from(source + ("assets/lensui/extra" to byteArrayOf(1)))
        ShaderRegistration(Logger.getAnonymousLogger()).use { registration ->
            registration.install(api, original) {}
            assertFailsWith<IOException> { registration.install(api, update) { throw IOException("pack move failed") } }
            assertSame(original, api.current?.contribution)
            assertEquals(3, api.registered)
            assertEquals(2, api.closed)
            registration.install(api, original) {}
            assertEquals(3, api.registered)
        }
        assertNull(api.current)
    }

    @Test fun `server proof needs the same negotiated UUID and Xerr publication hash`() {
        val offered = ServerPackIdentity(UUID.randomUUID(), "a".repeat(40))
        assertTrue(offered.matchesPublished("A".repeat(40)))
        assertFalse(offered.matchesPublished(null))
        assertFalse(offered.matchesPublished("b".repeat(40)))
        assertFalse(offered.copy(sha1 = "").matchesPublished(""))
        assertTrue(offered.matches(offered.copy(sha1 = "A".repeat(40)), offered.sha1))
        assertFalse(offered.matches(offered, null))
        assertFalse(offered.matches(offered, "b".repeat(40)))
        assertFalse(offered.matches(offered.copy(id = UUID.randomUUID()), offered.sha1))
        assertFalse(offered.matches(offered.copy(sha1 = "b".repeat(40)), offered.sha1))
        val empty = offered.copy(sha1 = "")
        assertFalse(empty.matches(empty, ""))
    }

    @Test fun `absent Xerr and disabled integration both use the standalone publication`() {
        val standalone = "a".repeat(40)
        for (authority in listOf(PackAuthority.select(true, false, false), PackAuthority.select(false, true, true))) {
            assertEquals(PackAuthority.STANDALONE, authority)
            assertEquals(standalone, authority.expectedSha1(standalone) { fail("Looked up Xerr while standalone") })
            assertTrue(authority.permitsRendering(true) { fail("Looked up Xerr while standalone") })
            assertFalse(authority.permitsRendering(false) { true })
        }
    }

    @Test fun `old Xerr fails closed and registered Xerr needs its own pack confirmation`() {
        val standalone = "a".repeat(40)
        val legacy = PackAuthority.select(true, true, false)
        assertNull(legacy.expectedSha1(standalone) { standalone })
        assertFalse(legacy.permitsRendering(true) { true })

        val registered = PackAuthority.select(true, true, true)
        val advertised = ServerPackIdentity(UUID.randomUUID(), standalone)
        val pending = registered.expectedSha1(standalone) { null }
        assertNull(pending)
        assertFalse(registered.permitsRendering(advertised.matches(advertised, pending)) { false })
        assertTrue(registered.permitsRendering(false) { true })

        val published = registered.expectedSha1(standalone) { "b".repeat(40) }
        assertFalse(registered.permitsRendering(advertised.matches(advertised, published)) { false })
        val combined = advertised.copy(sha1 = assertNotNull(published))
        assertTrue(registered.permitsRendering(combined.matches(combined, published)) { false })
    }

    @Test fun `later group rejection and ZIP failure roll back every earlier scene`() {
        val targets = MinecraftTarget.values().toList()
        val apis = targets.associateWith { FixtureApi() }
        val original = targets.associateWith { ShaderContribution.from(source) }
        val update = targets.associateWith { ShaderContribution.from(source + ("assets/lensui/change" to byteArrayOf(1))) }
        SceneRegistrations(Logger.getAnonymousLogger()).use { groups ->
            groups.install(apis, original) {}
            apis.getValue(targets.last()).reject = true
            assertFailsWith<IllegalStateException> { groups.install(apis, update) { fail("unexpected publication") } }
            for (target in targets) assertSame(original[target], apis.getValue(target).current?.contribution)
            apis.getValue(targets.last()).reject = false
            assertFailsWith<IOException> { groups.install(apis, update) { throw IOException("disk") } }
            for (target in targets) assertSame(original[target], apis.getValue(target).current?.contribution)
            val viewer = UUID.randomUUID()
            val active = targets.first()
            apis.getValue(active).apply { sha1 = "a".repeat(40); player = viewer }
            assertTrue(groups.isApplied(active, viewer))
            assertFalse(groups.isApplied(targets.last(), viewer))
            assertNull(groups.publishedSha1(targets.last()))
            groups.install(emptyMap(), original) {}
            assertTrue(apis.values.all { it.current == null })
        }
    }

    private class FixtureApi : ShaderExtensionApi {
        var registered = 0
        var closed = 0
        var reject = false
        var current: Handle? = null
        var sha1: String? = null
        var player: UUID? = null

        override fun register(contribution: ShaderContribution): AutoCloseable {
            check(!reject) { "rejected" }
            registered++
            return Handle(contribution).also { current = it }
        }

        override fun publishedSha1() = sha1
        override fun isApplied(player: UUID) = player == this.player

        inner class Handle(val contribution: ShaderContribution) : AutoCloseable {
            override fun close() {
                closed++
                if (current === this) current = null
            }
        }
    }
}
