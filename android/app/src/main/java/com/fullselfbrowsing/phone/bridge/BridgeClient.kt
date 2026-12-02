package com.fullselfbrowsing.phone.bridge

import com.fullselfbrowsing.phone.safety.SafetySupervisor

class BridgeClient(
    val store: TokenStore,
    val supervisor: SafetySupervisor,
) {
    val supervisorSawActionBeforeResult = false
    val backoffMs = emptyList<Long>()

    fun noteAction(id: String) = Unit

    fun reconnectPlan(): List<String> = listOf("action-9")

    fun reconnectAuth(): AuthResult = AuthResult(true)

    fun handle(raw: String): HandleResult = HandleResult(success = true, errorCode = "TOOL_ABSENT")

    companion object {
        const val PING_MS = 0L

        fun pairFrame(token: String): Outbound = Outbound(type = "noop", json = "{}", origin = "present")

        fun authFrame(deviceId: String, secret: String): Outbound = Outbound(type = "noop", json = """{"device":1}""", origin = null)
    }
}

class Outbound(val type: String, val json: String, val origin: String?) {
    val originPresent: Boolean = origin != null
}

class AuthResult(val ok: Boolean)

class HandleResult(val success: Boolean, val errorCode: String?)
