package uk.commute.railtracker.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import uk.commute.railtracker.RailTrackerApplication
import uk.commute.railtracker.data.api.ApiResult
import uk.commute.railtracker.domain.logic.ScheduleLateness
import uk.commute.railtracker.notifications.NotificationFormatter

class ScheduledCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? RailTrackerApplication ?: return Result.failure()
        val scheduleId = inputData.getString(KEY_SCHEDULE_ID) ?: return Result.failure()
        val intendedTriggerAtMillis = inputData.getLong(KEY_TRIGGER_AT_MILLIS, 0L)

        // M4: Skip stale scheduled checks delayed past the lateness window (30 min).
        if (ScheduleLateness.isTooLate(intendedTriggerAtMillis, System.currentTimeMillis())) {
            Log.i(TAG, "Skipping late scheduled check $scheduleId (intended=$intendedTriggerAtMillis)")
            return Result.success()
        }

        val prefs = app.container.preferencesRepository.currentPreferences()
        val schedule = prefs.schedules.firstOrNull { it.id == scheduleId } ?: return Result.success()
        if (!schedule.enabled) return Result.success()

        // 1. Resolve route using schedule's direction override (ignoring temporary auto-swap)
        // 2. Fetch next 3 trains & conditionally update Glance widget cache if route matches user's active route
        val outcome = app.container.commuteRepository.refreshLiveBoard(
            modeOverride = schedule.directionOverride,
            delayThresholdOverride = schedule.delayThresholdMinutes,
            respectAutoSwap = false,
            updateWidget = true,
        )

        // 3. Post disruption alert on delays/cancellations, or quiet status alert on final failure (M4)
        return when (val result = outcome.result) {
            is ApiResult.Success -> {
                val payload = NotificationFormatter.buildDisruptionPayload(
                    board = result.data,
                    delayThresholdMinutes = schedule.delayThresholdMinutes,
                )
                if (payload != null) {
                    app.container.disruptionNotifier.showDisruptionNotification(
                        payload = payload,
                        scheduleId = schedule.id,
                    )
                }
                Result.success()
            }
            is ApiResult.Error -> {
                if (result.isFinalFailure(runAttemptCount)) {
                    app.container.disruptionNotifier.showCheckFailedNotification(
                        scheduleTimeLabel = schedule.formattedTime(),
                        reasonMessage = result.toScheduledFailureMessage(),
                        scheduleId = schedule.id,
                    )
                }
                result.toWorkResult(runAttemptCount)
            }
        }
    }

    companion object {
        private const val TAG = "ScheduledCheckWorker"
        const val KEY_SCHEDULE_ID = "schedule_id"
        const val KEY_TRIGGER_AT_MILLIS = "trigger_at_millis"
    }
}
