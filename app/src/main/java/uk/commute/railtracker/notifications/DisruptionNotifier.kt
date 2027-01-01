package uk.commute.railtracker.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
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

        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val disruptionChannel = NotificationChannel(
                CHANNEL_ID,
                "Train Delays & Cancellations",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts when one or more of your next 3 commute trains are delayed or cancelled."
                enableVibration(true)
            }
            manager.createNotificationChannel(disruptionChannel)
        }

        if (manager.getNotificationChannel(STATUS_CHANNEL_ID) == null) {
            val statusChannel = NotificationChannel(
                STATUS_CHANNEL_ID,
                "Scheduled Check Status",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Quiet notices when a scheduled commute check could not be completed."
                enableVibration(false)
            }
            manager.createNotificationChannel(statusChannel)
        }
    }

    fun showDisruptionNotification(
        payload: DisruptionNotificationPayload,
        scheduleId: String,
    ): Boolean {
        ensureChannelCreated()
        val openPendingIntent = buildOpenAppPendingIntent()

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

        return postSafely(
            tag = scheduleId,
            id = DISRUPTION_NOTIFICATION_ID,
            notification = notification,
        )
    }

    fun showCheckFailedNotification(
        scheduleTimeLabel: String,
        reasonMessage: String,
        scheduleId: String,
    ): Boolean {
        ensureChannelCreated()
        val openPendingIntent = buildOpenAppPendingIntent()

        val notification = NotificationCompat.Builder(context, STATUS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_train)
            .setContentTitle("Couldn't check your $scheduleTimeLabel trains")
            .setContentText(reasonMessage)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reasonMessage))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(0, "Open App", openPendingIntent)
            .build()

        return postSafely(
            tag = checkFailedTag(scheduleId),
            id = CHECK_FAILED_NOTIFICATION_ID,
            notification = notification,
        )
    }

    fun cancelCheckFailedNotification(scheduleId: String) {
        NotificationManagerCompat.from(context).cancel(
            checkFailedTag(scheduleId),
            CHECK_FAILED_NOTIFICATION_ID,
        )
    }

    private fun checkFailedTag(scheduleId: String): String = "check_failed:$scheduleId"

    private fun buildOpenAppPendingIntent(): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            OPEN_APP_REQUEST_CODE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun postSafely(
        tag: String,
        id: Int,
        notification: Notification,
    ): Boolean {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        val manager = NotificationManagerCompat.from(context)
        if (!hasPermission || !manager.areNotificationsEnabled()) {
            Log.w(TAG, "Skipping notification ($tag): permission denied or notifications disabled")
            return false
        }

        return try {
            manager.notify(tag, id, notification)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException posting notification ($tag)", e)
            false
        }
    }

    companion object {
        private const val TAG = "DisruptionNotifier"
        const val CHANNEL_ID = "commute_disruptions"
        const val STATUS_CHANNEL_ID = "commute_check_status"
        private const val OPEN_APP_REQUEST_CODE = 1001
        private const val DISRUPTION_NOTIFICATION_ID = 2001
        private const val CHECK_FAILED_NOTIFICATION_ID = 2002
    }
}
