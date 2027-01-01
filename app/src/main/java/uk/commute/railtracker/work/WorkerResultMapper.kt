package uk.commute.railtracker.work

import androidx.work.ListenableWorker
import uk.commute.railtracker.data.api.ApiResult

/**
 * Shared WorkManager retry policy for Darwin API errors across refresh and scheduled-check workers.
 * Permanent/config errors (missing API key, 401/403/404) do not retry; transient failures retry up to 2 times.
 */
fun ApiResult.Error.willRetry(runAttemptCount: Int): Boolean {
    if (isMissingApiKey || httpCode in PERMANENT_HTTP_ERROR_CODES) return false
    return runAttemptCount < MAX_TRANSIENT_RETRIES
}

fun ApiResult.Error.isFinalFailure(runAttemptCount: Int): Boolean = !willRetry(runAttemptCount)

fun ApiResult.Error.toWorkResult(runAttemptCount: Int): ListenableWorker.Result {
    return if (willRetry(runAttemptCount)) {
        ListenableWorker.Result.retry()
    } else {
        ListenableWorker.Result.success()
    }
}

fun ApiResult.Error.toScheduledFailureMessage(): String = when {
    isMissingApiKey || httpCode == 401 || httpCode == 403 ->
        "Check your Rail Data Marketplace API key in Settings."
    httpCode == 404 ->
        "Station board unavailable for this route. Check stations in Settings."
    else ->
        "No connection or rail data service unavailable. Tap to check manually."
}

private val PERMANENT_HTTP_ERROR_CODES = setOf(401, 403, 404)
private const val MAX_TRANSIENT_RETRIES = 2
