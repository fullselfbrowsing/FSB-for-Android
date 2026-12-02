package com.fullselfbrowsing.phone.indicator

class VolumeChord(
    private val now: () -> Long = { 0L },
    private val revoke: () -> Unit,
) {
    fun note(keyCode: Int) = Unit

    companion object {
        const val VOLUME_DOWN = 25
    }
}
