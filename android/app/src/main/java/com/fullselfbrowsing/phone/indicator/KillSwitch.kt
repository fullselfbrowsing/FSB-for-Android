package com.fullselfbrowsing.phone.indicator

import java.io.File

object KillSwitch {
    fun revoke(filesDir: File, disableSelf: () -> Unit) = Unit
}
