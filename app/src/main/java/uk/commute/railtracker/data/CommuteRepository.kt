package uk.commute.railtracker.data

import android.content.Context
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uk.commute.railtracker.data.api.ApiResult
import uk.commute.railtracker.data.api.DarwinApiClient
import uk.commute.railtracker.data.location.DirectionResolver
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.domain.logic.CommitGate
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.DirectionSource
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.ResolvedDirection
import uk.commute.railtracker.domain.model.Station
import uk.commute.railtracker.widget.RailTrackerWidget
import java.util.concurrent.atomic.AtomicLong

data class RefreshOutcome(
    val result: ApiResult<LiveBoardData>,
    val committed: Boolean,
)

class CommuteRepository(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val directionResolver: DirectionResolver,
    private val apiClient: DarwinApiClient,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val commitMutex = Mutex()
    private val requestCounter = AtomicLong(0L)
    private var lastCommittedSequence = 0L

    /**
     * Resolves route, fetches departures, and conditionally updates the shared cached board
     * and Glance widget.
     *
     * To prevent stale or mismatched-route overwrites (H2 / H5 / N6):
     * - Network I/O runs without holding a lock so newer UI swaps are never blocked.
     * - Before persisting, [commitMutex] serializes a fresh prefs read and delegates to
     *   [CommitGate.shouldCommit], discarding writes whose route no longer matches the user's
     *   active route or that were superseded by a newer committed sequence.
     */
    suspend fun refreshLiveBoard(
        modeOverride: DirectionMode? = null,
        delayThresholdOverride: Int? = null,
        respectAutoSwap: Boolean = true,
        updateWidget: Boolean = true,
    ): RefreshOutcome {
        val requestSequence = requestCounter.incrementAndGet()
        val prefs = preferencesRepository.currentPreferences()
        val route = directionResolver.resolveRoute(
            prefs = prefs,
            modeOverride = modeOverride,
            respectAutoSwap = respectAutoSwap,
        )

        val result = apiClient.fetchDepartures(
            originCrs = route.origin.crs,
            destinationCrs = route.destination.crs,
            apiKey = prefs.effectiveApiKey,
            delayThresholdMinutes = delayThresholdOverride ?: prefs.defaultDelayThresholdMinutes,
            directionSource = route.source,
            resolvedDirection = route.resolvedDirection,
            fallbackOriginName = route.origin.name,
            fallbackDestinationName = route.destination.name,
        )

        val committed = commitMutex.withLock {
            val latestPrefs = preferencesRepository.currentPreferences()
            val shouldCommit = CommitGate.shouldCommit(
                fetchedRoute = route,
                latestPrefs = latestPrefs,
                requestSequence = requestSequence,
                lastCommittedSequence = lastCommittedSequence,
                nowEpochMillis = clockMillis(),
            )

            if (shouldCommit) {
                when (result) {
                    is ApiResult.Success -> preferencesRepository.saveCachedBoard(result.data)
                    is ApiResult.Error -> preferencesRepository.saveLastError(result.message)
                }
                lastCommittedSequence = requestSequence
                true
            } else {
                false
            }
        }

        if (committed && updateWidget) {
            runCatching { RailTrackerWidget().updateAll(context) }
        }

        return RefreshOutcome(result = result, committed = committed)
    }

    suspend fun testConnection(
        apiKey: String,
        origin: Station,
        destination: Station,
    ): ApiResult<LiveBoardData> {
        return apiClient.fetchDepartures(
            originCrs = origin.crs,
            destinationCrs = destination.crs,
            apiKey = apiKey,
            delayThresholdMinutes = 3,
            directionSource = DirectionSource.MANUAL_HOME_TO_WORK,
            resolvedDirection = ResolvedDirection.HOME_TO_WORK,
            fallbackOriginName = origin.name,
            fallbackDestinationName = destination.name,
        )
    }
}
