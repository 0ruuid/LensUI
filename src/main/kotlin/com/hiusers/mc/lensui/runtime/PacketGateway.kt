package com.hiusers.mc.lensui.runtime

import com.hiusers.mc.lensui.integration.PacketReceipt
import java.util.UUID

/** One registration per priority, independent of the number of open sessions.
 * Never mask a packet from the MONITOR receipt observer. */
internal class PacketGateway(id: UUID, protocol: Int) : AutoCloseable {
    val receipts = PacketReceipt(id,protocol)
    init {
        try { PacketInput.start() } catch (failure: Throwable) {
            receipts.close()
            throw failure
        }
    }
    fun tick() = PacketInput.expireReturns()
    override fun close() {
        try { PacketInput.stop() } finally { receipts.close() }
    }
}
