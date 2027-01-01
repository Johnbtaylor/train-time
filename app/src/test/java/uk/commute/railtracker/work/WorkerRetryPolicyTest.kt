package uk.commute.railtracker.work

import androidx.work.ListenableWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.commute.railtracker.data.api.ApiResult
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.data.preferences.UserPreferences

class WorkerRetryPolicyTest {

    @Test
    fun `permanent API errors do not retry`() {
        assertEquals(
            ListenableWorker.Result.success(),
            ApiResult.Error("Missing key", isMissingApiKey = true).toWorkResult(runAttemptCount = 0),
        )
        assertEquals(
            ListenableWorker.Result.success(),
            ApiResult.Error("Unauthorized", httpCode = 401).toWorkResult(runAttemptCount = 0),
        )
        assertEquals(
            ListenableWorker.Result.success(),
            ApiResult.Error("Forbidden", httpCode = 403).toWorkResult(runAttemptCount = 0),
        )
        assertEquals(
            ListenableWorker.Result.success(),
            ApiResult.Error("Not found", httpCode = 404).toWorkResult(runAttemptCount = 0),
        )
    }

    @Test
    fun `transient errors retry up to 2 attempts then succeed`() {
        val networkError = ApiResult.Error("Network timeout")
        assertEquals(ListenableWorker.Result.retry(), networkError.toWorkResult(runAttemptCount = 0))
        assertEquals(ListenableWorker.Result.retry(), networkError.toWorkResult(runAttemptCount = 1))
        assertEquals(ListenableWorker.Result.success(), networkError.toWorkResult(runAttemptCount = 2))

        val serverError = ApiResult.Error("Service unavailable", httpCode = 503)
        assertEquals(ListenableWorker.Result.retry(), serverError.toWorkResult(runAttemptCount = 0))
        assertEquals(ListenableWorker.Result.success(), serverError.toWorkResult(runAttemptCount = 2))
    }

    @Test
    fun `TrainRefreshWorker exposes no swapFirst key so retries cannot repeat direction toggles`() {
        val fieldNames = TrainRefreshWorker::class.java.declaredFields.map { it.name }
        assertTrue(
            "TrainRefreshWorker must not accept swapFirst input (H1): $fieldNames",
            fieldNames.none { it.contains("SWAP", ignoreCase = true) },
        )
    }

    @Test
    fun `UserPreferences autoSwapActive respects 60-minute expiry window`() {
        val start = 1_700_000_000_000L
        val prefs = UserPreferences(
            autoSwapUntilEpochMillis = start + PreferencesRepository.AUTO_SWAP_DURATION_MS,
        )
        assertTrue(prefs.isAutoSwapActive(start))
        assertTrue(prefs.isAutoSwapActive(start + 59 * 60_000L))
        assertEquals(false, prefs.isAutoSwapActive(start + 60 * 60_000L))
    }

    @Test
    fun `isFinalFailure aligns with retry limit and produces actionable messages`() {
        val transient = ApiResult.Error("Timeout")
        assertEquals(false, transient.isFinalFailure(runAttemptCount = 0))
        assertEquals(false, transient.isFinalFailure(runAttemptCount = 1))
        assertTrue(transient.isFinalFailure(runAttemptCount = 2))
        assertTrue(transient.toScheduledFailureMessage().contains("No connection"))

        val authError = ApiResult.Error("Unauthorized", httpCode = 401)
        assertTrue(authError.isFinalFailure(runAttemptCount = 0))
        assertTrue(authError.toScheduledFailureMessage().contains("API key"))

        val missingKey = ApiResult.Error("Missing key", isMissingApiKey = true)
        assertTrue(missingKey.isFinalFailure(runAttemptCount = 0))
        assertTrue(missingKey.toScheduledFailureMessage().contains("API key"))
    }
}
