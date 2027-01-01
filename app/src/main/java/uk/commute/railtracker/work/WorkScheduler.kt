package uk.commute.railtracker.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import uk.commute.railtracker.domain.logic.AutoSwapExpiry
import java.util.concurrent.TimeUnit

object WorkScheduler {
    private const val PERIODIC_WIDGET_REFRESH_WORK = "periodic_widget_refresh"
    private const val IMMEDIATE_WIDGET_REFRESH_WORK = "immediate_widget_refresh"
    private const val AUTO_SWAP_EXPIRY_REFRESH_WORK = "auto_swap_expiry_refresh"
    private const val SCHEDULED_CHECK_WORK_PREFIX = "scheduled_check_"

    fun enqueueImmediateRefresh(context: Context) {
        val request = OneTimeWorkRequestBuilder<TrainRefreshWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WIDGET_REFRESH_WORK,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /**
     * Schedules a delayed one-off refresh to update the cache and Glance widget when an
     * Auto-mode temporary swap expires, or cancels it when the swap is cleared (N2).
     */
    fun syncAutoSwapExpiryRefresh(
        context: Context,
        autoSwapUntilEpochMillis: Long?,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ) {
        val delayMs = AutoSwapExpiry.delayUntilExpiryMillis(autoSwapUntilEpochMillis, nowEpochMillis)
        if (delayMs == null) {
            cancelAutoSwapExpiryRefresh(context)
            return
        }

        val request = OneTimeWorkRequestBuilder<TrainRefreshWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            AUTO_SWAP_EXPIRY_REFRESH_WORK,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancelAutoSwapExpiryRefresh(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(AUTO_SWAP_EXPIRY_REFRESH_WORK)
    }

    fun enqueueScheduledCheck(
        context: Context,
        scheduleId: String,
        intendedTriggerAtMillis: Long = 0L,
    ) {
        val inputData = Data.Builder()
            .putString(ScheduledCheckWorker.KEY_SCHEDULE_ID, scheduleId)
            .putLong(ScheduledCheckWorker.KEY_TRIGGER_AT_MILLIS, intendedTriggerAtMillis)
            .build()

        val request = OneTimeWorkRequestBuilder<ScheduledCheckWorker>()
            .setInputData(inputData)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            "$SCHEDULED_CHECK_WORK_PREFIX$scheduleId",
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun syncPeriodicWidgetRefresh(
        context: Context,
        enabled: Boolean,
    ) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(PERIODIC_WIDGET_REFRESH_WORK)
            return
        }

        val request = PeriodicWorkRequestBuilder<TrainRefreshWorker>(
            15,
            TimeUnit.MINUTES,
        )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()

        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WIDGET_REFRESH_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}
