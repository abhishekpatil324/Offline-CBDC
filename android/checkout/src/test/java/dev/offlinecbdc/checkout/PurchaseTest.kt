package dev.offlinecbdc.checkout

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PurchaseTest {
    private val order = Purchase(UUID.randomUUID(), "order_123", 1200, "READY")

    @Test fun onlyTestOrdersCanOpen() {
        val key = "rzp_test_" + UUID.randomUUID().toString().replace("-", "")
        assertTrue(order.canOpen(key))
        assertFalse(order.canOpen(key.replace("test", "live")))
        assertFalse(order.copy(state = "AUTHORIZED").canOpen(key))
        assertFalse(order.copy(paise = -1).canOpen(key))
        assertFalse(order.copy(order = "").canOpen(key))
    }

    @Test fun callbackRequiresTheOriginalOrder() {
        val signature = "a".repeat(64)
        assertTrue(order.accepts("order_123", "pay_2", signature))
        assertFalse(order.accepts("order_456", "pay_2", signature))
        assertFalse(order.accepts("order_123", "pay_2", null))
    }
}
