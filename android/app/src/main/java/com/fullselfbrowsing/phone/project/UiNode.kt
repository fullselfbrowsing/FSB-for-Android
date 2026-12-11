package com.fullselfbrowsing.phone.project

internal const val MAX_SCREEN_NODES = 4_096

data class Bounds(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
)

data class UiNode(
    val windowId: Int = 0,
    val className: String = "",
    val resourceId: String = "",
    val text: String = "",
    val hint: String = "",
    val contentDescription: String = "",
    val uniqueId: String? = null,
    val bounds: Bounds = Bounds(),
    val enabled: Boolean = true,
    val clickable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val focused: Boolean = false,
    val password: Boolean = false,
    val scrollable: Boolean = false,
    val selected: Boolean = false,
    val visible: Boolean = true,
    val children: List<UiNode> = emptyList(),
    val packageName: String = "",
    val windowType: Int = 1,
    val editable: Boolean = false,
)

data class Fixture(
    val nodes: List<UiNode>,
    val packageName: String,
    val appLabel: String,
    val activity: String,
    val viewport: String = "",
    val windowId: Int = 0,
)

data class SnapshotResult(
    val success: Boolean,
    val tool: String,
    val snapshot: String,
    val elementCount: Int,
    val url: String,
    val tabId: String,
)
