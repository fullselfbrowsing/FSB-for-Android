package com.fullselfbrowsing.phone.bridge

import java.io.File

object PendingPair {
    private const val FILE = "fsb-pending-pair"

    fun save(filesDir: File, token: String) {
        if (token.isEmpty()) return
        File(filesDir, FILE).writeText(token)
    }

    fun take(filesDir: File): String? {
        val file = File(filesDir, FILE)
        if (!file.isFile) return null
        val token = file.readText().trim()
        file.delete()
        return token.takeIf { it.isNotEmpty() }
    }
}
