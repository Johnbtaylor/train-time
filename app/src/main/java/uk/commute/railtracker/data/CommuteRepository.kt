package uk.commute.railtracker.data

import android.content.Context
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uk.commute.railtracker.data.api.ApiResult
import uk.commute.railtracker.data.api.DarwinApiClient
import uk.commute.railtracker.data.location.DirectionResolver
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.domain.logic.BoardReclassifier
import uk.commute.railtracker.domain.logic.CommitGate
import uk.commute.railtracker.domain.logic.RefreshDeduper
import uk.commute.railtracker.domain.model.ActiveRoute
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.DirectionSource
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.ResolvedDirection
import uk.commute.railtracker.domain.model.Station
import uk.commute.railtracker.widget.RailTrackerWidget
import uk.commute.railtracker.work.WorkScheduler
import java.util.concurrent.atomic.AtomicLong

sealed interface RefreshOutcome {
    data object SkippedAsDuplicate : RefreshOutcome
    data class Completed(
        val result: ApiResult<LiveBoardData>,
        val committed: Boolean,
    ) : RefreshOutcome
}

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
     * and Glance widget:
     * - **Auto-swap expiry cleanup (N8):** Cancels any pending auto-swap expiry worker when a fresh
     *   location fix flips the base direction.
     * - **Deduplication (N9/R5):** When [dedupeWindowMs] > 0 and [modeOverride] is null, skips
     *   duplicate same-route fetches started within that window, returning [RefreshOutcome.SkippedAsDuplicate].
     * - **Commit gate (H2/H5/N4/N6):** Network I/O runs unlocked; before persisting, [commitMutex]
     *   serializes a fresh prefs read and checks [CommitGate.shouldCommit] against
     *   [lastCommittedSuccessSequence] so stale/mismatched writes are discarded and older successes
     *   still clear newer errors.
     * - **Threshold isolation (R6):** When [delayThresholdOverride] is set (scheduled checks), the
     *   returned [RefreshOutcome.Completed.result] uses the override for notification evaluation,
     *   while the shared cache is reclassified with the user's default threshold via [BoardReclassifier.forSharedCache].
     */
    suspend fun refreshLiveBoard(
        modeOverride: DirectionMode? = null,
        delayThresholdOverride: Int? = null,
        respectAutoSwap: Boolean = true,
        updateWidget: Boolean = true,
        dedupeWindowMs: Long = 0L,
    ): RefreshOutcome {
        val prefs = preferencesRepository.currentPreferences()
        val (route, baseDirectionChanged) = directionResolver.resolveRoute(
            prefs = prefs,
            modeOverride = modeOverride,
            respectAutoSwap = respectAutoSwap,
        )
        if (baseDirectionChanged) {
            WorkScheduler.cancelAutoSwapExpiryRefresh(context)
        }

        if (modeOverride == null) {
            val now = clockMillis()
            val shouldSkip = dedupeMutex.withLock {
                if (RefreshDeduper.shouldSkip(
                        previousRoute = lastRefreshStartedRoute,
                        previousStartedAtMs = lastRefreshStartedAtMs,
                        route = route,
                        nowMs = now,
                        windowMs = dedupeWindowMs,
                    )
                ) {
                    true
                } else {
                    lastRefreshStartedRoute = route
                    lastRefreshStartedAtMs = now
                    false
                }
            }
            if (shouldSkip) {
                return RefreshOutcome.SkippedAsDuplicate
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
                        val boardForCache = BoardReclassifier.forSharedCache(
                            board = result.data,
                            delayThresholdOverride = delayThresholdOverride,
                            defaultDelayThresholdMinutes = latestPrefs.defaultDelayThresholdMinutes,
                        )
                        preferencesRepository.saveCachedBoard(boardForCache)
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

        return RefreshOutcome.Completed(result = result, committed = committed)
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
