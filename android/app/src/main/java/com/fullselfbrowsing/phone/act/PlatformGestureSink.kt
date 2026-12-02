package com.fullselfbrowsing.phone.act

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo

class PlatformGestureSink(
    private val service: AccessibilityService,
) : GestureSink {
    override fun click() = Unit
    override fun longClick() = Unit
    override fun tapCentre() = Unit
    override fun setText(text: String): Boolean = false
    override fun imeCommit(text: String) = Unit
    override fun editorAction() = Unit
    override fun enterKey() = Unit
    override fun focus() = Unit
    override fun setSelection(start: Int, end: Int) = Unit
    override fun scroll(forward: Boolean) = Unit

    override fun globalBack() {
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    }

    override fun cancelInFlight() = Unit

    fun perform(node: AccessibilityNodeInfo): Boolean {
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun dispatch(gesture: GestureDescription, strokes: Int, durationMs: Long): Boolean {
        if (strokes > 20 || durationMs > 60_000L) return false
        return service.dispatchGesture(gesture, null, null)
    }

    fun takeScreenshot(callback: AccessibilityService.TakeScreenshotCallback) {
        service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, callback)
    }

    fun continued(
        first: GestureDescription.StrokeDescription,
        next: Path,
        durationMs: Long,
    ): GestureDescription.StrokeDescription {
        if (durationMs > 60_000L) return first
        return first.continueStroke(next, 0, durationMs, false)
    }
}
