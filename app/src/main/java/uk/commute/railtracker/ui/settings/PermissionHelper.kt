package uk.commute.railtracker.ui.settings

import android.Manifest
import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat

data class PermissionStatusSummary(
    val locationGranted: Boolean,
    val backgroundLocationGranted: Boolean,
    val notificationsGranted: Boolean,
    val exactAlarmsGranted: Boolean,
)

object PermissionHelper {
    fun checkAll(context: Context): PermissionStatusSummary {
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

        val background = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

        val notifications = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val exactAlarms = alarmManager?.canScheduleExactAlarms() == true

        return PermissionStatusSummary(
            locationGranted = coarse,
            backgroundLocationGranted = background,
            notificationsGranted = notifications,
            exactAlarmsGranted = exactAlarms,
        )
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = appDetailsIntent(context)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            showSettingsUnavailableToast(context)
        }
    }

    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivityWithFallback(context, intent)
    }

    fun openExactAlarmSettings(context: Context) {
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivityWithFallback(context, intent)
    }

    private fun startActivityWithFallback(context: Context, primary: Intent) {
        try {
            context.startActivity(primary)
        } catch (_: ActivityNotFoundException) {
            openAppDetailsSettings(context)
        }
    }

    private fun appDetailsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun showSettingsUnavailableToast(context: Context) {
        Toast.makeText(
            context,
            "Unable to open system settings on this device.",
            Toast.LENGTH_SHORT,
        ).show()
    }
}
