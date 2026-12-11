package com.fullselfbrowsing.phone.indicator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import com.fullselfbrowsing.phone.R

class AgentNotifier(
    private val service: Service,
    private val badge: OverlayBadge,
) {
    fun startBound() {
        val manager = service.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL, "Agent", NotificationManager.IMPORTANCE_DEFAULT)
        channel.description = "Shows while a nearby agent can drive other apps"
        manager.createNotificationChannel(channel)
        val kill = PendingIntent.getService(
            service,
            1,
            Intent(service, service.javaClass).setAction(KillSwitch.ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(service, CHANNEL)
            .setSmallIcon(R.drawable.ic_agent)
            .setContentTitle("Agent can drive other apps")
            .setContentText("Bound")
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
        service.startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        badge.show(service)
    }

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
