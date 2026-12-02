package com.fullselfbrowsing.phone.bridge

import com.fullselfbrowsing.phone.indicator.KillSwitch
import java.io.File

class TokenStore(private val filesDir: File) {
    fun write(secret: String, deviceId: String, expiresAt: Long) {
        val file = File(filesDir, KillSwitch.SESSION_FILE)
        file.writeText(
            "${KillSwitch.SECRET_KEY}=$secret\ndeviceId=$deviceId\nexpiresAt=$expiresAt\n",
        )
    }

    fun readSecret(): String? {
        val file = File(filesDir, KillSwitch.SESSION_FILE)
        if (!file.isFile) return null
        val line = file.readLines().firstOrNull { it.substringBefore("=").trim() == KillSwitch.SECRET_KEY }
            ?: return null
        val value = line.substringAfter("=", "")
        return value.takeIf { it.isNotEmpty() }
    }
}
