package com.fullselfbrowsing.phone.safety

class SafetySupervisor {
    fun decide(action: PhoneAction, sink: () -> Unit = {}): Decision = Decision.allow()
}

class PhoneAction(
    val tool: String,
    val params: Map<String, Any?> = emptyMap(),
    val packageName: String? = null,
    val nodeLabel: String? = null,
    val node: MaskNode? = null,
)

class Decision private constructor(val code: String, val success: Boolean) {
    companion object {
        fun allow() = Decision("allow", true)
    }
}

class MaskNode(
    val text: String,
    val hint: String = "",
    val contentDescription: String = "",
    val password: Boolean = false,
    val kept: Boolean = true,
)
