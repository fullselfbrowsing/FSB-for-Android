package com.fullselfbrowsing.phone.record

import android.os.Handler
import android.os.Looper
import com.fullselfbrowsing.phone.bridge.BridgeClient
import com.fullselfbrowsing.phone.bridge.EnvelopeCodec
import com.fullselfbrowsing.phone.bridge.HandleResult
import com.fullselfbrowsing.phone.safety.ConfirmationGate
import com.fullselfbrowsing.phone.safety.DataMark
import org.json.JSONObject

internal class RecordingTools(
    private val journal: ReplayJournal,
    private val gate: ConfirmationGate,
    private val bridge: () -> BridgeClient,
    private val foreground: () -> String,
    private val blocked: () -> Boolean,
    private val paused: () -> Boolean,
    private val showGate: () -> Unit,
    private val progress: (String) -> Unit = {},
    private val perform: (ReplayStep, () -> Boolean) -> Boolean,
) {
    private val approval = ReplayApproval(gate)
    private val main = Handler(Looper.getMainLooper())
    val busy get() = approval.busy

    @Volatile private var localRequestId: String? = null

    fun reviewFromPhone(id: String): HandleResult {
        if (blocked() || gate.isPending || busy) return fail("recording_unavailable")
        val callId = java.util.UUID.randomUUID().toString()
        localRequestId = callId
        return request(id, callId).also { if (!it.hold) localRequestId = null }
    }

    private fun reply(request: ReplayRequest, result: HandleResult) {
        if (request.requestId == localRequestId) localRequestId = null
        else bridge().sendResult(request.requestId, result, request.generation)
    }

    fun handle(raw: String): HandleResult? {
        val type = EnvelopeCodec.field(raw, "type")
        if (type !in tools) return null
        if (blocked()) return fail("recording_unavailable")
        if (gate.isPending) return fail("confirmation_pending")
        val frame = runCatching { JSONObject(raw) }.getOrNull() ?: return fail("invalid_arguments")
        val payload = frame.optJSONObject("payload") ?: return fail("invalid_arguments")
        val id = payload.optString("sessionId")
        return when (type) {
            "mcp:list-sessions" -> ok(mapOf("sessions" to journal.list(payload.optInt("limit", 30))))
            "mcp:get-session" -> {
                val detail = journal.detail(id) ?: return fail("session_not_found")
                if (payload.optString("format") == "text") {
                    val text = journal.logs(id, 200).orEmpty().joinToString("\n") { it["text"].toString() }
                    ok(mapOf("text" to text))
                } else ok(mapOf("session" to detail, "final" to true))
            }
            "mcp:get-logs" -> {
                val logs = journal.logs(id.ifBlank { null }, payload.optInt("count", 50))
                    ?: return fail("session_not_found")
                ok(mapOf("logs" to logs))
            }
            "mcp:get-session-replay" -> {
                val session = journal.signed(id) ?: return fail("replay_integrity_unavailable")
                ok(session.wire)
            }
            else -> request(id, frame.optString("id"))
        }
    }

    private fun request(id: String, callId: String): HandleResult {
        if (paused()) return fail("paused")
        if (callId.isBlank()) return fail("invalid_arguments")
        val session = journal.signed(id) ?: return fail("replay_integrity_unavailable")
        val pkg = foreground()
        val request = approval.stage(session, callId, pkg, bridge().connectionGeneration)
            ?: return fail("confirmation_pending")
        val preview = session.steps.mapIndexed { index, step ->
            val description = step.summary.removePrefix(DataMark.PREFIX).removeSuffix(DataMark.SUFFIX)
            val manual = if (step.automatic) "" else " (manual)"
            "${index + 1}. ${step.packageName}: $description$manual"
        }.joinToString("\n")
        gate.open(ReplayApproval.TOOL, request.foregroundPackage, session.hash,
            "Review the recorded actions. Replay stops at the first manual step.\n\n$preview")
        main.post {
            if (gate.pendingTool == ReplayApproval.TOOL) {
                runCatching { showGate() }.onFailure { gate.resolve(false) }
            }
        }
        main.postDelayed({
            if (approval.isPending(request) && gate.pendingTool == ReplayApproval.TOOL) gate.resolve(false)
        }, ReplayApproval.REQUEST_MS)
        return HandleResult(false, null, hold = true)
    }

    fun resolve(approved: Boolean): Boolean {
        if (!approval.busy) return false
        val resolution = approval.resolve(approved) ?: return true
        val request = resolution.request
        if (!resolution.approved) {
            reply(request, fail("replay_not_approved"))
            return true
        }
        Thread({ execute(request) }, "fsb-replay").start()
        return true
    }

    fun cancel() {
        approval.cancel()
        main.post {
            if (!approval.busy && gate.pendingTool == ReplayApproval.TOOL) gate.resolve(false)
        }
    }

    private fun execute(request: ReplayRequest) {
        fun allowed() = approval.canContinue(request, bridge().connectionGeneration) && !blocked() && !paused()
        var completed = 0
        val result = try {
            val steps = request.session.steps
            while (completed < steps.size && allowed()) {
                val step = steps[completed]
                progress("Replay · Step ${completed + 1} of ${steps.size}")
                if (!step.automatic || !perform(step, ::allowed)) break
                completed += 1
            }
            val status = mapOf("sessionId" to request.session.id, "completedSteps" to completed)
            when {
                completed == steps.size -> ok(status + ("status" to "completed"))
                !allowed() -> HandleResult(false, "replay_interrupted", status)
                else -> HandleResult(false, "manual_entry_required", status)
            }
        } catch (_: Exception) {
            HandleResult(false, "replay_interrupted", mapOf("completedSteps" to completed))
        }
        if (bridge().connectionGeneration == request.generation) progress(when {
            result.success -> "Replay complete"
            result.errorCode == "manual_entry_required" -> "Replay stopped · Continue on the phone"
            else -> "Replay interrupted"
        })
        approval.finish(request)
        reply(request, result)
    }

    companion object {
        private val tools = setOf("mcp:list-sessions", "mcp:get-session", "mcp:get-session-replay", "mcp:replay-session", "mcp:get-logs")
        private fun ok(payload: Map<String, Any?>) = HandleResult(true, null, payload)
        private fun fail(code: String) = HandleResult(false, code)
    }
}
