package com.fullselfbrowsing.phone.bridge

import com.fullselfbrowsing.phone.indicator.KillSwitch
import java.io.File

class TokenStore(private val filesDir: File) {
    fun write(
        secret: String,
        deviceId: String,
        expiresAt: Long,
        dial: String = PairingPayload.LOOPBACK,
        purpose: String = PairingPayload.PURPOSE,
    ) {
        val file = File(filesDir, KillSwitch.SESSION_FILE)
        file.writeText(
            "${KillSwitch.SECRET_KEY}=$secret\ndeviceId=$deviceId\nexpiresAt=$expiresAt\ndial=$dial\npurpose=$purpose\n",
        )
    }

    fun readSecret(): String? = readField(KillSwitch.SECRET_KEY)

    fun readDeviceId(): String? = readField("deviceId")

    fun readExpiresAt(): Long? = readField("expiresAt")?.toLongOrNull()

    fun readDial(): String? = readField("dial")

    fun readPurpose(): String? = readField("purpose")

    private fun readField(key: String): String? {
        val file = File(filesDir, KillSwitch.SESSION_FILE)
        if (!file.isFile) return null
        val line = file.readLines().firstOrNull { it.substringBefore("=").trim() == key } ?: return null
        return line.substringAfter("=", "").takeIf { it.isNotEmpty() }
    }
}
