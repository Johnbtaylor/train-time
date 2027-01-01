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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uk.commute.railtracker.data.CommuteRepository
import uk.commute.railtracker.data.api.ApiResult
import uk.commute.railtracker.data.preferences.ApiKeySaveResult
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.data.preferences.StationUpdateResult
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

    private val scheduleMutex = Mutex()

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

    private val _settingsErrorMessage = MutableStateFlow<String?>(null)
    val settingsErrorMessage: StateFlow<String?> = _settingsErrorMessage.asStateFlow()

    init {
        searchStations("")
    }

    fun clearSettingsError() {
        _settingsErrorMessage.value = null
    }

    fun markLocationPermissionRequested() {
        viewModelScope.launch {
            preferencesRepository.markLocationPermissionRequested()
        }
    }

    fun markNotificationsPermissionRequested() {
        viewModelScope.launch {
            preferencesRepository.markNotificationsPermissionRequested()
        }
    }

    fun searchStations(query: String) {
        viewModelScope.launch {
            _stationSearchResults.value = stationRepository.searchStations(query, limit = 60)
        }
    }

    fun setHomeStation(station: Station) {
        viewModelScope.launch {
            when (preferencesRepository.setHomeStation(station)) {
                StationUpdateResult.UPDATED -> {
                    WorkScheduler.cancelAutoSwapExpiryRefresh(appContext)
                    WorkScheduler.enqueueImmediateRefresh(appContext)
                }
                StationUpdateResult.IO_ERROR -> {
                    _settingsErrorMessage.value = SAVE_IO_ERROR_MSG
                }
                StationUpdateResult.REJECTED_SAME_STATION -> Unit
            }
        }
    }

    fun setWorkStation(station: Station) {
        viewModelScope.launch {
            when (preferencesRepository.setWorkStation(station)) {
                StationUpdateResult.UPDATED -> {
                    WorkScheduler.cancelAutoSwapExpiryRefresh(appContext)
                    WorkScheduler.enqueueImmediateRefresh(appContext)
                }
                StationUpdateResult.IO_ERROR -> {
                    _settingsErrorMessage.value = SAVE_IO_ERROR_MSG
                }
                StationUpdateResult.REJECTED_SAME_STATION -> Unit
            }
        }
    }

    fun setDirectionMode(mode: DirectionMode) {
        viewModelScope.launch {
            if (preferencesRepository.setDirectionMode(mode)) {
                WorkScheduler.cancelAutoSwapExpiryRefresh(appContext)
                WorkScheduler.enqueueImmediateRefresh(appContext)
            } else {
                _settingsErrorMessage.value = SAVE_IO_ERROR_MSG
            }
        }
    }

    fun setDefaultDelayThreshold(minutes: Int) {
        viewModelScope.launch {
            if (preferencesRepository.setDefaultDelayThreshold(minutes)) {
                // Reclassified locally inside DataStore; redraw widget immediately without an API call (M7).
                commuteRepository.notifyWidgetUpdated()
            } else {
                _settingsErrorMessage.value = SAVE_IO_ERROR_MSG
            }
        }
    }

    fun setPeriodicWidgetRefresh(enabled: Boolean) {
        viewModelScope.launch {
            if (preferencesRepository.setPeriodicWidgetRefreshEnabled(enabled)) {
                WorkScheduler.syncPeriodicWidgetRefresh(appContext, enabled)
            } else {
                _settingsErrorMessage.value = SAVE_IO_ERROR_MSG
            }
        }
    }

    fun saveApiKey(rawApiKey: String) {
        viewModelScope.launch {
            _apiKeySaveError.value = when (preferencesRepository.setApiKeyOverride(rawApiKey)) {
                ApiKeySaveResult.SAVED -> null
                ApiKeySaveResult.ENCRYPTION_FAILED -> "Couldn't store the key securely on this device."
                ApiKeySaveResult.IO_ERROR -> SAVE_IO_ERROR_MSG
            }
            _connectionTestState.value = ConnectionTestState.Idle
        }
    }

    /**
     * Tests the draft key without overwriting the saved key (L8c).
     */
    fun testConnection(apiKeyInput: String) {
        viewModelScope.launch {
            val prefs = preferencesRepository.currentPreferences()
            val trimmedDraft = apiKeyInput.trim()
            val keyToTest = trimmedDraft.ifEmpty { prefs.effectiveApiKey }
            _connectionTestState.value = ConnectionTestState.Testing

            when (val result = commuteRepository.testConnection(
                apiKey = keyToTest,
                origin = prefs.homeStation,
                destination = prefs.workStation,
            )) {
                is ApiResult.Success -> {
                    val board = result.data
                    val trainCount = board.trains.size
                    val unsavedHint = if (trimmedDraft.isNotEmpty() && trimmedDraft != prefs.apiKeyOverride) {
                        " Tap Save Key to store."
                    } else {
                        ""
                    }
                    _connectionTestState.value = ConnectionTestState.Success(
                        "Connected! ${board.originName} → ${board.destinationName} ($trainCount train${if (trainCount == 1) "" else "s"} found).$unsavedHint",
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
            mutateSchedulesAndReschedule { current ->
                ScheduleEdits.upsert(current, schedule)
            }
        }
    }

    fun toggleScheduleEnabled(scheduleId: String, enabled: Boolean) {
        viewModelScope.launch {
            mutateSchedulesAndReschedule { current ->
                ScheduleEdits.toggle(current, scheduleId, enabled)
            }
        }
    }

    fun deleteSchedule(scheduleId: String) {
        viewModelScope.launch {
            mutateSchedulesAndReschedule { current ->
                ScheduleEdits.delete(current, scheduleId)
            }
        }
    }

    fun rescheduleAllAlarms() {
        viewModelScope.launch {
            scheduleMutex.withLock {
                val current = preferencesRepository.currentPreferences().schedules
                alarmScheduler.rescheduleAll(current)
            }
        }
    }

    /**
     * Serializes atomic schedule storage + AlarmManager rescheduling so rapid edits
     * never reschedule alarms out of order (P4) and surfaces write failures (P3).
     */
    private suspend fun mutateSchedulesAndReschedule(
        transform: (List<NotificationSchedule>) -> List<NotificationSchedule>,
    ) {
        scheduleMutex.withLock {
            val result = preferencesRepository.updateSchedules(transform)
            if (result.saved) {
                alarmScheduler.rescheduleAll(
                    schedules = result.updated,
                    previousScheduleIds = result.previous.map { it.id }.toSet(),
                )
            } else {
                _settingsErrorMessage.value = SAVE_IO_ERROR_MSG
            }
        }
    }

    companion object {
        private const val SAVE_IO_ERROR_MSG = "Couldn't save. Try again."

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
