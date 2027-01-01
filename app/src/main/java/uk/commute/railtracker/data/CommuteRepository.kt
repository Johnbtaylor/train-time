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
import uk.commute.railtracker.domain.logic.RouteResolver
import uk.commute.railtracker.domain.model.ActiveRoute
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
    val skippedAsRecentDuplicate: Boolean = false,
)

class CommuteRepository(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val directionResolver: DirectionResolver,
    private val apiClient: DarwinApiClient,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val commitMutex = Mutex()
    private val dedupeMutex = Mutex()
    private val requestCounter = AtomicLong(0L)
    private var lastCommittedSuccessSequence = 0L
    private var lastRefreshStartedRoute: ActiveRoute? = null
    private var lastRefreshStartedAtMs: Long = 0L

    /**
     * Resolves route, fetches departures, and conditionally updates the shared cached board
     * and Glance widget.
     *
     * To prevent stale or mismatched-route overwrites (H2 / H5 / N6 / N4):
     * - Network I/O runs without holding a lock so newer UI swaps are never blocked.
     * - Before persisting, [commitMutex] serializes a fresh prefs read and delegates to
     *   [CommitGate.shouldCommit], comparing against [lastCommittedSuccessSequence] so an older
     *   success can clear a newer error while an older error cannot overwrite a newer success.
     * - When [dedupeWindowMs] > 0 (used by automatic onStart refreshes, N9), skips firing a
     *   duplicate API call if a refresh for the exact same route started within that window.
     */
    suspend fun refreshLiveBoard(
        modeOverride: DirectionMode? = null,
        delayThresholdOverride: Int? = null,
        respectAutoSwap: Boolean = true,
        updateWidget: Boolean = true,
        dedupeWindowMs: Long = 0L,
    ): RefreshOutcome {
        val prefs = preferencesRepository.currentPreferences()
        val route = directionResolver.resolveRoute(
            prefs = prefs,
            modeOverride = modeOverride,
            respectAutoSwap = respectAutoSwap,
        )

        if (modeOverride == null) {
            val now = clockMillis()
            val shouldSkip = dedupeMutex.withLock {
                val previousRoute = lastRefreshStartedRoute
                val elapsed = now - lastRefreshStartedAtMs
                if (dedupeWindowMs > 0L &&
                    previousRoute != null &&
                    RouteResolver.routesMatch(previousRoute, route) &&
                    elapsed in 0L until dedupeWindowMs
                ) {
                    true
                } else {
                    lastRefreshStartedRoute = route
                    lastRefreshStartedAtMs = now
                    false
                }
            }
            if (shouldSkip) {
                val placeholder = prefs.cachedBoard ?: LiveBoardData(
                    originCrs = route.origin.crs,
                    originName = route.origin.name,
                    destinationCrs = route.destination.crs,
                    destinationName = route.destination.name,
                    generatedAt = "",
                    updatedEpochMillis = 0L,
                    directionSource = route.source,
                    resolvedDirection = route.resolvedDirection,
                )
                return RefreshOutcome(
                    result = ApiResult.Success(placeholder),
                    committed = false,
                    skippedAsRecentDuplicate = true,
                )
            }
        }

        val requestSequence = requestCounter.incrementAndGet()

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
                lastCommittedSuccessSequence = lastCommittedSuccessSequence,
                nowEpochMillis = clockMillis(),
            )

            if (shouldCommit) {
                when (result) {
                    is ApiResult.Success -> {
                        preferencesRepository.saveCachedBoard(result.data)
                        lastCommittedSuccessSequence = requestSequence
                    }
                    is ApiResult.Error -> {
                        preferencesRepository.saveLastError(result.message)
                    }
                }
                true
            } else {
                false
            }
        }

        if (committed && updateWidget) {
            notifyWidgetUpdated()
        }

        return RefreshOutcome(result = result, committed = committed)
    }

    suspend fun notifyWidgetUpdated() {
        runCatching { RailTrackerWidget().updateAll(context) }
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
