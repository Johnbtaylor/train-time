package uk.commute.railtracker.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import uk.commute.railtracker.RailTrackerApplication
import uk.commute.railtracker.data.RefreshOutcome
import uk.commute.railtracker.data.api.ApiResult
import uk.commute.railtracker.domain.logic.ScheduleLateness
import uk.commute.railtracker.domain.logic.ScheduleLatenessOutcome
import uk.commute.railtracker.notifications.NotificationFormatter

class ScheduledCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? RailTrackerApplication ?: return Result.failure()
        val scheduleId = inputData.getString(KEY_SCHEDULE_ID) ?: return Result.failure()
        val intendedTriggerAtMillis = inputData.getLong(KEY_TRIGGER_AT_MILLIS, 0L)

        val prefs = app.container.preferencesRepository.currentPreferences()
        val schedule = prefs.schedules.firstOrNull { it.id == scheduleId } ?: return Result.success()
        if (!schedule.enabled) return Result.success()

        // M4 + P1: Handle checks delayed past the 30-min run window (e.g. offline when due).
        when (ScheduleLateness.evaluate(intendedTriggerAtMillis, System.currentTimeMillis())) {
            ScheduleLatenessOutcome.NOTIFY_MISSED -> {
                Log.i(TAG, "Scheduled check $scheduleId missed window; posting quiet notice")
                app.container.disruptionNotifier.showCheckFailedNotification(
                    scheduleTimeLabel = schedule.formattedTime(),
                    reasonMessage = "Couldn't run on time (no connection or phone was asleep). Tap to check now.",
                    scheduleId = schedule.id,
                )
                return Result.success()
            }
            ScheduleLatenessOutcome.SKIP_SILENTLY -> {
                Log.i(TAG, "Skipping very late scheduled check $scheduleId (intended=$intendedTriggerAtMillis)")
                return Result.success()
            }
            ScheduleLatenessOutcome.RUN -> Unit
        }

        // 1. Resolve route using schedule's direction override (ignoring temporary auto-swap)
        // 2. Fetch next 3 trains & conditionally update Glance widget cache (reclassified with default threshold, R6)
        val outcome = app.container.commuteRepository.refreshLiveBoard(
            modeOverride = schedule.directionOverride,
            delayThresholdOverride = schedule.delayThresholdMinutes,
            respectAutoSwap = false,
            updateWidget = true,
        )

        // 3. On success, clear any prior failure notice (P2) and alert on delays/cancellations;
        //    on final failure, post a quiet status notice (M4).
        return when (outcome) {
            RefreshOutcome.SkippedAsDuplicate -> Result.success()
            is RefreshOutcome.Completed -> when (val result = outcome.result) {
                is ApiResult.Success -> {
                    app.container.disruptionNotifier.cancelCheckFailedNotification(schedule.id)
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
    }

    companion object {
        private const val TAG = "ScheduledCheckWorker"
        const val KEY_SCHEDULE_ID = "schedule_id"
        const val KEY_TRIGGER_AT_MILLIS = "trigger_at_millis"
    }
}
