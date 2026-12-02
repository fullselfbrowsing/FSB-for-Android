package com.fullselfbrowsing.phone.project

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.fullselfbrowsing.phone.safety.MaskNode
import com.fullselfbrowsing.phone.safety.PasswordMask

class LiveTree(
    private val service: AccessibilityService,
    private val refs: RefTable,
) {
    fun perform(ref: String?, action: (AccessibilityNodeInfo) -> Boolean): Boolean {
        val key = if (ref.isNullOrBlank()) null else refs.keyFor(ref) ?: return false
        return withRoots { root, windowId, windowType ->
            val node = if (key == null) firstActionable(root) else find(root, windowId, windowType, key)
            if (node == null) {
                false
            } else {
                try {
                    action(node)
                } finally {
                    if (node !== root) node.recycle()
                }
            }
        }
    }

    fun mask(ref: String?): MaskNode? {
        if (ref.isNullOrBlank()) return null
        val key = refs.keyFor(ref) ?: return null
        var found: MaskNode? = null
        withRoots { root, windowId, windowType ->
            val node = find(root, windowId, windowType, key) ?: return@withRoots false
            try {
                val identity = WindowMapper.identity(node, windowId, windowType)
                found = MaskNode(
                    text = identity.text,
                    hint = identity.hint,
                    contentDescription = identity.contentDescription,
                    password = identity.password,
                )
                true
            } finally {
                if (node !== root) node.recycle()
            }
        }
        return found
    }

    fun bounds(ref: String): Rect? {
        val key = refs.keyFor(ref) ?: return null
        var rect: Rect? = null
        withRoots { root, windowId, windowType ->
            val node = find(root, windowId, windowType, key) ?: return@withRoots false
            try {
                val next = Rect()
                node.getBoundsInScreen(next)
                rect = next
                true
            } finally {
                if (node !== root) node.recycle()
            }
        }
        return rect
    }

    fun packageOf(ref: String?): String? {
        if (ref.isNullOrBlank()) return null
        val key = refs.keyFor(ref) ?: return null
        var pkg: String? = null
        withRoots { root, windowId, windowType ->
            val node = find(root, windowId, windowType, key) ?: return@withRoots false
            try {
                pkg = node.packageName?.toString()
                true
            } finally {
                if (node !== root) node.recycle()
            }
        }
        return pkg
    }

    fun hasSecret(): Boolean {
        var secret = false
        withRoots { root, windowId, windowType ->
            secret = secret || containsSecret(root, windowId, windowType)
            false
        }
        return secret
    }

    private fun containsSecret(node: AccessibilityNodeInfo, windowId: Int, windowType: Int): Boolean {
        val identity = WindowMapper.identity(node, windowId, windowType)
        if (identity.password || PasswordMask.matchesOtp(MaskNode(identity.text, identity.hint, identity.contentDescription))) {
            return true
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            try {
                if (containsSecret(child, windowId, windowType)) return true
            } finally {
                child.recycle()
            }
        }
        return false
    }

    private fun firstActionable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isClickable || node.isEditable || node.isScrollable) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = firstActionable(child)
            if (found != null) {
                if (found !== child) child.recycle()
                return found
            }
            child.recycle()
        }
        return null
    }

    private fun find(
        node: AccessibilityNodeInfo,
        windowId: Int,
        windowType: Int,
        key: String,
    ): AccessibilityNodeInfo? {
        if (refs.primaryKey(WindowMapper.identity(node, windowId, windowType)) == key) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = find(child, windowId, windowType, key)
            if (found != null) {
                if (found !== child) child.recycle()
                return found
            }
            child.recycle()
        }
        return null
    }

    private fun withRoots(visit: (AccessibilityNodeInfo, Int, Int) -> Boolean): Boolean {
        val windows = service.getWindows() ?: return false
        try {
            for (window in windows) {
                val root = window.root ?: continue
                try {
                    if (visit(root, window.id, window.type)) return true
                } finally {
                    root.recycle()
                }
            }
            return false
        } finally {
            windows.forEach { window -> window.recycle() }
        }
    }

    fun secureWindow(): Boolean {
        val windows = service.getWindows() ?: return false
        try {
            return windows.any { window ->
                if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) return@any false
                val root = window.root
                if (root == null) {
                    true
                } else {
                    root.recycle()
                    false
                }
            }
        } finally {
            windows.forEach { window -> window.recycle() }
        }
    }
}
