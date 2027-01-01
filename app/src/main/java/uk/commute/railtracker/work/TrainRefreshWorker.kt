package uk.commute.railtracker.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import uk.commute.railtracker.RailTrackerApplication
import uk.commute.railtracker.data.RefreshOutcome
import uk.commute.railtracker.data.api.ApiResult

class TrainRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? RailTrackerApplication ?: return Result.failure()

        return when (
            val outcome = app.container.commuteRepository.refreshLiveBoard(
                respectAutoSwap = true,
                updateWidget = true,
            )
        ) {
            RefreshOutcome.SkippedAsDuplicate -> Result.success()
            is RefreshOutcome.Completed -> when (val result = outcome.result) {
                is ApiResult.Success -> Result.success()
                is ApiResult.Error -> result.toWorkResult(runAttemptCount)
            }
        }
    }
}
