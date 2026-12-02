package com.fullselfbrowsing.phone.act

object Verifier {
    fun diff(before: String, after: String): ChangeReport {
        val changed = before != after
        return ChangeReport(
            hadEffect = changed,
            fields = mapOf(
                "url" to "",
                "dialogs_opened" to emptyList<String>(),
                "nodes_added" to if (changed) listOf("changed") else emptyList(),
                "nodes_removed" to emptyList<String>(),
                "attrs_changed" to emptyList<String>(),
                "inputs_changed" to if (changed) listOf("text") else emptyList(),
                "focus_shift" to false,
                "cross_origin" to false,
            ),
        )
    }
}

data class ChangeReport(
    val hadEffect: Boolean,
    val fields: Map<String, Any?>,
)
