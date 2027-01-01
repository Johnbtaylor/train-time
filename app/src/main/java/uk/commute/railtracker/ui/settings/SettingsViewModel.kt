package uk.commute.railtracker.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import uk.commute.railtracker.data.CommuteRepository
import uk.commute.railtracker.data.api.ApiResult
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.data.stations.StationRepository
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.NotificationSchedule
import uk.commute.railtracker.domain.model.Station
import uk.commute.railtracker.notifications.AlarmScheduler
import uk.commute.railtracker.work.WorkScheduler

sealed class ConnectionTestState {
    data object Idle : ConnectionTestState()
    data object Testing : ConnectionTestState()
    data class Success(val message: String) : ConnectionTestState()
    data class Failure(val message: String) : ConnectionTestState()
}

class SettingsViewModel(
    private val appContext: Context,
    private val preferencesRepository: PreferencesRepository,
    private val stationRepository: StationRepository,
    private val commuteRepository: CommuteRepository,
    private val alarmScheduler: AlarmScheduler,
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = preferencesRepository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = UserPreferences(),
        )

    private val _stationSearchResults = MutableStateFlow<List<Station>>(emptyList())
    val stationSearchResults: StateFlow<List<Station>> = _stationSearchResults.asStateFlow()

    private val _connectionTestState = MutableStateFlow<ConnectionTestState>(ConnectionTestState.Idle)
    val connectionTestState: StateFlow<ConnectionTestState> = _connectionTestState.asStateFlow()

    init {
        searchStations("")
    }

    fun searchStations(query: String) {
        viewModelScope.launch {
            _stationSearchResults.value = stationRepository.searchStations(query, limit = 60)
        }
    }

    fun setHomeStation(station: Station) {
        viewModelScope.launch {
            preferencesRepository.setHomeStation(station)
            WorkScheduler.enqueueImmediateRefresh(appContext, swapFirst = false)
        }
    }

    fun setWorkStation(station: Station) {
        viewModelScope.launch {
            preferencesRepository.setWorkStation(station)
            WorkScheduler.enqueueImmediateRefresh(appContext, swapFirst = false)
        }
    }

    fun setDirectionMode(mode: DirectionMode) {
        viewModelScope.launch {
            preferencesRepository.setDirectionMode(mode)
            WorkScheduler.enqueueImmediateRefresh(appContext, swapFirst = false)
        }
    }

    fun setDefaultDelayThreshold(minutes: Int) {
        viewModelScope.launch {
            preferencesRepository.setDefaultDelayThreshold(minutes)
        }
    }

    fun setPeriodicWidgetRefresh(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setPeriodicWidgetRefreshEnabled(enabled)
            WorkScheduler.syncPeriodicWidgetRefresh(appContext, enabled)
        }
    }

    fun saveApiKey(rawApiKey: String) {
        viewModelScope.launch {
            preferencesRepository.setApiKeyOverride(rawApiKey)
            _connectionTestState.value = ConnectionTestState.Idle
        }
    }

    fun testConnection(apiKeyInput: String) {
        viewModelScope.launch {
            val prefs = preferencesRepository.currentPreferences()
            val keyToTest = apiKeyInput.trim().ifEmpty { prefs.effectiveApiKey }
            _connectionTestState.value = ConnectionTestState.Testing

            when (val result = commuteRepository.testConnection(
                apiKey = keyToTest,
                origin = prefs.homeStation,
                destination = prefs.workStation,
            )) {
                is ApiResult.Success -> {
                    val board = result.data
                    val trainCount = board.trains.size
                    _connectionTestState.value = ConnectionTestState.Success(
                        "Connected! ${board.originName} → ${board.destinationName} ($trainCount train${if (trainCount == 1) "" else "s"} found)",
                    )
                }
                is ApiResult.Error -> {
                    _connectionTestState.value = ConnectionTestState.Failure(result.message)
                }
            }
        }
    }

    fun upsertSchedule(schedule: NotificationSchedule) {
        viewModelScope.launch {
            val current = preferencesRepository.currentPreferences().schedules
            val previousIds = current.map { it.id }.toSet()
            val updated = if (current.any { it.id == schedule.id }) {
                current.map { if (it.id == schedule.id) schedule else it }
            } else {
                current + schedule
            }.sortedWith(compareBy({ it.hour }, { it.minute }))

            preferencesRepository.saveSchedules(updated)
            alarmScheduler.rescheduleAll(updated, previousIds)
        }
    }

    fun toggleScheduleEnabled(scheduleId: String, enabled: Boolean) {
        viewModelScope.launch {
            val current = preferencesRepository.currentPreferences().schedules
            val updated = current.map {
                if (it.id == scheduleId) it.copy(enabled = enabled) else it
            }
            preferencesRepository.saveSchedules(updated)
            alarmScheduler.rescheduleAll(updated)
        }
    }

    fun deleteSchedule(scheduleId: String) {
        viewModelScope.launch {
            val current = preferencesRepository.currentPreferences().schedules
            val previousIds = current.map { it.id }.toSet()
            val updated = current.filterNot { it.id == scheduleId }
            preferencesRepository.saveSchedules(updated)
            alarmScheduler.rescheduleAll(updated, previousIds)
        }
    }

    fun rescheduleAllAlarms() {
        viewModelScope.launch {
            val current = preferencesRepository.currentPreferences().schedules
            alarmScheduler.rescheduleAll(current)
        }
    }

    companion object {
        fun factory(
            appContext: Context,
            preferencesRepository: PreferencesRepository,
            stationRepository: StationRepository,
            commuteRepository: CommuteRepository,
            alarmScheduler: AlarmScheduler,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SettingsViewModel(
                    appContext = appContext,
                    preferencesRepository = preferencesRepository,
                    stationRepository = stationRepository,
                    commuteRepository = commuteRepository,
                    alarmScheduler = alarmScheduler,
                ) as T
            }
        }
    }
}
