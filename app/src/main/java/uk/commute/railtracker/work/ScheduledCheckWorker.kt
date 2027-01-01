package uk.commute.railtracker.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import uk.commute.railtracker.RailTrackerApplication
import uk.commute.railtracker.data.api.ApiResult
import uk.commute.railtracker.notifications.NotificationFormatter

class ScheduledCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? RailTrackerApplication ?: return Result.failure()
        val scheduleId = inputData.getString(KEY_SCHEDULE_ID) ?: return Result.failure()

        val prefs = app.container.preferencesRepository.currentPreferences()
        val schedule = prefs.schedules.firstOrNull { it.id == scheduleId } ?: return Result.success()
        if (!schedule.enabled) return Result.success()

        // 1. Resolve route using schedule's direction override (or current/cached location if AUTO_LOCATION)
        // 2. Fetch next 3 trains from API & update Glance widget cache
        val result = app.container.commuteRepository.refreshLiveBoard(
            modeOverride = schedule.directionOverride,
            delayThresholdOverride = schedule.delayThresholdMinutes,
            respectAutoSwap = false,
            updateWidget = true,
        )

        // 3. ONLY post notification if at least one of the next 3 trains is CANCELLED or DELAYED (>= threshold)
        return when (result) {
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
                if (result.isMissingApiKey || result.httpCode in listOf(401, 403, 404)) {
                    Result.success()
                } else if (runAttemptCount < 2) {
                    Result.retry()
                } else {
                    Result.success()
                }
            }
        }
    }

    companion object {
        const val KEY_SCHEDULE_ID = "schedule_id"
    }
}
