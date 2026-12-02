package com.fullselfbrowsing.phone

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.media.session.MediaSession
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import com.fullselfbrowsing.phone.safety.AdvancedProtectionProbe
import com.fullselfbrowsing.phone.safety.AdvancedProtectionQueryFailed
import com.fullselfbrowsing.phone.indicator.AgentNotifier
import com.fullselfbrowsing.phone.indicator.KillSwitch
import com.fullselfbrowsing.phone.indicator.OverlayBadge
import com.fullselfbrowsing.phone.indicator.VolumeChord

class PhoneAccessibilityService : AccessibilityService() {
    val badge = OverlayBadge()
    private lateinit var notifier: AgentNotifier
    private var mediaSession: MediaSession? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
        if (Build.VERSION.SDK_INT >= 33) {
            val info = serviceInfo
            if (info != null) {
                info.flags = info.flags or AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR
                serviceInfo = info
            }
        }
        notifier = AgentNotifier(this, badge)
        notifier.startBound()
        try {
            if (AdvancedProtectionProbe.enabled(this) == true) {
                stopAgent()
                return
            }
        } catch (failed: AdvancedProtectionQueryFailed) {
            stopAgent()
            return
        }
        val chord = VolumeChord {
            stopAgent()
        }
        mediaSession = chord.attach(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == KillSwitch.ACTION) stopAgent()
        return START_STICKY
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        badge.hide()
        if (active === this) active = null
        super.onDestroy()
    }

    private fun stopAgent() {
        badge.clearActing()
        badge.hide()
        KillSwitch.revoke(filesDir) { disableSelf() }
    }

    companion object {
        var active: PhoneAccessibilityService? = null
            private set
    }
}
