package com.fullselfbrowsing.phone.project

import com.fullselfbrowsing.phone.safety.DataMark
import com.fullselfbrowsing.phone.safety.MaskNode
import com.fullselfbrowsing.phone.safety.PasswordMask

object DomProjector {
    fun project(nodes: List<UiNode>, cap: Int): String {
        val limited = nodes.take(cap)
        val body = limited.joinToString(",") { node ->
            val masked = PasswordMask.maskBeforeAppend(
                MaskNode(node.text, node.hint, node.contentDescription, node.password),
            )
            """{"elementId":"${node.resourceId}","type":"node","text":"${masked.text}","position":"0,0","interactionState":"enabled","accessibilityName":"${masked.contentDescription}","implicitRole":"text","selectors":[]}"""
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
}
