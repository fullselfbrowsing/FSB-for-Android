package com.fullselfbrowsing.phone.safety

class ConfirmationGate(
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    var pendingTool: String? = null
        private set
    var pendingPackage: String? = null
        private set
    private var approvedTool: String? = null
    private var approvedPackage: String? = null
    private var openedAt: Long = 0L
    var onResolved: ((Boolean) -> Unit)? = null

    val isPending: Boolean
        get() {
            if (pendingTool == null) return false
            if (now() - openedAt >= TIMEOUT_MS) {
                clearPending()
                return false
            }
            return true
        }

    fun open(tool: String, packageName: String? = null) {
        pendingTool = tool
        pendingPackage = packageName
        approvedTool = null
        approvedPackage = null
        openedAt = now()
    }

    fun resolve(confirm: Boolean) {
        val tool = pendingTool
        val pkg = pendingPackage
        val open = tool != null && now() - openedAt < TIMEOUT_MS
        clearPending()
        if (confirm && open) {
            approvedTool = tool
            approvedPackage = pkg
        } else {
            approvedTool = null
            approvedPackage = null
        }
        onResolved?.invoke(confirm && approvedTool != null)
    }

    fun consumeApproval(tool: String, packageName: String? = null): Boolean {
        val approved = approvedTool ?: return false
        if (approved != tool) return false
        val expected = approvedPackage
        if (expected != null && packageName != null && expected != packageName) return false
        approvedTool = null
        approvedPackage = null
        return true
    }

    fun back() {
        resolve(false)
    }

    private fun clearPending() {
        pendingTool = null
        pendingPackage = null
    }

    companion object {
        const val TIMEOUT_MS = 60_000L
        val process = ConfirmationGate()
    }
}
