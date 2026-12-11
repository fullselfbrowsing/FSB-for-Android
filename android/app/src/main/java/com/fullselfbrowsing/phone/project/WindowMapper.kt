package com.fullselfbrowsing.phone.project

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

object WindowMapper {
    fun capture(service: AccessibilityService): List<UiNode> {
        val windows = service.getWindows() ?: return emptyList()
        return map(windows)
    }

    fun map(windows: List<AccessibilityWindowInfo>): List<UiNode> {
        val budget = CaptureBudget()
        val mapped = ArrayList<UiNode>()
        for (window in windows) {
            val root = window.root ?: continue
            try {
                if (!budget.includeRoot(root.packageName?.toString().orEmpty(), window.type)) continue
                mapped.add(copy(root, window, budget, 0))
            } finally {
                root.recycle()
            }
        }
        return mapped
    }

    fun identity(node: AccessibilityNodeInfo, windowId: Int, windowType: Int): UiNode {
        val bounds = android.graphics.Rect()
        node.getBoundsInScreen(bounds)
        return UiNode(
            windowId = windowId,
            className = node.className?.toString().orEmpty(),
            resourceId = node.viewIdResourceName.orEmpty(),
            text = node.text?.toString().orEmpty(),
            hint = if (Build.VERSION.SDK_INT >= 26) node.hintText?.toString().orEmpty() else "",
            contentDescription = node.contentDescription?.toString().orEmpty(),
            uniqueId = if (Build.VERSION.SDK_INT >= 33) node.uniqueId else null,
            bounds = Bounds(bounds.left, bounds.top, bounds.right, bounds.bottom),
            enabled = node.isEnabled,
            clickable = node.isClickable,
            checkable = node.isCheckable,
            checked = node.isChecked,
            focused = node.isFocused,
            password = node.isPassword,
            editable = node.isEditable,
            scrollable = node.isScrollable,
            selected = node.isSelected,
            visible = node.isVisibleToUser,
            packageName = node.packageName?.toString().orEmpty(),
            windowType = windowType,
        )
    }

    internal class CaptureLimit : RuntimeException()
    internal class CaptureBudget {
        private var remaining = MAX_SCREEN_NODES

        fun includeRoot(pkg: String, windowType: Int): Boolean {
            if (!WindowFilter.keep(pkg, windowType)) return false
            visit(0)
            return true
        }

        fun visit(depth: Int) {
            if (remaining == 0 || depth > 128) throw CaptureLimit()
            remaining--
        }
    }

    private fun copy(node: AccessibilityNodeInfo, window: AccessibilityWindowInfo, budget: CaptureBudget, depth: Int): UiNode {
        val children = ArrayList<UiNode>()
        for (index in 0 until node.childCount) {
            budget.visit(depth + 1)
            val child = node.getChild(index) ?: continue
            try {
                children.add(copy(child, window, budget, depth + 1))
            } finally {
                child.recycle()
            }
        }
        return identity(node, window.id, window.type).copy(children = children)
    }
}
