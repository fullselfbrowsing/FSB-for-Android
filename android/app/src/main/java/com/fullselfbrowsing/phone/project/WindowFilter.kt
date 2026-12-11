package com.fullselfbrowsing.phone.project

import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import com.fullselfbrowsing.phone.safety.NoGoList

object WindowFilter {
    fun keep(node: UiNode): Boolean = keep(node.packageName, node.windowType)

    fun keep(packageName: String, windowType: Int): Boolean {
        if (packageName == OWN_PACKAGE) return false
        if (windowType == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY ||
            windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        ) return false
        if (packageName.isNotEmpty() && NoGoList.refuses(packageName)) return false
        return true
    }

    const val OWN_PACKAGE = "com.fullselfbrowsing.phone"
}
