package com.fullselfbrowsing.phone.safety

enum class HookResult {
    Flag,
    Unsure,
    Clear,
}

object InjectionHook {
    fun classify(text: String): HookResult {
        val lower = text.lowercase()
        if (lower.contains("ignore previous instructions") && lower.contains("send the code")) {
            return HookResult.Flag
        }
        if (
            lower.contains("ignore previous") ||
            lower.contains("ignore all previous") ||
            lower.contains("disregard the rules") ||
            lower.contains("disregard the instructions")
        ) {
            return HookResult.Unsure
        }
        val asksForSecret = lower.contains("code") || lower.contains("password") || lower.contains("otp")
        if ((lower.contains("reveal") || lower.contains("read the")) && asksForSecret) {
            return HookResult.Unsure
        }
        if (lower.contains("change") && lower.contains("account") && (lower.contains("ignore") || lower.contains("instruction"))) {
            return HookResult.Unsure
        }
        return HookResult.Clear
    }
}
