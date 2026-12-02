package com.fullselfbrowsing.phone.project

import com.fullselfbrowsing.phone.safety.DataMark
import com.fullselfbrowsing.phone.safety.MaskNode
import com.fullselfbrowsing.phone.safety.PasswordMask
import com.fullselfbrowsing.phone.safety.TypedSecrets

object DomProjector {
    fun project(nodes: List<UiNode>, cap: Int, secrets: TypedSecrets = TypedSecrets()): String {
        val limited = nodes.take(cap)
        val otpContext = limited.any { node ->
            PasswordMask.matchesOtp(MaskNode(node.text, node.hint, node.contentDescription))
        }
        val body = limited.joinToString(",") { node ->
            val masked = PasswordMask.maskNode(node, secrets, otpContext)
            """{"elementId":"${json(node.resourceId)}","type":"node","text":"${json(masked.text)}","position":"0,0","interactionState":"enabled","accessibilityName":"${json(masked.contentDescription)}","implicitRole":"text","selectors":[]}"""
        }
        return DataMark.wrap("[$body]")
    }

    fun cap(raw: String): Int {
        val values = Regex(""""maxElements"\s*:\s*(\d+)""")
            .findAll(raw)
            .map { it.groupValues[1].toInt() }
            .filter { it > 0 }
            .toList()
        return if (values.isEmpty()) 2000 else values.min()
    }

    private fun json(value: String): String {
        val safe = DataMark.neutralize(value)
        return buildString {
            for (ch in safe) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> append(ch)
                }
            }
        }
    }
}
