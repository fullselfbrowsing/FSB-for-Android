package com.fullselfbrowsing.phone.project

import com.fullselfbrowsing.phone.safety.DataMark
import com.fullselfbrowsing.phone.safety.MaskNode
import com.fullselfbrowsing.phone.safety.PasswordMask
import com.fullselfbrowsing.phone.safety.TypedSecrets

class Projector(
    private val refs: RefTable = RefTable(),
    private val secrets: TypedSecrets = TypedSecrets(),
) {
    val logSink = StringBuilder()

    fun project(fixture: Fixture, charCap: Int = 12_000, elementCap: Int = 80): SnapshotResult {
        val kept = fixture.nodes.filter { WindowFilter.keep(it.copy(packageName = it.packageName.ifBlank { fixture.packageName })) }
        val regions = linkedMapOf(
            "Dialog" to ArrayList<String>(),
            "Navigation" to ArrayList<String>(),
            "Header" to ArrayList<String>(),
            "Main Content" to ArrayList<String>(),
            "Sidebar" to ArrayList<String>(),
            "Footer" to ArrayList<String>(),
        )
        var keyboard = "hidden"
        var elements = 0
        var focused = "none"
        var scroll = "none"
        fun walk(node: UiNode, otpContext: Boolean = false) {
            val stamped = node.copy(packageName = node.packageName.ifBlank { fixture.packageName })
            if (!WindowFilter.keep(stamped)) return
            if (stamped.scrollable) scroll = "scrollable"
            if (stamped.focused) focused = secrets.redactVault(stamped.resourceId.ifBlank { stamped.className })
            if (isKeyboard(stamped)) {
                keyboard = "visible"
                return
            }
            val selfOtp = PasswordMask.matchesOtp(
                MaskNode(stamped.text, stamped.hint, stamped.contentDescription),
            )
            val childOtp = otpContext || selfOtp || stamped.children.any { child ->
                PasswordMask.matchesOtp(MaskNode(child.text, child.hint, child.contentDescription))
            }
            if (elements < elementCap.coerceAtMost(250)) {
                val masked = PasswordMask.maskNode(stamped, secrets, childOtp)
                val ref = refs.assign(stamped)
                elements += 1
                val role = role(stamped)
                val label = masked.text.ifBlank { masked.contentDescription }.ifBlank { role }
                val passwordMark = if (stamped.password) " [password]" else ""
                regions.getValue(region(stamped)).add("`$ref` $role \"$label\"$passwordMark")
            }
            stamped.children.forEach { walk(it, childOtp) }
        }
        refs.publish(kept)
        kept.forEach { walk(it) }
        val app = secrets.redactVault(fixture.packageName)
        val label = secrets.redactVault(fixture.appLabel)
        val activity = secrets.redactVault(fixture.activity)
        val header = buildString {
            append("# ").append(label.ifBlank { app }).append('\n')
            append("> App: ").append(app)
            append(" (").append(label).append(")")
            append(" | Activity: ").append(activity)
            append(" | Scroll: ").append(scroll)
            append(" | Keyboard: ").append(keyboard)
            append(" | Viewport: ").append(fixture.viewport.ifBlank { "unknown" })
            append(" | Focus: ").append(focused)
            append('\n')
        }
        val body = buildString {
            append(header)
            for ((name, lines) in regions) {
                append("\n## ").append(name).append('\n')
                if (lines.isEmpty()) append("(none)\n") else lines.forEach { append(it).append('\n') }
            }
            append("\n## Keyboard\n")
            append(keyboard).append('\n')
        }
        val limited = if (body.length > charCap.coerceAtMost(32_000)) {
            header + "\n[truncated]\n"
        } else {
            body
        }
        logSink.append("elements=").append(elements)
        return SnapshotResult(
            success = true,
            tool = "get_page_snapshot",
            snapshot = DataMark.wrap(limited),
            elementCount = elements,
            url = "app://$app/$activity",
            tabId = fixture.windowId.toString(),
        )
    }

    private fun region(node: UiNode): String {
        val blob = (node.className + " " + node.resourceId).lowercase()
        return when {
            blob.contains("dialog") -> "Dialog"
            blob.contains("navigation") || blob.contains("nav") -> "Navigation"
            blob.contains("header") || blob.contains("toolbar") -> "Header"
            blob.contains("sidebar") -> "Sidebar"
            blob.contains("footer") -> "Footer"
            else -> "Main Content"
        }
    }

    private fun isKeyboard(node: UiNode): Boolean {
        val blob = node.className.lowercase()
        return blob.contains("keyboard") || blob.contains("inputmethod")
    }

    private fun role(node: UiNode): String {
        val name = node.className.substringAfterLast('.')
        return when {
            name == "EditText" -> "textbox"
            name == "Button" || name == "ImageButton" -> "button"
            name == "CheckBox" -> "checkbox"
            name == "Switch" -> "switch"
            name == "RadioButton" -> "radio"
            name == "Spinner" -> "combobox"
            name == "SeekBar" -> "slider"
            name == "TextView" && node.clickable -> "button"
            else -> "text"
        }
    }
}
