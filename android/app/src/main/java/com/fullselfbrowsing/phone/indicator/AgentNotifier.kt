package com.fullselfbrowsing.phone.indicator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import com.fullselfbrowsing.phone.shell.ConsentActivity
import com.fullselfbrowsing.phone.R
import com.fullselfbrowsing.phone.shell.HandsetState

class AgentNotifier(
    private val service: Service,
    private val badge: OverlayBadge,
) {
    fun startBound() {
        val manager = service.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL, "Agent", NotificationManager.IMPORTANCE_DEFAULT)
        channel.description = "Shows while a nearby agent can drive other apps"
        manager.createNotificationChannel(channel)
        service.startForeground(ID, statusNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        badge.show(service)
    }

    fun refresh() {
        service.getSystemService(NotificationManager::class.java).notify(ID, statusNotification())
    }

    private fun statusNotification(): Notification {
        val kill = PendingIntent.getService(
            service,
            1,
            Intent(service, service.javaClass).setAction(KillSwitch.ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val state = when {
            !HandsetState.bound.value -> "Waiting for pairing"
            HandsetState.reconnecting.value -> "Reconnecting to terminal"
            HandsetState.paused.value -> "Paused"
            else -> "Bound"
        }
        return Notification.Builder(service, CHANNEL)
            .setSmallIcon(R.drawable.ic_agent)
            .setContentTitle("Full Self Browsing")
            .setContentText(state)
            .setContentIntent(openControls())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(service, R.drawable.ic_agent),
                    "Stop",
                    kill,
                ).build(),
            )
            .build()
    }

    private fun openControls(): PendingIntent = PendingIntent.getActivity(service, 2,
        Intent(service, ConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun setActing() {
        badge.setActing()
    }

    fun clearActing() {
        badge.clearActing()
    }

    fun showStopped(explanation: String) {
        val manager = service.getSystemService(NotificationManager::class.java)
        manager.notify(
            STOPPED_ID,
            Notification.Builder(service, CHANNEL)
                .setSmallIcon(R.drawable.ic_agent)
                .setContentTitle("Agent stopped")
                .setContentIntent(openControls())
                .setContentText(explanation)
                .setStyle(Notification.BigTextStyle().bigText(explanation))
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        const val CHANNEL = "fsb-agent"
        const val ID = 7225
        private const val STOPPED_ID = 7226
    }
}
