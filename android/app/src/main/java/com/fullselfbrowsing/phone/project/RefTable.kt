package com.fullselfbrowsing.phone.project

class RefTable {
    private val keyToRef = LinkedHashMap<String, String>()
    private val refToKey = LinkedHashMap<String, String>()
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

    fun resolve(ref: String, sink: () -> Unit = {}): String {
        if (!refToKey.containsKey(ref)) return "refStale"
        return ref
    }

    fun primaryKey(node: UiNode): String {
        val unique = node.uniqueId
        if (!unique.isNullOrBlank()) return "uid:$unique"
        val text = normalize(node.text.ifBlank { node.contentDescription })
        return "${node.windowId}|${node.resourceId}|${node.className}|$text"
    }

    private fun normalize(value: String): String {
        return value.trim().replace(Regex("\\s+"), " ").lowercase()
    }
}
