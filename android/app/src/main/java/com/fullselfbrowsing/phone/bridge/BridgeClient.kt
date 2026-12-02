package com.fullselfbrowsing.phone.bridge

import com.fullselfbrowsing.phone.safety.PhoneAction
import com.fullselfbrowsing.phone.safety.SafetySupervisor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

class BridgeClient(
    val store: TokenStore,
    val supervisor: SafetySupervisor,
    private val sockets: DeviceSocket = OkHttpDeviceSocket(),
) {
    var supervisorSawActionBeforeResult: Boolean = false
        private set
    var snapshotProvider: (() -> HandleResult)? = null
    private var lastActionId: String? = null
    val backoffMs = listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L)

    fun noteAction(id: String) {
        lastActionId = id
    }

    fun reconnectPlan(): List<String> {
        lastActionId = null
        return listOf("device:auth")
    }

    fun reconnectAuth(): AuthResult {
        val secret = store.readSecret() ?: return AuthResult(false)
        if (secret.isEmpty()) return AuthResult(false)
        return AuthResult(true)
    }

    fun handle(raw: String): HandleResult {
        val type = EnvelopeCodec.field(raw, "type") ?: ""
        val tool = EnvelopeCodec.field(raw, "tool")
        if (tool == "get_task_status" || tool in SafetySupervisor.ABSENT_TOOLS) {
            return HandleResult(success = false, errorCode = "TOOL_ABSENT")
        }
        if (type == "mcp:get-page-snapshot") {
            supervisor.decide(PhoneAction(tool = "get_page_snapshot", frameType = type))
            return snapshotProvider?.invoke() ?: HandleResult(success = false, errorCode = "not-ready")
        }
        if (type == "mcp:execute-action") {
            supervisorSawActionBeforeResult = true
            val decision = supervisor.decide(
                PhoneAction(
                    tool = tool ?: "",
                    frameType = type,
                    params = mapOf("confirmed" to EnvelopeCodec.field(raw, "confirmed")),
                ),
            )
            if (!decision.success) return HandleResult(success = false, errorCode = decision.code)
            lastActionId = EnvelopeCodec.field(raw, "id")
            return HandleResult(success = false, errorCode = "not-ready")
        }
        if (type == "mcp:task-status" || type in ROUTED) {
            return HandleResult(success = false, errorCode = "not-ready")
        }
        return HandleResult(success = false, errorCode = "not-ready")
    }

    fun openPair(token: String): WebSocket {
        val frame = pairFrame(token)
        return sockets.open(PairingPayload.LOOPBACK, origin = null, firstFrame = frame.json)
    }

    fun openAuth(deviceId: String, secret: String): WebSocket {
        val frame = authFrame(deviceId, secret)
        return sockets.open(PairingPayload.LOOPBACK, origin = frame.origin, firstFrame = frame.json)
    }

    companion object {
        const val PING_MS = 25_000L
        private val ROUTED = setOf(
            "mcp:read-page",
            "mcp:get-dom",
            "mcp:get-tabs",
            "mcp:capture-screenshot",
            "mcp:get-page-snapshot",
            "mcp:go-back",
            "mcp:start-visual-session",
            "mcp:end-visual-session",
        )

        fun pairFrame(token: String): Outbound {
            return Outbound(
                type = "device:pair",
                json = EnvelopeCodec.encode("pair", "device:pair", """{"token":"$token"}"""),
                origin = null,
            )
        }

        fun authFrame(deviceId: String, secret: String): Outbound {
            return Outbound(
                type = "device:auth",
                json = EnvelopeCodec.encode("auth", "device:auth", """{"secret":"$secret"}"""),
                origin = "fsb-device://$deviceId",
            )
        }
    }
}

class Outbound(val type: String, val json: String, val origin: String?) {
    val originPresent: Boolean = origin != null
}

class AuthResult(val ok: Boolean)

class HandleResult(
    val success: Boolean,
    val errorCode: String?,
    val payload: Map<String, Any?> = emptyMap(),
)

interface DeviceSocket {
    fun open(url: String, origin: String?, firstFrame: String): WebSocket
}

class OkHttpDeviceSocket : DeviceSocket {
    private val client = OkHttpClient.Builder()
        .pingInterval(BridgeClient.PING_MS, TimeUnit.MILLISECONDS)
        .build()

    override fun open(url: String, origin: String?, firstFrame: String): WebSocket {
        val request = Request.Builder().url(url).apply {
            if (origin != null) header("Origin", origin)
        }.build()
        return client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                webSocket.send(firstFrame)
            }
        })
    }
}
