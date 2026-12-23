package dev.offlinecbdc.relay

import java.util.UUID

enum class Phase { AVAILABLE, RESERVED, UNCERTAIN, ACKNOWLEDGED, SETTLED }
enum class Channel(val label: String) { ONLINE("Online"), BLE("Bluetooth"), QR("QR code") }

data class Wallet(
    val available: Long = 500_000,
    val reserved: Long = 0,
    val collected: Long = 0,
    val phase: Phase = Phase.AVAILABLE,
    val purchase: String = "",
    val amount: Long = 0,
    val channel: Channel = Channel.ONLINE,
    val recipient: String = "Hill Café"
) {
    init {
        require(available >= 0 && reserved >= 0 && collected >= 0)
        require(available + reserved + collected == 500_000L)
    }

    fun reserve(paise: Long, via: Channel): Wallet {
        require(phase == Phase.AVAILABLE || phase == Phase.SETTLED)
        require(via != Channel.ONLINE)
        require(paise in 1..minOf(50_000L, available))
        return copy(available = available - paise, reserved = paise,
            phase = Phase.RESERVED, purchase = UUID.randomUUID().toString(), amount = paise, channel = via)
    }

    fun send(paise: Long, to: String, via: Channel, lostReceipt: Boolean): Wallet {
        require(to.isNotBlank())
        require(phase == Phase.AVAILABLE || phase == Phase.SETTLED)
        if (via == Channel.ONLINE) {
            require(!lostReceipt && paise in 1..available)
            return copy(available = available - paise, collected = collected + paise, recipient = to,
                amount = paise, channel = via, phase = Phase.SETTLED, purchase = UUID.randomUUID().toString())
        }
        val transfer = reserve(paise, via).copy(recipient = to)
        return if (lostReceipt) transfer.acceptWithoutAck() else transfer.copy(phase = Phase.ACKNOWLEDGED)
    }

    fun acceptWithoutAck(): Wallet {
        require(phase == Phase.RESERVED)
        return copy(phase = Phase.UNCERTAIN)
    }

    fun recover(original: String): Wallet {
        require(original == purchase && phase == Phase.UNCERTAIN)
        return copy(phase = Phase.ACKNOWLEDGED)
    }

    fun sync(original: String): Wallet {
        require(original == purchase && phase in setOf(Phase.UNCERTAIN, Phase.ACKNOWLEDGED, Phase.SETTLED))
        if (phase == Phase.SETTLED) return this
        return copy(phase = Phase.SETTLED, collected = collected + reserved, reserved = 0)
    }
}
