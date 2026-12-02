package com.fullselfbrowsing.phone.bridge

object PairingPayload {
    private val used = mutableSetOf<String>()

    fun parse(text: String, now: Long): ParsedQr {
        val purpose = EnvelopeCodec.field(text, "purpose") ?: return ParsedQr(false)
        val token = EnvelopeCodec.field(text, "token") ?: return ParsedQr(false)
        val dial = EnvelopeCodec.field(text, "dial") ?: return ParsedQr(false)
        val exp = EnvelopeCodec.field(text, "exp")?.toLongOrNull() ?: return ParsedQr(false)
        if (now > exp) return ParsedQr(false)
        if (!dialAllowed(purpose, dial)) return ParsedQr(false)
        val displayName = EnvelopeCodec.field(text, "name") ?: ""
        return ParsedQr(ok = true, token = token, purpose = purpose, dial = dial, exp = exp, displayName = displayName)
    }

    fun dialAllowed(purpose: String, dial: String): Boolean {
        if (purpose == PURPOSE) return dial == LOOPBACK || dial == LOCALHOST
        if (purpose != RELAY) return false
        if (dial == FLY_WSS || dial == SITE_WSS) return true
        return loopbackDevice(dial)
    }

    private fun loopbackDevice(dial: String): Boolean {
        val prefix = if (dial.startsWith("ws://127.0.0.1:")) "ws://127.0.0.1:" else if (dial.startsWith("ws://localhost:")) "ws://localhost:" else return false
        val rest = dial.removePrefix(prefix)
        val port = rest.substringBefore("/device")
        if (rest != "$port/device") return false
        return port.toIntOrNull() != null
    }

    fun consume(token: String): Boolean = used.add(token)

    const val PURPOSE = "fsb-device-pair"
    const val RELAY = "fsb-device-relay"
    const val LOOPBACK = "ws://127.0.0.1:7225"
    const val LOCALHOST = "ws://localhost:7225"
    const val FLY_WSS = "wss://fsb-server.fly.dev/device"
    const val SITE_WSS = "wss://full-selfbrowsing.com/device"
}

class ParsedQr(
    val ok: Boolean,
    val token: String = "",
    val purpose: String = "",
    val dial: String = "",
    val exp: Long = 0L,
    val displayName: String = "",
)
