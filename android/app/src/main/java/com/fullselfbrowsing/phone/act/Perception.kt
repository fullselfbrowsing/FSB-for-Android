package com.fullselfbrowsing.phone.act

import com.fullselfbrowsing.phone.bridge.EnvelopeCodec
import com.fullselfbrowsing.phone.project.DomProjector
import com.fullselfbrowsing.phone.project.Fixture
import com.fullselfbrowsing.phone.project.Projector
import com.fullselfbrowsing.phone.record.SessionRecorder
import com.fullselfbrowsing.phone.safety.NoGoList
import com.fullselfbrowsing.phone.safety.PhoneAction
import com.fullselfbrowsing.phone.safety.SafetySupervisor
import com.fullselfbrowsing.phone.safety.TypedSecrets

class Perception(
    val supervisor: SafetySupervisor,
    private val fixture: Fixture,
    val projector: Projector = Projector(),
    val recorder: SessionRecorder = SessionRecorder(),
    private val live: (() -> Fixture)? = null,
    private val secrets: TypedSecrets = TypedSecrets(),
) {
    var captures: Int = 0
    var secure: Boolean = false
    var intervalError: Boolean = false
    var passwordVisible: Boolean = false
    var packageName: String = fixture.packageName
    var captureSink: (() -> String?)? = null
    var beforeCapture: () -> Unit = {}
    var sheetVisible: () -> Boolean = { false }
    var screenGuard: (Fixture) -> String? = { null }

    fun handle(raw: String): PerceptionResult {
        val type = EnvelopeCodec.field(raw, "type") ?: ""
        val tool = EnvelopeCodec.field(raw, "tool") ?: ""
        if (type == "mcp:start-visual-session" || type == "mcp:end-visual-session") {
            return PerceptionResult(success = false, errorCode = "TOOL_REMOVED", text = "")
        }
        if (tool == "get_task_status" || tool in SafetySupervisor.ABSENT_TOOLS) {
            return PerceptionResult(success = false, errorCode = "TOOL_ABSENT", text = "")
        }
        if (type == "mcp:task-status") {
            val closed = recorder.close(tool)
            return PerceptionResult(
                success = closed.success,
                errorCode = null,
                status = closed.status,
                text = closed.status,
            )
        }
        val current = live?.invoke() ?: fixture
        screenGuard(current)?.let { return PerceptionResult(false, "", errorCode = it) }
        if (type == "mcp:get-dom") {
            val cap = DomProjector.cap(raw)
            val text = DomProjector.project(current.nodes, cap, secrets)
            return PerceptionResult(success = true, text = text, elementCount = minOf(current.nodes.size, cap), cap = cap)
        }
        if (type == "mcp:capture-screenshot" || tool == "capture_screenshot") {
            return capture(raw)
        }
        val projected = projector.project(current)
        return PerceptionResult(success = true, text = projected.snapshot, image = null)
    }

    private fun capture(raw: String): PerceptionResult {
        beforeCapture()
        if (sheetVisible()) {
            return PerceptionResult(success = false, errorCode = "capture_refused", text = "")
        }
        val decision = supervisor.decide(PhoneAction(tool = "capture_screenshot", packageName = packageName))
        if (!decision.success) {
            return PerceptionResult(success = false, errorCode = decision.code, text = "")
        }
        if (secure || passwordVisible || NoGoList.refuses(packageName)) {
            return PerceptionResult(success = false, errorCode = "capture_refused", text = "")
        }
        val explicit = raw.contains("mcp:capture-screenshot") || raw.contains("capture_screenshot")
        if (!ScreenshotPolicy.shouldCapture(interactive = 0, expectedAbsent = false, unchanged = false, explicit = explicit)) {
            return PerceptionResult(success = false, errorCode = "capture_refused", text = "")
        }
        val image = captureSink?.invoke()
        if (captureSink != null && image == null) {
            return PerceptionResult(success = false, errorCode = "capture_refused", text = "")
        }
        captures += 1
        if (intervalError) {
            intervalError = false
            captures += 1
            captureSink?.invoke()
        }
        return PerceptionResult(
            success = true,
            text = "",
            image = image ?: "jpeg",
            mimeType = "image/jpeg",
        )
    }
}

data class PerceptionResult(
    val success: Boolean,
    val text: String,
    val errorCode: String? = null,
    val status: String? = null,
    val image: String? = null,
    val mimeType: String? = null,
    val elementCount: Int = 0,
    val cap: Int = 0,
)
