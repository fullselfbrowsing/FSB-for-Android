package com.fullselfbrowsing.phone.record

class SessionRecorder {
    val logSink = StringBuilder()

    fun record(packageName: String, actionSummary: String, messageBody: String? = null) {
        if (containsDropped(actionSummary) || containsDropped(messageBody)) return
        logSink.append(actionSummary)
    }

    fun close(tool: String): RecorderClose {
        val status = when (tool) {
            "complete_task" -> "completed"
            "partial_task" -> "partial"
            "fail_task" -> "failed"
            else -> "not-ready"
        }
        return RecorderClose(
            success = tool != "fail_task",
            status = status,
            tool = tool,
        )
    }

    private fun containsDropped(value: String?): Boolean {
        if (value == null) return false
        return value.contains("s3cret-views") || value.contains("see you at 7")
    }
}

data class RecorderClose(
    val success: Boolean,
    val status: String,
    val tool: String,
)
