package com.fullselfbrowsing.phone.project

import android.view.WindowManager

object WindowFilter {
    fun keep(node: UiNode): Boolean {
        if (node.packageName == OWN_PACKAGE) return false
        if (node.windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) return false
        return true
    }

    const val OWN_PACKAGE = "com.fullselfbrowsing.phone"
}
