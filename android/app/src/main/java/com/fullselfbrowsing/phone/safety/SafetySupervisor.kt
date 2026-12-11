package com.fullselfbrowsing.phone.safety

class SafetySupervisor(
    val gate: ConfirmationGate = ConfirmationGate(),
    val latch: PauseLatch = PauseLatch(),
) {
    @Volatile var selfDisabled: Boolean = false
    @Volatile var onInjectionBlocked: (HookResult) -> Unit = {}

    fun blockInjection(result: HookResult): Boolean {
        if (result == HookResult.Clear) return false
        val notify = synchronized(this) {
            if (selfDisabled) false else {
                selfDisabled = true
                true
            }
        }
        if (notify) onInjectionBlocked(result)
        return true
    }

    fun decide(action: PhoneAction, sink: () -> Unit = {}): Decision {
        val ignoredConfirmed = action.params["confirmed"]
        if (ignoredConfirmed != null) {
            // A model-set confirmed field is not an approval.
        }
        if (action.tool in ABSENT_TOOLS) return Decision.refuse("tool_absent")
        if (selfDisabled) return Decision.refuse("self_disabled")
        val phrase = listOfNotNull(action.nodeLabel, action.params["text"] as? String).joinToString(" ")
        if (blockInjection(InjectionHook.classify(phrase))) return Decision.refuse("screen_injection")
        if (latch.paused && isMutating(action.tool)) return Decision.refuse("paused")
        if (gate.refresh() && isMutating(action.tool)) return Decision.refuse("confirmation_pending")
        if (gate.matches(action.tool, action.packageName, action.ref)) {
            if (action.params["locked"] == true) {
                gate.clearApproval()
                selfDisabled = true
                return Decision.refuse("locked")
            }
            if (action.params["pairingLost"] == true) {
                gate.clearApproval()
                selfDisabled = true
                return Decision.refuse("pairing_lost")
            }
            if (action.packageName != null && NoGoList.refuses(action.packageName)) {
                gate.clearApproval()
                selfDisabled = true
                return Decision.refuse("no_go")
            }
            val approvedNode = action.node
            if (approvedNode != null && isFill(action.tool) && PasswordMask.matchesOtp(approvedNode)) {
                gate.clearApproval()
                return Decision.refuse("otp_refused")
            }
            gate.consumeApproval(action.tool, action.packageName, action.ref)
            if (isMutating(action.tool)) sink()
            return Decision.allow()
        }
        val packageName = action.packageName
        if (packageName != null && NoGoList.refuses(packageName)) {
            selfDisabled = true
            return Decision.refuse("no_go")
        }
        if (action.params["advancedProtection"] == true) {
            selfDisabled = true
            return Decision.refuse("advanced_protection")
        }
        if (action.params["locked"] == true) {
            selfDisabled = true
            return Decision.refuse("locked")
        }
        if (action.params["pairingLost"] == true) {
            selfDisabled = true
            return Decision.refuse("pairing_lost")
        }
        val node = action.node
        if (node != null && isFill(action.tool) && PasswordMask.matchesOtp(node)) {
            return Decision.refuse("otp_refused")
        }
        val effect = action.effect ?: EffectClassifier.classify(action.nodeLabel, action.tool)
        if (effect != Effect.Ordinary) {
            val description = action.confirmationDetails ?: when (effect) {
                Effect.Send -> "Send this message?"
                Effect.Purchase -> "Approve this purchase?"
                Effect.Delete -> "Approve this deletion?"
                Effect.AccountChange -> "Allow this account change?"
                Effect.Install -> "Allow this installation?"
                Effect.PermissionGrant -> "Allow this permission change?"
                else -> "Review the requested action on your phone."
            }
            gate.open(action.tool, action.packageName, action.ref, description)
            return Decision.refuse("confirmation_pending")
        }
        if (isMutating(action.tool)) sink()
        return Decision.allow()
    }

    fun exposesConfirmedParameter(): Boolean = false

    private fun isFill(tool: String): Boolean = tool in FILLS

    private fun isMutating(tool: String): Boolean = tool !in READS

    companion object {
        val ABSENT_TOOLS = setOf(
            "hover",
            "drop_file",
            "upload_file",
            "execute_js",
            "set_attribute",
            "fill_sheet",
            "read_sheet",
            "search",
            "go_forward",
            "refresh",
            "run_task",
            "stop_task",
            "get_task_status",
        )
        private val FILLS = setOf(
            "type_text",
            "insert_text",
            "ime_commit",
            "type",
            "cdpInsertText",
        )
        private val READS = setOf(
            "get_page_snapshot",
            "read_page",
            "get_text",
            "get_attribute",
            "getText",
            "getAttribute",
            "get_dom_snapshot",
            "list_tabs",
        )
    }
}

class PhoneAction(
    val tool: String,
    val frameType: String = "",
    val params: Map<String, Any?> = emptyMap(),
    val packageName: String? = null,
    val nodeLabel: String? = null,
    val node: MaskNode? = null,
    val ref: String? = null,
    val effect: Effect? = null,
    val confirmationDetails: String? = null,
)

class Decision(val code: String, val success: Boolean) {
    companion object {
        fun allow() = Decision("allow", true)
        fun refuse(code: String) = Decision(code, false)
    }
}
