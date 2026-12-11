package com.fullselfbrowsing.phone.safety

class PauseLatch {
    @Volatile var paused: Boolean = false
        private set

    fun trip() {
        paused = true
    }

    fun clearFromResumeControl() {
        paused = false
    }
}
