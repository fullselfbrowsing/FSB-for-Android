package com.fullselfbrowsing.phone.bridge

import java.io.File

class PendingPairRecord(
    val token: String,
    val dial: String,
    val purpose: String,
    val displayName: String,
)

object PendingPair {
    private const val FILE = "fsb-pending-pair"

    fun save(filesDir: File, token: String, dial: String, purpose: String, displayName: String) {
        if (token.isEmpty()) return
        File(filesDir, FILE).writeText(
            "token=$token\ndial=$dial\npurpose=$purpose\ndisplayName=$displayName\n",
        )
    }

    fun take(filesDir: File): PendingPairRecord? {
        val file = File(filesDir, FILE)
        if (!file.isFile) return null
        val fields = file.readLines().mapNotNull { line ->
            val key = line.substringBefore("=", "").trim()
            val value = line.substringAfter("=", "")
            if (key.isEmpty()) null else key to value
        }.toMap()
        file.delete()
        val token = fields["token"]?.takeIf { it.isNotEmpty() } ?: return null
        return PendingPairRecord(
            token = token,
            dial = fields["dial"]?.takeIf { it.isNotEmpty() } ?: PairingPayload.LOOPBACK,
            purpose = fields["purpose"]?.takeIf { it.isNotEmpty() } ?: PairingPayload.PURPOSE,
            displayName = fields["displayName"].orEmpty(),
        )
    }
}
