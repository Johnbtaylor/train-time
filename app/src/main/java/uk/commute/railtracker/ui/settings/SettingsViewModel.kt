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
import uk.commute.railtracker.domain.logic.ScheduleEdits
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

    private val _apiKeySaveError = MutableStateFlow<String?>(null)
    val apiKeySaveError: StateFlow<String?> = _apiKeySaveError.asStateFlow()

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
            if (preferencesRepository.setHomeStation(station)) {
                WorkScheduler.cancelAutoSwapExpiryRefresh(appContext)
                WorkScheduler.enqueueImmediateRefresh(appContext)
            }
        }
    }

    fun setWorkStation(station: Station) {
        viewModelScope.launch {
            if (preferencesRepository.setWorkStation(station)) {
                WorkScheduler.cancelAutoSwapExpiryRefresh(appContext)
                WorkScheduler.enqueueImmediateRefresh(appContext)
            }
        }
    }

    fun setDirectionMode(mode: DirectionMode) {
        viewModelScope.launch {
            preferencesRepository.setDirectionMode(mode)
            WorkScheduler.cancelAutoSwapExpiryRefresh(appContext)
            WorkScheduler.enqueueImmediateRefresh(appContext)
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
            val saved = preferencesRepository.setApiKeyOverride(rawApiKey)
            _apiKeySaveError.value = if (saved) {
                null
            } else {
                "Couldn't store the key securely on this device."
            }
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
            val result = preferencesRepository.updateSchedules { current ->
                ScheduleEdits.upsert(current, schedule)
            }
            alarmScheduler.rescheduleAll(
                schedules = result.updated,
                previousScheduleIds = result.previous.map { it.id }.toSet(),
            )
        }
    }

    fun toggleScheduleEnabled(scheduleId: String, enabled: Boolean) {
        viewModelScope.launch {
            val result = preferencesRepository.updateSchedules { current ->
                ScheduleEdits.toggle(current, scheduleId, enabled)
            }
            alarmScheduler.rescheduleAll(
                schedules = result.updated,
                previousScheduleIds = result.previous.map { it.id }.toSet(),
            )
        }
    }

    fun deleteSchedule(scheduleId: String) {
        viewModelScope.launch {
            val result = preferencesRepository.updateSchedules { current ->
                ScheduleEdits.delete(current, scheduleId)
            }
            alarmScheduler.rescheduleAll(
                schedules = result.updated,
                previousScheduleIds = result.previous.map { it.id }.toSet(),
            )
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
