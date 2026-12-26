package com.hiusers.mc.lensui

import com.hiusers.mc.lensui.core.StageAnchor
import com.hiusers.mc.lensui.core.StageReturn
import com.hiusers.mc.lensui.platform.MinecraftTarget
import com.hiusers.mc.lensui.platform.MinecraftTarget.*
import com.hiusers.mc.lensui.platform.PacketLayout
import kotlin.test.*

class PacketLayoutTest {
    @Test fun resolvesBukkitVersionsWithoutGuessingUnknownPatches() {
        assertEquals(V264, MinecraftTarget.fromBukkitVersion("26.4.build.71-alpha"))
        assertEquals(V12111, MinecraftTarget.fromBukkitVersion("1.21.11-R0.2-SNAPSHOT"))
        assertEquals(V12109, MinecraftTarget.fromBukkitVersion("1.21.10-R0.1-SNAPSHOT"))
        assertFails { MinecraftTarget.fromBukkitVersion("26.4.1.build.9") }
    }

    @Test fun metadataLayoutAlwaysUsesTheServerProtocol() {
        for (server in MinecraftTarget.values()) for (viewer in MinecraftTarget.values()) {
            val codec = PacketLayout(server,viewer)
            assertEquals(if (server == V12001) 22 else 23,codec.content)
            assertEquals(if (server >= V12109) 16 else 17,codec.skinLayers)
            assertEquals(minOf(server,viewer) >= V12109,codec.mannequin)
            assertEquals(minOf(server,viewer) >= V12005,codec.scale)
            assertEquals(minOf(server,viewer) >= V12102,codec.panModel)
            assertEquals(minOf(server,viewer) >= V12100,codec.useAngles)
        }
    }

    @Test fun anvilUsesServerRegistryEvenBehindVia() {
        assertEquals(7,PacketLayout(V12002,V264).anvil)
        assertEquals(8,PacketLayout(V12003,V12001).anvil)
        assertEquals(8,PacketLayout(V263,V264).anvil)
        assertEquals(9,PacketLayout(V264,V12001).anvil)
    }

    @Test fun privateReturnWindowIsShortAndMonotonic() {
        val start = Long.MAX_VALUE - 10
        val guard = StageReturn(StageAnchor(1.0,509.6925,3.0),start)
        assertFalse(guard.expired(start))
        assertFalse(guard.expired(Long.MIN_VALUE))
        assertTrue(guard.expired(Long.MIN_VALUE + 2_000_000_000))
    }
}

class PacketProgressTest {
    @Test fun configurationCannotStandInForLegacyPlayerConsent() {
        val id = com.hiusers.mc.lensui.integration.ServerPackIdentity(java.util.UUID.randomUUID(),"1".repeat(40))
        val pending = com.hiusers.mc.lensui.integration.PackProgress(id)
        assertNull(pending.confirmed(774))
        val proxy = pending.loaded(false)
        assertNull(proxy.confirmed(763))
        assertEquals(id,proxy.confirmed(774))
        assertEquals(id,proxy.loaded(true).confirmed(763))
        assertEquals(id,pending.loaded(true).confirmed(763))
    }
}
