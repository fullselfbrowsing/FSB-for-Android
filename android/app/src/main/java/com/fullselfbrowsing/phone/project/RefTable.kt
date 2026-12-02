package com.fullselfbrowsing.phone.project

import com.fullselfbrowsing.phone.safety.MaskNode
import com.fullselfbrowsing.phone.safety.PasswordMask

class RefTable {
    private val keyToRef = LinkedHashMap<String, String>()
    private val refToKey = LinkedHashMap<String, String>()
    private var liveKeys: Set<String>? = null
    private var next = 1

    fun assign(node: UiNode): String {
        val key = primaryKey(node)
        val existing = keyToRef[key]
        if (existing != null) return existing
        val ref = "e$next"
        next += 1
        keyToRef[key] = ref
        refToKey[ref] = key
        return ref
    }

    fun publish(nodes: List<UiNode>) {
        val keys = HashSet<String>()
        fun walk(node: UiNode) {
            keys.add(primaryKey(node))
            node.children.forEach { walk(it) }
        }
        nodes.forEach { walk(it) }
        liveKeys = keys
    }

    fun resolve(ref: String, sink: () -> Unit = {}): String {
        val key = refToKey[ref] ?: return "refStale"
        val live = liveKeys
        if (live != null && key !in live) return "refStale"
        return ref
    }

    fun keyFor(ref: String): String? {
        val key = refToKey[ref] ?: return null
        val live = liveKeys
        if (live != null && key !in live) return null
        return key
    }

    fun primaryKey(node: UiNode): String {
        val unique = node.uniqueId
        if (!unique.isNullOrBlank()) return "uid:$unique"
        val secret = node.password || PasswordMask.matchesOtp(
            MaskNode(node.text, node.hint, node.contentDescription),
        )
        val text = if (secret) "" else normalize(node.text.ifBlank { node.contentDescription })
        return "${node.windowId}|${node.resourceId}|${node.className}|$text"
    }

    private fun normalize(value: String): String {
        return value.trim().replace(Regex("\\s+"), " ").lowercase()
    }
}
