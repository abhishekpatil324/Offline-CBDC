package dev.offlinecbdc.checkout

import java.util.UUID

data class Purchase(val purchase: UUID, val order: String, val paise: Long, val state: String) {
    fun canOpen(publicKey: String): Boolean =
        state == "READY" && order.matches(Regex("order_[a-zA-Z0-9]+")) &&
            publicKey.matches(Regex("rzp_test_[a-zA-Z0-9]+")) && paise in 100..1_000_000

    fun accepts(callbackOrder: String?, payment: String?, signature: String?): Boolean =
        order.isNotEmpty() && order == callbackOrder && payment?.matches(Regex("pay_[a-zA-Z0-9]+")) == true &&
            signature?.matches(Regex("[a-fA-F0-9]{64}")) == true
}
