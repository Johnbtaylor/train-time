package uk.commute.railtracker.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import uk.commute.railtracker.RailTrackerApplication
import uk.commute.railtracker.data.api.ApiResult

class TrainRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? RailTrackerApplication ?: return Result.failure()

        val outcome = app.container.commuteRepository.refreshLiveBoard(
            respectAutoSwap = true,
            updateWidget = true,
        )

        return when (val result = outcome.result) {
            is ApiResult.Success -> Result.success()
            is ApiResult.Error -> result.toWorkResult(runAttemptCount)
        }
    }
}
