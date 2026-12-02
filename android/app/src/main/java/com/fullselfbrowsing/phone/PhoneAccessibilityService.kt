package com.fullselfbrowsing.phone

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.media.session.MediaSession
import android.os.Build
import com.fullselfbrowsing.phone.safety.AdvancedProtectionProbe
import com.fullselfbrowsing.phone.safety.AdvancedProtectionQueryFailed
import com.fullselfbrowsing.phone.indicator.AgentNotifier
import com.fullselfbrowsing.phone.indicator.KillSwitch
import com.fullselfbrowsing.phone.indicator.OverlayBadge
import android.view.accessibility.AccessibilityEvent
import com.fullselfbrowsing.phone.act.GestureSink
import com.fullselfbrowsing.phone.act.PlatformGestureSink
import com.fullselfbrowsing.phone.indicator.VolumeChord
import com.fullselfbrowsing.phone.safety.PauseLatch
import com.fullselfbrowsing.phone.bridge.BridgeClient
import com.fullselfbrowsing.phone.bridge.HandleResult
import com.fullselfbrowsing.phone.bridge.TokenStore
import com.fullselfbrowsing.phone.project.Fixture
import com.fullselfbrowsing.phone.project.Projector
import com.fullselfbrowsing.phone.project.UiNode
import com.fullselfbrowsing.phone.project.WindowMapper
import com.fullselfbrowsing.phone.safety.SafetySupervisor

class PhoneAccessibilityService : AccessibilityService() {
    val badge = OverlayBadge()
    val gestureSink: GestureSink = PlatformGestureSink(this)
    val pauseLatch = PauseLatch()
    val bridge: BridgeClient by lazy {
        BridgeClient(TokenStore(filesDir), SafetySupervisor()).also { client ->
            client.snapshotProvider = { projectSnapshot() }
        }
    }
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

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        if (type == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) {
            PhoneEventWiring.onAccessibilityEvent(type, gestureSink, pauseLatch)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        badge.hide()
        if (active === this) active = null
        super.onDestroy()
    }

    private fun projectSnapshot(): HandleResult {
        val nodes = readWindows()
        val result = Projector().project(
            Fixture(
                nodes = nodes,
                packageName = packageName,
                appLabel = "Phone",
                activity = ".Service",
            ),
        )
        return HandleResult(
            success = result.success,
            errorCode = null,
            payload = mapOf(
                "tool" to result.tool,
                "snapshot" to result.snapshot,
                "elementCount" to result.elementCount,
                "url" to result.url,
                "tabId" to result.tabId,
            ),
        )
    }

    fun readWindows(): List<UiNode> {
        val windows = getWindows()
        return try {
            WindowMapper.map(windows ?: emptyList())
        } finally {
            windows?.forEach { window -> window.recycle() }
        }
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

object PhoneEventWiring {
    fun onAccessibilityEvent(eventType: Int, sink: GestureSink, latch: PauseLatch) {
        if (eventType == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) {
            sink.cancelInFlight()
            latch.trip()
        }
    }
}
