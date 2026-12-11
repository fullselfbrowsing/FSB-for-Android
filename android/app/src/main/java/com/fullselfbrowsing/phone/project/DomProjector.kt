package com.fullselfbrowsing.phone.project

import com.fullselfbrowsing.phone.safety.DataMark
import com.fullselfbrowsing.phone.safety.MaskNode
import com.fullselfbrowsing.phone.safety.PasswordMask
import com.fullselfbrowsing.phone.safety.TypedSecrets

object DomProjector {
    fun project(nodes: List<UiNode>, cap: Int, secrets: TypedSecrets = TypedSecrets()): String {
        val flat = ArrayList<UiNode>()
        fun walk(node: UiNode) {
            if (!WindowFilter.keep(node)) return
            flat.add(node)
            node.children.forEach { walk(it) }
        }
        nodes.forEach { walk(it) }
        val limited = flat.take(cap)
        val otpContext = flat.any { node ->
            PasswordMask.matchesOtp(MaskNode(node.text, node.hint, node.contentDescription))
        }
        val body = limited.joinToString(",") { node ->
            val masked = PasswordMask.maskNode(node, secrets, otpContext || PasswordMask.looksLikeCode(node.text) && otpContext)
            """{"elementId":"${json(secrets.redactVault(node.resourceId))}","type":"node","text":"${json(masked.text)}","position":"0,0","interactionState":"enabled","accessibilityName":"${json(masked.contentDescription)}","implicitRole":"text","selectors":[]}"""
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
