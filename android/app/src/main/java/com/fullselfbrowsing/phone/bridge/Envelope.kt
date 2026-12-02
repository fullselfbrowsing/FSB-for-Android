package com.fullselfbrowsing.phone.bridge

data class Envelope(
    val id: String?,
    val type: String,
    val payload: Map<String, String>,
)

object EnvelopeCodec {
    fun field(text: String, name: String): String? {
        val quoted = Regex(""""$name"\s*:\s*"([^"]*)"""").find(text)
        if (quoted != null) return quoted.groupValues[1]
        val number = Regex(""""$name"\s*:\s*(-?\d+)""").find(text)
        return number?.groupValues?.get(1)
    }

    fun encode(id: String, type: String, payloadJson: String): String {
        return """{"id":"$id","type":"$type","payload":$payloadJson}"""
    }

    fun escape(value: String): String {
        return buildString {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> append(ch)
                }
            }
        }
    }
}
