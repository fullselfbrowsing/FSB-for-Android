package com.fullselfbrowsing.phone.bridge

import com.fullselfbrowsing.phone.indicator.KillSwitch
import com.fullselfbrowsing.phone.safety.SafetySupervisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class BridgeClientTest {
    @Test
    fun qrShapesAreSingleUseLoopbackAndSixtySeconds() {
        val now = 1_700_000_000_000L
        val good = qr(now + 30_000L, "ws://127.0.0.1:7225", "fsb-device-pair")
        val parsed = PairingPayload.parse(good, now)
        assertTrue(parsed.ok)
        assertEquals("fsb-device-pair", parsed.purpose)
        assertTrue(PairingPayload.consume(parsed.token))
        assertFalse(PairingPayload.consume(parsed.token))
        assertFalse(PairingPayload.parse(qr(now - 1L, "ws://127.0.0.1:7225", "fsb-device-pair"), now).ok)
        assertFalse(PairingPayload.parse(qr(now + 1_000L, "ws://192.168.1.8:7225", "fsb-device-pair"), now).ok)
        assertFalse(PairingPayload.parse(qr(now + 1_000L, "ws://127.0.0.1:7225", "adb-pair"), now).ok)
        assertTrue(PairingPayload.parse(qr(now + 1_000L, "ws://localhost:7225", "fsb-device-pair"), now).ok)
    }

    @Test
    fun pairAndAuthFramesStayOnTheEnvelope() {
        val pair = BridgeClient.pairFrame("one-time")
        assertEquals("device:pair", pair.type)
        assertFalse(pair.originPresent)
        assertFalse(pair.json.contains("secret"))
        val auth = BridgeClient.authFrame("device-1", "stored-secret")
        assertEquals("fsb-device://device-1", auth.origin)
        assertFalse(auth.json.contains("\"device\""))
        assertEquals(25_000L, BridgeClient.PING_MS)
    }

    @Test
    fun reconnectDropsTheLastActionAndRevokeFailsAuth() {
        val dir = Files.createTempDirectory("fsb-bridge").toFile()
        val store = TokenStore(dir)
        store.write(secret = "stored-secret", deviceId = "device-1", expiresAt = 9_000L)
        val client = BridgeClient(store, SafetySupervisor())
        client.noteAction("action-9")
        val replay = client.reconnectPlan()
        assertFalse(replay.any { it.contains("action-9") })
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L), client.backoffMs)
        KillSwitch.revoke(dir) {}
        assertFalse(File(dir, "fsb-device-session").readText().contains("secret="))
        assertFalse(client.reconnectAuth().ok)
        assertFalse(File(dir, "other-session").exists())
    }

    @Test
    fun actionHitsSupervisorBeforeSuccessAndTaskStatusIsNotAbsent() {
        val client = BridgeClient(TokenStore(Files.createTempDirectory("fsb-b2").toFile()), SafetySupervisor())
        val action = client.handle("""{"id":"a1","type":"mcp:execute-action","payload":{"tool":"click","confirmed":true}}""")
        assertTrue(client.supervisorSawActionBeforeResult)
        assertFalse(action.success)
        val complete = client.handle("""{"id":"t1","type":"mcp:task-status","payload":{"tool":"complete_task"}}""")
        assertNotEquals("TOOL_ABSENT", complete.errorCode)
        val missing = client.handle("""{"id":"t2","type":"mcp:execute-action","payload":{"tool":"get_task_status"}}""")
        assertEquals("TOOL_ABSENT", missing.errorCode)
        val run = client.handle("""{"id":"t3","type":"mcp:execute-action","payload":{"tool":"run_task"}}""")
        assertEquals("TOOL_ABSENT", run.errorCode)
        for (type in listOf("mcp:read-page", "mcp:get-dom", "mcp:get-tabs", "mcp:capture-screenshot")) {
            val result = client.handle("""{"id":"r","type":"$type","payload":{}}""")
            assertNotEquals("TOOL_ABSENT", result.errorCode)
        }
    }

    @Test
    fun anAllowedActionUsesTheInstalledHandler() {
        val client = BridgeClient(TokenStore(Files.createTempDirectory("fsb-b3").toFile()), SafetySupervisor())
        client.actionHandler = { raw ->
            HandleResult(success = true, errorCode = null, payload = mapOf("tool" to "scroll"))
        }
        val result = client.handle("""{"id":"a2","type":"mcp:execute-action","payload":{"tool":"scroll","params":{"direction":"down"}}}""")
        assertTrue(result.success)
        assertNotEquals("not-ready", result.errorCode)
    }

    private fun qr(exp: Long, dial: String, purpose: String): String {
        return """{"v":1,"purpose":"$purpose","token":"tok-$exp","exp":$exp,"dial":"$dial"}"""
    }
}
