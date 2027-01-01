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
import java.util.concurrent.TimeUnit

object WorkScheduler {
    private const val PERIODIC_WIDGET_REFRESH_WORK = "periodic_widget_refresh"
    private const val IMMEDIATE_WIDGET_REFRESH_WORK = "immediate_widget_refresh"
    private const val SCHEDULED_CHECK_WORK_PREFIX = "scheduled_check_"

    fun enqueueImmediateRefresh(
        context: Context,
        swapFirst: Boolean = false,
    ) {
        val inputData = Data.Builder()
            .putBoolean(TrainRefreshWorker.KEY_SWAP_FIRST, swapFirst)
            .build()

        val request = OneTimeWorkRequestBuilder<TrainRefreshWorker>()
            .setInputData(inputData)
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

    fun enqueueScheduledCheck(
        context: Context,
        scheduleId: String,
    ) {
        val inputData = Data.Builder()
            .putString(ScheduledCheckWorker.KEY_SCHEDULE_ID, scheduleId)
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
