package com.fullselfbrowsing.phone.act

import com.fullselfbrowsing.phone.bridge.EnvelopeCodec
import com.fullselfbrowsing.phone.indicator.OverlayBadge
import com.fullselfbrowsing.phone.project.RefTable
import com.fullselfbrowsing.phone.safety.PhoneAction
import com.fullselfbrowsing.phone.safety.SafetySupervisor

class ActionExecutor(
    private val supervisor: SafetySupervisor,
    private val sink: GestureSink,
    private val refs: RefTable,
    private val badge: OverlayBadge,
    private val sdk: Int,
    private val tree: () -> String,
) {
    val logSink = StringBuilder()
    private var watch = StuckWatch()
    private var lastTool = ""

    fun execute(raw: String): ActionResult {
        val tool = EnvelopeCodec.field(raw, "tool") ?: ""
        val ref = EnvelopeCodec.field(raw, "ref")
        val decision = supervisor.decide(PhoneAction(tool = tool, frameType = "mcp:execute-action"))
        if (!decision.success) {
            badge.clearActing()
            return ActionResult(success = false, errorCode = decision.code, tool = tool)
        }
        if (needsRef(tool) && refs.resolve(ref ?: "") == "refStale") {
            badge.clearActing()
            return ActionResult(success = false, errorCode = "refStale", tool = tool)
        }
        if (tool != lastTool) {
            watch = StuckWatch()
            lastTool = tool
        }
        val stuck = watch.note(tree())
        if (stuck == "force-stop" || stuck == "stuck") {
            badge.clearActing()
            return ActionResult(success = false, errorCode = stuck, tool = tool)
        }
        badge.setActing()
        val before = tree()
        val dispatched = dispatch(tool, raw)
        val after = tree()
        badge.clearActing()
        val report = Verifier.diff(before, after)
        logSink.append("tool=").append(tool)
        return dispatched.copy(
            hadEffect = report.hadEffect,
            changeReport = report.fields,
        )
    }

    private fun dispatch(tool: String, raw: String): ActionResult {
        val text = EnvelopeCodec.field(raw, "text") ?: ""
        return when (tool) {
            "click", "toggleCheckbox" -> {
                sink.click()
                ok(tool)
            }
            "doubleClick" -> {
                sink.tapCentre()
                sink.tapCentre()
                ok(tool)
            }
            "cdpClickAndHold" -> {
                sink.longClick()
                ok(tool)
            }
            "type", "clearInput", "cdpInsertText" -> writeText(tool, if (tool == "clearInput") "" else text)
            "pressEnter" -> {
                sink.editorAction()
                ok(tool)
            }
            "focus" -> {
                sink.focus()
                ok(tool)
            }
            "selectTextRange" -> {
                val start = EnvelopeCodec.field(raw, "startOffset")?.toIntOrNull() ?: 0
                val end = EnvelopeCodec.field(raw, "endOffset")?.toIntOrNull() ?: 0
                sink.setSelection(start, end)
                ok(tool)
            }
            "scroll" -> {
                sink.scroll(EnvelopeCodec.field(raw, "direction") != "up")
                ok(tool)
            }
            "back" -> {
                sink.globalBack()
                ok(tool, status = "sent")
            }
            "go_back" -> {
                sink.globalBack()
                ok(tool, status = "navigated")
            }
            else -> ActionResult(success = false, errorCode = "not-ready", tool = tool, status = "not-ready")
        }
    }

    private fun writeText(tool: String, text: String): ActionResult {
        if (sink.setText(text)) return ok(tool)
        if (sdk >= 33) {
            sink.imeCommit(text)
            return ok(tool)
        }
        return ActionResult(success = false, errorCode = "ime_unavailable", tool = tool)
    }

    private fun needsRef(tool: String): Boolean = tool in REF_KEYED

    private fun ok(tool: String, status: String = "ok"): ActionResult {
        return ActionResult(success = true, tool = tool, status = status)
    }

    companion object {
        private val REF_KEYED = setOf(
            "click",
            "doubleClick",
            "type",
            "clearInput",
            "toggleCheckbox",
            "focus",
            "selectTextRange",
        )
    }
}

data class ActionResult(
    val success: Boolean,
    val errorCode: String? = null,
    val tool: String = "",
    val status: String? = null,
    val hadEffect: Boolean = false,
    val changeReport: Map<String, Any?>? = null,
)
