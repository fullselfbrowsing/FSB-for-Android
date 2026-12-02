package com.fullselfbrowsing.phone.project

import android.view.WindowManager
import com.fullselfbrowsing.phone.safety.NoGoList

object WindowFilter {
    fun keep(node: UiNode): Boolean {
        if (node.packageName == OWN_PACKAGE) return false
        if (node.windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) return false
        if (node.packageName.isNotEmpty() && NoGoList.refuses(node.packageName)) return false
        return true
    }

    const val OWN_PACKAGE = "com.fullselfbrowsing.phone"
}
