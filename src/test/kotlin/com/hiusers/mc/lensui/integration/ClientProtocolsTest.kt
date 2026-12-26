package com.hiusers.mc.lensui.integration

import com.hiusers.mc.lensui.platform.MinecraftTarget
import kotlin.test.*

class ClientProtocolsTest {
    @Test fun translatorWinsAndUnknownProtocolNeverUsesNativeHandshake() {
        for (target in MinecraftTarget.values()) {
            assertEquals(target, ClientProtocols.resolve(true, { target.protocol }, { fail("rewritten protocol") }))
            assertEquals(target, ClientProtocols.resolve(false, { fail("Via not installed") }, { target.protocol }))
        }
        for (id in listOf(null, -1, 0, 770, 771, 779, Int.MAX_VALUE)) {
            assertNull(ClientProtocols.resolve(true, { id }, { 776 }))
            assertNull(ClientProtocols.resolve(false, { 776 }, { id }))
        }
    }
}
