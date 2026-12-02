package com.fullselfbrowsing.phone.act

object ScreenshotPolicy {
    const val WIDTH = 720

    fun shouldCapture(
        interactive: Int,
        expectedAbsent: Boolean,
        unchanged: Boolean,
        explicit: Boolean,
    ): Boolean {
        return interactive == 0 || expectedAbsent || unchanged || explicit
    }
}
