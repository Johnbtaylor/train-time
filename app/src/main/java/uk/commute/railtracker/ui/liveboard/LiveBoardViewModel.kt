package uk.commute.railtracker.ui.liveboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.commute.railtracker.data.CommuteRepository
import uk.commute.railtracker.data.api.ApiResult
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.DirectionSource
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.ResolvedDirection
import uk.commute.railtracker.domain.model.Station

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

private data class TransientState(
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val isMissingApiKey: Boolean = false,
    val disruptionsExpanded: Boolean = false,
)

class LiveBoardViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val commuteRepository: CommuteRepository,
) : ViewModel() {

    private val transientState = MutableStateFlow(TransientState())

    val uiState: StateFlow<LiveBoardUiState> = combine(
        preferencesRepository.preferencesFlow,
        transientState,
    ) { prefs, transient ->
        buildUiState(prefs, transient)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LiveBoardUiState(),
    )

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            transientState.update { it.copy(isRefreshing = true, errorMessage = null, isMissingApiKey = false) }
            when (val result = commuteRepository.refreshLiveBoard(respectAutoSwap = true, updateWidget = true)) {
                is ApiResult.Success -> {
                    transientState.update {
                        it.copy(isRefreshing = false, errorMessage = null, isMissingApiKey = false)
                    }
                }
                is ApiResult.Error -> {
                    transientState.update {
                        it.copy(
                            isRefreshing = false,
                            errorMessage = result.message,
                            isMissingApiKey = result.isMissingApiKey,
                        )
                    }
                }
            }
        }
    }

    fun swapDirection() {
        viewModelScope.launch {
            transientState.update { it.copy(isRefreshing = true, errorMessage = null) }
            when (val result = commuteRepository.swapDirectionAndRefresh()) {
                is ApiResult.Success -> {
                    transientState.update {
                        it.copy(isRefreshing = false, errorMessage = null, isMissingApiKey = false)
                    }
                }
                is ApiResult.Error -> {
                    transientState.update {
                        it.copy(
                            isRefreshing = false,
                            errorMessage = result.message,
                            isMissingApiKey = result.isMissingApiKey,
                        )
                    }
                }
            }
        }
    }

    fun toggleDisruptionsExpanded() {
        transientState.update { it.copy(disruptionsExpanded = !it.disruptionsExpanded) }
    }

    private fun buildUiState(prefs: UserPreferences, transient: TransientState): LiveBoardUiState {
        val board = prefs.cachedBoard
        val effectiveDir = when (prefs.directionMode) {
            DirectionMode.HOME_TO_WORK -> ResolvedDirection.HOME_TO_WORK
            DirectionMode.WORK_TO_HOME -> ResolvedDirection.WORK_TO_HOME
            DirectionMode.AUTO_LOCATION -> {
                if (prefs.autoSwapFlipped) prefs.lastResolvedDirection.flipped() else prefs.lastResolvedDirection
            }
        }

        val (origin, dest) = if (effectiveDir == ResolvedDirection.HOME_TO_WORK) {
            prefs.homeStation to prefs.workStation
        } else {
            prefs.workStation to prefs.homeStation
        }

        val boardMatchesRoute = board != null &&
            board.originCrs.equals(origin.crs, ignoreCase = true) &&
            board.destinationCrs.equals(dest.crs, ignoreCase = true)

        val badge = when {
            board != null && boardMatchesRoute -> board.directionSource.badgeLabel()
            prefs.directionMode != DirectionMode.AUTO_LOCATION -> "Manual"
            prefs.autoSwapFlipped -> DirectionSource.AUTO_SWAPPED.badgeLabel()
            else -> DirectionSource.AUTO_CACHED.badgeLabel()
        }

        return LiveBoardUiState(
            origin = origin,
            destination = dest,
            directionBadge = badge,
            directionMode = prefs.directionMode,
            board = board,
            isRefreshing = transient.isRefreshing,
            errorMessage = transient.errorMessage,
            isMissingApiKey = transient.isMissingApiKey || prefs.effectiveApiKey.isBlank(),
            disruptionsExpanded = transient.disruptionsExpanded,
        )
    }

    companion object {
        fun factory(
            preferencesRepository: PreferencesRepository,
            commuteRepository: CommuteRepository,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return LiveBoardViewModel(preferencesRepository, commuteRepository) as T
            }
        }
    }
}
