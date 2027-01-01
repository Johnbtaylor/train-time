package uk.commute.railtracker.notifications

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import uk.commute.railtracker.RailTrackerApplication
import uk.commute.railtracker.work.WorkScheduler

class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val supported = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        if (!supported) return

        val pendingResult = goAsync()
        val app = context.applicationContext as? RailTrackerApplication
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (app != null) {
                    val prefs = app.container.preferencesRepository.currentPreferences()
                    app.container.alarmScheduler.rescheduleAll(prefs.schedules)
                    WorkScheduler.syncPeriodicWidgetRefresh(
                        context = context,
                        enabled = prefs.periodicWidgetRefreshEnabled,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to reschedule alarms/work after $action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootRescheduleReceiver"
    }
}
