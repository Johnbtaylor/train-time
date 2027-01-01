package uk.commute.railtracker.ui.liveboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uk.commute.railtracker.data.CommuteRepository
import uk.commute.railtracker.data.RefreshOutcome
import uk.commute.railtracker.data.api.ApiResult
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.data.preferences.SwapResult
import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.logic.AutoSwapExpiry
import uk.commute.railtracker.domain.logic.BoardFreshness
import uk.commute.railtracker.domain.logic.RouteResolver
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.DirectionSource
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.Station
import uk.commute.railtracker.work.WorkScheduler
import java.util.concurrent.atomic.AtomicLong

data class LiveBoardUiState(
    val origin: Station = Station.DEFAULT_HOME,
    val destination: Station = Station.DEFAULT_WORK,
    val directionBadge: String = DirectionSource.AUTO_CACHED.badgeLabel(),
    val directionMode: DirectionMode = DirectionMode.AUTO_LOCATION,
    val board: LiveBoardData? = null,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val isMissingApiKey: Boolean = false,
    val disruptionsExpanded: Boolean = false,
)

internal data class TransientState(
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val isMissingApiKey: Boolean = false,
    val disruptionsExpanded: Boolean = false,
)

class LiveBoardViewModel(
    private val appContext: Context,
    private val preferencesRepository: PreferencesRepository,
    private val commuteRepository: CommuteRepository,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val transientState = MutableStateFlow(TransientState())
    private val expiryTick = MutableStateFlow(0L)
    private val swapMutex = Mutex()
    private var refreshJob: Job? = null
    private val refreshToken = AtomicLong(0L)

    @Volatile
    private var isScreenStarted: Boolean = false

    val uiState: StateFlow<LiveBoardUiState> = combine(
        preferencesRepository.preferencesFlow,
        transientState,
        expiryTick,
    ) { prefs, transient, _ ->
        buildUiState(prefs, transient)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LiveBoardUiState(),
    )

    init {
        // N2 + Q3: Recompute route when auto-swap expires, and only trigger an in-app refresh
        // if the Live Board is actively foregrounded (otherwise WorkScheduler's worker handles it).
        viewModelScope.launch {
            preferencesRepository.preferencesFlow
                .map { it.autoSwapUntilEpochMillis }
                .distinctUntilChanged()
                .collectLatest { until ->
                    val delayMs = AutoSwapExpiry.delayUntilExpiryMillis(until, clockMillis())
                        ?: return@collectLatest
                    if (delayMs > 0L) {
                        delay(delayMs)
                        expiryTick.update { it + 1L }
                        if (isScreenStarted) {
                            launchExclusiveRefresh(dedupeWindowMs = START_DEDUPE_WINDOW_MS)
                        }
                    }
                }
        }
    }

    /**
     * Triggered when the Live Board screen starts (initial launch, returning from recents,
     * or popping back from Settings). Refreshes if the cached board is missing, does not
     * match the active route, or is older than [BoardFreshness.AUTO_REFRESH_AGE_MS] (2 min),
     * deduplicated against refreshes started within the last 5 s (N9).
     */
    fun onScreenStarted() {
        isScreenStarted = true
        if (refreshJob?.isActive == true) return
        viewModelScope.launch {
            val prefs = preferencesRepository.currentPreferences()
            val now = clockMillis()
            val activeRoute = RouteResolver.routeFor(prefs = prefs, nowEpochMillis = now)
            if (BoardFreshness.needsRefreshOnStart(prefs.cachedBoard, activeRoute, now)) {
                launchExclusiveRefresh(dedupeWindowMs = START_DEDUPE_WINDOW_MS)
            }
        }
    }

    fun onScreenStopped() {
        isScreenStarted = false
    }

    fun refresh() {
        launchExclusiveRefresh(dedupeWindowMs = 0L)
    }

    /**
     * Separates the non-idempotent state mutation from the cancellable network fetch (N1, R2).
     * Any in-flight fetch is cancelled immediately, the direction toggle is serialized and
     * guaranteed to complete, the expiry refresh worker is synced only on [SwapResult.Saved],
     * and only then is a fresh cancellable fetch launched.
     */
    fun swapDirection() {
        refreshJob?.cancel()
        viewModelScope.launch {
            val swapResult = swapMutex.withLock {
                withContext(NonCancellable) {
                    preferencesRepository.toggleSwapDirection()
                }
            }
            when (swapResult) {
                is SwapResult.Saved -> {
                    WorkScheduler.syncAutoSwapExpiryRefresh(
                        appContext,
                        swapResult.autoSwapUntil,
                        clockMillis(),
                    )
                    launchExclusiveRefresh(dedupeWindowMs = 0L)
                }
                SwapResult.Failed -> {
                    transientState.update {
                        it.copy(
                            isRefreshing = false,
                            errorMessage = "Couldn't swap direction. Try again.",
                        )
                    }
                }
            }
        }
    }

    fun toggleDisruptionsExpanded() {
        transientState.update { it.copy(disruptionsExpanded = !it.disruptionsExpanded) }
    }

    private fun launchExclusiveRefresh(dedupeWindowMs: Long = 0L) {
        refreshJob?.cancel()
        val token = refreshToken.incrementAndGet()

        refreshJob = viewModelScope.launch {
            transientState.update {
                it.copy(isRefreshing = true, errorMessage = null, isMissingApiKey = false)
            }
            try {
                val outcome = commuteRepository.refreshLiveBoard(
                    respectAutoSwap = true,
                    updateWidget = true,
                    dedupeWindowMs = dedupeWindowMs,
                )
                if (refreshToken.get() != token) return@launch

                when (outcome) {
                    RefreshOutcome.SkippedAsDuplicate -> {
                        transientState.update { it.copy(isRefreshing = false) }
                    }
                    is RefreshOutcome.Completed -> {
                        when (val result = outcome.result) {
                            is ApiResult.Success -> {
                                transientState.update {
                                    it.copy(isRefreshing = false, errorMessage = null, isMissingApiKey = false)
                                }
                            }
                            is ApiResult.Error -> {
                                // Ignore errors from stale-route fetches that CommuteRepository discarded (N3).
                                val shouldDisplayError = outcome.committed || result.isMissingApiKey
                                transientState.update {
                                    it.copy(
                                        isRefreshing = false,
                                        errorMessage = if (shouldDisplayError) result.message else null,
                                        isMissingApiKey = result.isMissingApiKey,
                                    )
                                }
                            }
                        }
                    }
                }
            } finally {
                if (refreshToken.get() == token) {
                    transientState.update { it.copy(isRefreshing = false) }
                }
            }
        }
    }

    internal fun buildUiState(
        prefs: UserPreferences,
        transient: TransientState = TransientState(),
    ): LiveBoardUiState {
        val now = clockMillis()
        val activeRoute = RouteResolver.routeFor(prefs = prefs, nowEpochMillis = now)
        val cachedBoard = prefs.cachedBoard
        val boardMatchesRoute = RouteResolver.matchesRoute(cachedBoard, activeRoute)
        val matchingBoard = if (boardMatchesRoute) cachedBoard else null

        val badge = if (matchingBoard != null) {
            matchingBoard.directionSource.badgeLabel()
        } else {
            activeRoute.source.badgeLabel()
        }

        val effectiveError = if (transient.isRefreshing) {
            null
        } else {
            transient.errorMessage ?: prefs.lastError
        }

        return LiveBoardUiState(
            origin = activeRoute.origin,
            destination = activeRoute.destination,
            directionBadge = badge,
            directionMode = prefs.directionMode,
            board = matchingBoard,
            isRefreshing = transient.isRefreshing,
            errorMessage = effectiveError,
            isMissingApiKey = transient.isMissingApiKey || prefs.effectiveApiKey.isBlank(),
            disruptionsExpanded = transient.disruptionsExpanded,
        )
    }

    companion object {
        private const val START_DEDUPE_WINDOW_MS = 5_000L

        fun factory(
            appContext: Context,
            preferencesRepository: PreferencesRepository,
            commuteRepository: CommuteRepository,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return LiveBoardViewModel(appContext, preferencesRepository, commuteRepository) as T
            }
        }
    }
}
