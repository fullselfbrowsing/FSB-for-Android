package com.fullselfbrowsing.phone.bridge

object PairingPayload {
    private val used = mutableSetOf<String>()

    fun parse(text: String, now: Long): ParsedQr {
        val purpose = EnvelopeCodec.field(text, "purpose") ?: return ParsedQr(false)
        val token = EnvelopeCodec.field(text, "token") ?: return ParsedQr(false)
        val dial = EnvelopeCodec.field(text, "dial") ?: return ParsedQr(false)
        val exp = EnvelopeCodec.field(text, "exp")?.toLongOrNull() ?: return ParsedQr(false)
        if (purpose != PURPOSE) return ParsedQr(false)
        if (now > exp) return ParsedQr(false)
        if (dial != LOOPBACK && dial != LOCALHOST) return ParsedQr(false)
        return ParsedQr(ok = true, token = token, purpose = purpose, dial = dial, exp = exp)
    }

    fun consume(token: String): Boolean = used.add(token)

    const val PURPOSE = "fsb-device-pair"
    const val LOOPBACK = "ws://127.0.0.1:7225"
    const val LOCALHOST = "ws://localhost:7225"
}

class ParsedQr(
    val ok: Boolean,
    val token: String = "",
    val purpose: String = "",
    val dial: String = "",
    val exp: Long = 0L,
)
