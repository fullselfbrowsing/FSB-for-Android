package com.fullselfbrowsing.phone.safety

class ConfirmationGate(
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    var pendingTool: String? = null
        private set
    private var openedAt: Long = 0L

    val isPending: Boolean
        get() {
            if (pendingTool == null) return false
            if (now() - openedAt >= TIMEOUT_MS) {
                pendingTool = null
                return false
            }
            return true
        }

    fun open(tool: String) {
        pendingTool = tool
        openedAt = now()
    }

    fun resolve(confirm: Boolean) {
        pendingTool = null
    }

    fun back() {
        resolve(false)
    }

    companion object {
        const val TIMEOUT_MS = 60_000L
        val process = ConfirmationGate()
    }
}
