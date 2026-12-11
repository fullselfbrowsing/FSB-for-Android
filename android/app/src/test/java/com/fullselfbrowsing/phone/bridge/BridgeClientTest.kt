package com.fullselfbrowsing.phone.bridge

import com.fullselfbrowsing.phone.act.ActionExecutor
import com.fullselfbrowsing.phone.act.AdaptedSink
import com.fullselfbrowsing.phone.indicator.OverlayBadge
import com.fullselfbrowsing.phone.project.RefTable
import com.fullselfbrowsing.phone.indicator.KillSwitch
import com.fullselfbrowsing.phone.safety.SafetySupervisor
import okhttp3.Request
import okhttp3.WebSocket
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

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
        val relay = PairingPayload.parse(qr(now + 1_000L, "wss://fsb-server.fly.dev/device", "fsb-device-relay", "agent.example"), now)
        assertTrue(relay.ok)
        assertEquals("agent.example", relay.displayName)
        assertFalse(PairingPayload.parse(qr(now + 1_000L, "ws://fsb-server.fly.dev/device", "fsb-device-relay"), now).ok)
        assertFalse(PairingPayload.parse(qr(now + 1_000L, "wss://fsb-server.fly.dev/device", "fsb-device-pair"), now).ok)
        assertFalse(PairingPayload.parse(qr(now + 1_000L, "ws://127.0.0.1:7225", "fsb-device-relay"), now).ok)
        assertTrue(PairingPayload.parse(qr(now + 1_000L, "ws://127.0.0.1:3847/device", "fsb-device-relay"), now).ok)
    }

    @Test
    fun aPendingRelayPairKeepsTheDial() {
        val dir = Files.createTempDirectory("fsb-pending").toFile()
        PendingPair.save(dir, "token-1", "wss://fsb-server.fly.dev/device", "fsb-device-relay", "agent.example")
        val taken = PendingPair.take(dir)
        assertEquals("wss://fsb-server.fly.dev/device", taken?.dial)
        assertEquals("fsb-device-relay", taken?.purpose)
        assertEquals("agent.example", taken?.displayName)
        assertEquals(null, PendingPair.take(dir))
    }

    @Test
    fun pendingConsentIsDiscardedAfterExpiration() {
        val dir = Files.createTempDirectory("fsb-expired-pair").toFile()
        PendingPair.save(dir, "token-2", PairingPayload.LOOPBACK, PairingPayload.PURPOSE, "", exp = 100)
        assertEquals(null, PendingPair.take(dir, now = 101))
        assertEquals(null, PendingPair.take(dir, now = 99))
    }

    @Test
    fun freshPairingUsesTheReviewedDialEvenWithAnOlderBinding() {
        val dir = Files.createTempDirectory("fsb-repair").toFile()
        val store = TokenStore(dir)
        store.write("previous-secret", "previous-device", 9_000L, PairingPayload.LOOPBACK, PairingPayload.PURPOSE)
        val dials = mutableListOf<String>()
        val listeners = mutableListOf<SocketEvents>()
        val fake = object : DeviceSocket {
            override fun open(url: String, origin: String?, firstFrame: String, events: SocketEvents): WebSocket {
                dials.add(url)
                listeners.add(events)
                return TestSocket(url)
            }
        }
        val client = BridgeClient(store, SafetySupervisor(), fake)
        client.pendingDial = PairingPayload.FLY_WSS
        client.sessionPurpose = PairingPayload.RELAY
        try {
            val pairing = client.openPair("fresh-token")
            listeners.single().onMessage(
                pairing,
                """{"id":"pair","type":"device:paired","payload":{"deviceId":"new-device","secret":"new-secret","expiresAt":90000}}""",
            )
            assertEquals(listOf(PairingPayload.FLY_WSS, PairingPayload.FLY_WSS), dials)
            assertEquals(PairingPayload.FLY_WSS, store.readDial())
            assertEquals(PairingPayload.RELAY, store.readPurpose())
        } finally {
            client.shutDown()
        }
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
        val relay = BridgeClient(TokenStore(Files.createTempDirectory("fsb-relay").toFile()), SafetySupervisor())
        var gestured = false
        relay.actionHandler = { _, _ ->
            gestured = true
            HandleResult(success = true, errorCode = null)
        }
        relay.sessionPurpose = PairingPayload.RELAY
        val started = relay.handle("""{"id":"r1","type":"mcp:start-task","payload":{"handle":"task-1"}}""")
        assertNotEquals("TOOL_ABSENT", started.errorCode)
        assertEquals("needs_provider", started.payload["status"])
        assertFalse(started.payload.values.any { it.toString().contains("completed") })
        val status = relay.handle("""{"id":"r2","type":"mcp:execute-action","payload":{"tool":"get_task_status","handle":"task-1"}}""")
        assertEquals("needs_provider", status.payload["status"])
        val stopped = relay.handle("""{"id":"r3","type":"mcp:execute-action","payload":{"tool":"stop_task","handle":"task-1"}}""")
        assertNotEquals("TOOL_ABSENT", stopped.errorCode)
        assertEquals("stopped", stopped.payload["status"])
        assertEquals("handle_not_found", relay.handle(
            """{"id":"r4","type":"mcp:execute-action","payload":{"tool":"stop_task","handle":"missing"}}""",
        ).errorCode)
        assertFalse(gestured)
        for (type in listOf("mcp:read-page", "mcp:get-dom", "mcp:get-tabs", "mcp:capture-screenshot")) {
            val result = client.handle("""{"id":"r","type":"$type","payload":{}}""")
            assertNotEquals("TOOL_ABSENT", result.errorCode)
        }
    }

    @Test
    fun anAllowedActionUsesTheInstalledHandler() {
        val client = BridgeClient(TokenStore(Files.createTempDirectory("fsb-b3").toFile()), SafetySupervisor())
        client.actionHandler = { _, _ ->
            HandleResult(success = true, errorCode = null, payload = mapOf("tool" to "scroll"))
        }
        val result = client.handle("""{"id":"a2","type":"mcp:execute-action","payload":{"tool":"scroll","params":{"direction":"down"}}}""")
        assertTrue(result.success)
        assertNotEquals("not-ready", result.errorCode)
    }

    @Test
    fun executorSideConfirmationIsPresentedOnce() {
        val supervisor = SafetySupervisor()
        val client = BridgeClient(TokenStore(Files.createTempDirectory("fsb-gate").toFile()), supervisor)
        var shown = 0
        client.onConfirmation = { shown++ }
        client.actionHandler = { _, _ ->
            supervisor.gate.open("cdpClickAt")
            HandleResult(false, "confirmation_pending")
        }
        val raw = """{"id":"native-gate","type":"mcp:execute-action","payload":{"tool":"cdpClickAt"}}"""
        assertTrue(client.handle(raw).hold)
        assertFalse(client.handle(raw).hold)
        assertEquals(1, shown)
    }

    @Test fun replayArgumentsDecodeAndroidEscapedSlashes() {
        val frame = """{"type":"mcp:execute-action","payload":{"tool":"navigate","params":{"url":"app:\/\/com.example.notes"}}}"""
        assertEquals("app://com.example.notes", EnvelopeCodec.field(frame, "url"))
    }

    @Test fun replacementEndsPreviousSessionExactlyOnceAndInvalidatesItsApprovals() {
        val listeners = mutableListOf<SocketEvents>()
        val sockets = object : DeviceSocket {
            override fun open(url: String, origin: String?, firstFrame: String, events: SocketEvents): WebSocket {
                listeners += events
                return TestSocket(url)
            }
        }
        val client = BridgeClient(TokenStore(Files.createTempDirectory("fsb-session").toFile()), SafetySupervisor(), sockets)
        var cleanups = 0
        client.onDisconnected = { cleanups++ }
        try {
            val old = client.openAuth("one", "secret")
            val generation = client.connectionGeneration
            client.openPair("next")
            listeners.first().onClosed(old)
            assertEquals(1, cleanups)
            assertFalse(client.withSession(generation) { true } == true)
            assertEquals(true, client.withSession(client.connectionGeneration) { true })
        } finally {
            client.shutDown()
        }
    }

    @Test fun disconnectDuringScreenReadPreventsDispatchAfterReconnect() {
        lateinit var listener: SocketEvents
        val sockets = object : DeviceSocket {
            override fun open(url: String, origin: String?, firstFrame: String, events: SocketEvents): WebSocket {
                listener = events
                return TestSocket(url)
            }
        }
        val supervisor = SafetySupervisor()
        val client = BridgeClient(TokenStore(Files.createTempDirectory("fsb-dispatch").toFile()), supervisor, sockets)
        val reading = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val sink = AdaptedSink()
        val executor = ActionExecutor(supervisor, sink, RefTable(), OverlayBadge(), 33, tree = {
            reading.countDown()
            check(resume.await(5, TimeUnit.SECONDS))
            "screen"
        })
        client.actionHandler = { raw, generation ->
            val result = executor.execute(raw) { operation -> client.withSession(generation, operation) }
            HandleResult(result.success, result.errorCode)
        }
        val workers = Executors.newFixedThreadPool(2)
        try {
            val socket = client.openAuth("first", "secret")
            val first = listener
            val frame = """{"id":"tap","type":"mcp:execute-action","payload":{"tool":"cdpClickAt","params":{"x":12,"y":18}}}"""
            val action = workers.submit { first.onMessage(socket, frame) }
            assertTrue(reading.await(2, TimeUnit.SECONDS))
            workers.submit {
                first.onClosed(socket)
                client.openAuth("second", "secret")
            }.get(2, TimeUnit.SECONDS)
            resume.countDown()
            action.get(2, TimeUnit.SECONDS)
            assertEquals(0, sink.strokes)
        } finally {
            resume.countDown()
            workers.shutdownNow()
            client.shutDown()
        }
    }

    private fun qr(exp: Long, dial: String, purpose: String, name: String = ""): String {
        return """{"v":1,"purpose":"$purpose","token":"tok-$exp","exp":$exp,"dial":"$dial","name":"$name"}"""
    }

    private class TestSocket(private val url: String) : WebSocket {
        override fun request(): Request = Request.Builder().url(url).build()
        override fun queueSize(): Long = 0
        override fun send(text: String): Boolean = true
        override fun send(bytes: ByteString): Boolean = true
        override fun close(code: Int, reason: String?): Boolean = true
        override fun cancel() = Unit
    }
}
