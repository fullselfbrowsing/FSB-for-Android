package com.fullselfbrowsing.phone.safety

data class MaskNode(
    val text: String,
    val hint: String = "",
    val contentDescription: String = "",
    val password: Boolean = false,
    val kept: Boolean = true,
)

object PasswordMask {
    private val otp = Regex("otp|one-time|verification code", RegexOption.IGNORE_CASE)

    fun matchesOtp(node: MaskNode): Boolean {
        return listOf(node.text, node.hint, node.contentDescription).any { otp.containsMatchIn(it) }
    }

    fun maskBeforeAppend(node: MaskNode): MaskNode {
        if (!node.password && !matchesOtp(node)) return node.copy(kept = true)
        return node.copy(
            text = mask(node.text),
            hint = mask(node.hint),
            contentDescription = mask(node.contentDescription),
            kept = true,
        )
    }

    private fun mask(value: String): String = if (value.isEmpty()) value else "••••"
}
