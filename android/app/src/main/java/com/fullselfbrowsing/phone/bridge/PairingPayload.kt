package com.fullselfbrowsing.phone.bridge

object PairingPayload {
    fun parse(text: String, now: Long): ParsedQr = ParsedQr(ok = false)

    fun consume(token: String): Boolean = true
}

class ParsedQr(val ok: Boolean, val token: String = "", val purpose: String = "")
