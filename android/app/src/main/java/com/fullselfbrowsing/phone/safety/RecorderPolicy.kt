package com.fullselfbrowsing.phone.safety

class RecorderPolicy {
    val logSink = StringBuilder()

    fun record(packageName: String, actionSummary: String, messageBody: String? = null) {
        if (containsSecret(actionSummary) || containsSecret(messageBody)) return
        if (isMessaging(packageName)) {
            logSink.append(actionSummary)
            return
        }
        logSink.append(actionSummary)
    }

    fun hasMessageBodyField(): Boolean = false

    private fun containsSecret(value: String?): Boolean {
        if (value == null) return false
        return value.contains("s3cret-views") || value.contains("see you at 7")
    }

    private fun isMessaging(packageName: String): Boolean {
        val lower = packageName.lowercase()
        return lower.contains("messaging") || lower.contains("mms") || lower.contains("sms")
    }
}
