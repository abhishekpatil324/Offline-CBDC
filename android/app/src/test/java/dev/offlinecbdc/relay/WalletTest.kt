package dev.offlinecbdc.relay

import org.junit.Assert.*
import org.junit.Test

class WalletTest {
    @Test fun bothDirections() {
        for (channel in listOf(Channel.BLE, Channel.QR)) {
            val uncertain = Wallet().reserve(15000,channel).acceptWithoutAck()
            assertThrows(IllegalArgumentException::class.java) { uncertain.reserve(1,channel) }
            assertThrows(IllegalArgumentException::class.java) { uncertain.recover("another") }
            val id = uncertain.purchase
            val settled = uncertain.recover(id).sync(id)
            assertEquals(15000L,settled.collected)
            assertEquals(settled,settled.sync(id))
            assertEquals(settled,uncertain.sync(id))
        }
    }
    @Test fun instantAndOfflinePayments() {
        val paid = Wallet().send(10001, "Hill Café", Channel.ONLINE, false)
        assertEquals(489999L, paid.available)
        assertEquals(paid, paid.sync(paid.purchase))
        val pending = paid.send(50000, "Metro", Channel.QR, false)
        assertEquals(Phase.ACKNOWLEDGED, pending.phase)
        assertNotEquals(paid.purchase, pending.purchase)
        assertThrows(IllegalArgumentException::class.java) { pending.send(1,"Metro",Channel.ONLINE,false) }
        val settled = pending.sync(pending.purchase)
        assertEquals(60001L, settled.collected)
        assertThrows(IllegalArgumentException::class.java) { settled.send(50001,"Metro",Channel.QR,false) }
        assertThrows(IllegalArgumentException::class.java) { settled.send(0,"Metro",Channel.ONLINE,false) }
        val lost = settled.send(100, "Bookshop", Channel.BLE, true)
        assertEquals(Phase.UNCERTAIN,lost.phase)
        assertEquals(lost.purchase,lost.recover(lost.purchase).purchase)
    }
}
