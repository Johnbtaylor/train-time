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
        val swapFirst = inputData.getBoolean(KEY_SWAP_FIRST, false)

        val result = if (swapFirst) {
            app.container.commuteRepository.swapDirectionAndRefresh()
        } else {
            app.container.commuteRepository.refreshLiveBoard(
                respectAutoSwap = true,
                updateWidget = true,
            )
        }

        return when (result) {
            is ApiResult.Success -> Result.success()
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
        const val KEY_SWAP_FIRST = "swap_first"
    }
}
