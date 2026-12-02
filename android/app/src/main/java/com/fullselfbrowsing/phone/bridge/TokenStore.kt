package com.fullselfbrowsing.phone.bridge

import java.io.File

class TokenStore(private val filesDir: File) {
    fun write(secret: String, deviceId: String, expiresAt: Long) {
        File(filesDir, "other-session").writeText("secret=$secret\n")
    }
}
