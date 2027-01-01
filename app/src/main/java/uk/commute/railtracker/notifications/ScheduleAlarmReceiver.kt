package uk.commute.railtracker.notifications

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
import java.time.ZonedDateTime

class ScheduleAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val scheduleId = intent.getStringExtra(AlarmScheduler.EXTRA_SCHEDULE_ID) ?: return
        val triggerAtMillis = intent.getLongExtra(AlarmScheduler.EXTRA_TRIGGER_AT_MILLIS, 0L)

        // Launch expedited WorkManager check immediately with its intended trigger timestamp (M4)
        WorkScheduler.enqueueScheduledCheck(
            context = context,
            scheduleId = scheduleId,
            intendedTriggerAtMillis = triggerAtMillis,
        )

        // Reschedule the next occurrence of this rule safely (M3)
        val pendingResult = goAsync()
        val app = context.applicationContext as? RailTrackerApplication
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (app != null) {
                    val prefs = app.container.preferencesRepository.currentPreferences()
                    val schedule = prefs.schedules.firstOrNull { it.id == scheduleId }
                    if (schedule != null && schedule.enabled) {
                        app.container.alarmScheduler.scheduleNext(
                            schedule = schedule,
                            now = ZonedDateTime.now().plusSeconds(5),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to reschedule next alarm for $scheduleId", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ScheduleAlarmReceiver"
    }
}
