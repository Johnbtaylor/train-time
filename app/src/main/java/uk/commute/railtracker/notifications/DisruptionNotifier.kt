package uk.commute.railtracker.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import uk.commute.railtracker.MainActivity
import uk.commute.railtracker.R

class DisruptionNotifier(
    private val context: Context,
) {
    fun ensureChannelCreated() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Train Delays & Cancellations",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts when one or more of your next 3 commute trains are delayed or cancelled."
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun showDisruptionNotification(
        payload: DisruptionNotificationPayload,
        scheduleId: String,
    ) {
        ensureChannelCreated()
        if (!hasNotificationPermission()) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            OPEN_APP_REQUEST_CODE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_train)
            .setContentTitle(payload.title)
            .setContentText(payload.summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(payload.summary))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(0, "Open App", openPendingIntent)
            .build()

        val notificationId = NOTIFICATION_ID_BASE + (scheduleId.hashCode() and 0x0FFF)
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "commute_disruptions"
        private const val OPEN_APP_REQUEST_CODE = 1001
        private const val NOTIFICATION_ID_BASE = 2000
    }
}
