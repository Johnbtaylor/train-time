package uk.commute.railtracker.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import uk.commute.railtracker.BuildConfig
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.NotificationSchedule
import uk.commute.railtracker.domain.model.ResolvedDirection
import uk.commute.railtracker.domain.model.Station

private val Context.railTrackerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "uk_commute_rail_prefs",
)

data class UserPreferences(
    val homeStation: Station = Station.DEFAULT_HOME,
    val workStation: Station = Station.DEFAULT_WORK,
    val directionMode: DirectionMode = DirectionMode.AUTO_LOCATION,
    val lastResolvedDirection: ResolvedDirection = ResolvedDirection.HOME_TO_WORK,
    val autoSwapUntilEpochMillis: Long? = null,
    val apiKeyOverride: String = "",
    val defaultDelayThresholdMinutes: Int = NotificationSchedule.DEFAULT_DELAY_THRESHOLD_MINUTES,
    val periodicWidgetRefreshEnabled: Boolean = true,
    val schedules: List<NotificationSchedule> = NotificationSchedule.defaultSchedules(),
    val cachedBoard: LiveBoardData? = null,
    val lastError: String? = null,
) {
    val effectiveApiKey: String
        get() = apiKeyOverride.trim().ifEmpty { BuildConfig.RDM_API_KEY.trim() }

    val hasBuildConfigKey: Boolean
        get() = BuildConfig.RDM_API_KEY.isNotBlank()

    fun isAutoSwapActive(nowEpochMillis: Long): Boolean {
        val until = autoSwapUntilEpochMillis ?: return false
        return nowEpochMillis < until
    }
}

class PreferencesRepository(
    private val context: Context,
    private val json: Json,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val dataStore: DataStore<Preferences> = context.railTrackerDataStore

    val preferencesFlow: Flow<UserPreferences> = dataStore.data.map { prefs ->
        val home = prefs[KEY_HOME_STATION]?.let {
            runCatching { json.decodeFromString<Station>(it) }.getOrNull()
        } ?: Station.DEFAULT_HOME

        val work = prefs[KEY_WORK_STATION]?.let {
            runCatching { json.decodeFromString<Station>(it) }.getOrNull()
        } ?: Station.DEFAULT_WORK

        val mode = prefs[KEY_DIRECTION_MODE]?.let {
            runCatching { DirectionMode.valueOf(it) }.getOrNull()
        } ?: DirectionMode.AUTO_LOCATION

        val lastDir = prefs[KEY_LAST_RESOLVED_DIRECTION]?.let {
            runCatching { ResolvedDirection.valueOf(it) }.getOrNull()
        } ?: ResolvedDirection.HOME_TO_WORK

        val autoSwapUntil = prefs[KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS]
        val decryptedKey = ApiKeyCrypto.decrypt(prefs[KEY_API_KEY_OVERRIDE]).orEmpty()
        val threshold = (prefs[KEY_DEFAULT_DELAY_THRESHOLD] ?: NotificationSchedule.DEFAULT_DELAY_THRESHOLD_MINUTES)
            .coerceIn(1, 60)
        val periodicRefresh = prefs[KEY_PERIODIC_REFRESH_ENABLED] ?: true

        val schedules = prefs[KEY_SCHEDULES]?.let {
            runCatching { json.decodeFromString<List<NotificationSchedule>>(it) }.getOrNull()
        } ?: NotificationSchedule.defaultSchedules()

        val cachedBoard = prefs[KEY_CACHED_BOARD]?.let {
            runCatching { json.decodeFromString<LiveBoardData>(it) }.getOrNull()
        }

        UserPreferences(
            homeStation = home,
            workStation = work,
            directionMode = mode,
            lastResolvedDirection = lastDir,
            autoSwapUntilEpochMillis = autoSwapUntil,
            apiKeyOverride = decryptedKey,
            defaultDelayThresholdMinutes = threshold,
            periodicWidgetRefreshEnabled = periodicRefresh,
            schedules = schedules,
            cachedBoard = cachedBoard,
            lastError = prefs[KEY_LAST_ERROR],
        )
    }

    suspend fun currentPreferences(): UserPreferences = preferencesFlow.first()

    suspend fun setHomeStation(station: Station) {
        dataStore.edit { prefs ->
            prefs[KEY_HOME_STATION] = json.encodeToString(station)
            prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
            prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)
        }
    }

    suspend fun setWorkStation(station: Station) {
        dataStore.edit { prefs ->
            prefs[KEY_WORK_STATION] = json.encodeToString(station)
            prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
            prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)
        }
    }

    suspend fun setDirectionMode(mode: DirectionMode) {
        dataStore.edit { prefs ->
            prefs[KEY_DIRECTION_MODE] = mode.name
            prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
            prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)
            if (mode == DirectionMode.HOME_TO_WORK) {
                prefs[KEY_LAST_RESOLVED_DIRECTION] = ResolvedDirection.HOME_TO_WORK.name
            } else if (mode == DirectionMode.WORK_TO_HOME) {
                prefs[KEY_LAST_RESOLVED_DIRECTION] = ResolvedDirection.WORK_TO_HOME.name
            }
        }
    }

    suspend fun setLastResolvedDirection(
        direction: ResolvedDirection,
        clearAutoSwap: Boolean = false,
    ) {
        dataStore.edit { prefs ->
            prefs[KEY_LAST_RESOLVED_DIRECTION] = direction.name
            if (clearAutoSwap) {
                prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)
            }
        }
    }

    /**
     * One-tap Swap action:
     * - In AUTO_LOCATION mode, toggles a temporary swap overlay that expires after [AUTO_SWAP_DURATION_MS] (60 min).
     * - In manual mode, permanently switches between HOME_TO_WORK and WORK_TO_HOME.
     */
    suspend fun toggleSwapDirection() {
        val now = clockMillis()
        dataStore.edit { prefs ->
            val mode = prefs[KEY_DIRECTION_MODE]?.let {
                runCatching { DirectionMode.valueOf(it) }.getOrNull()
            } ?: DirectionMode.AUTO_LOCATION

            prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)

            when (mode) {
                DirectionMode.AUTO_LOCATION -> {
                    val currentUntil = prefs[KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS]
                    val currentlyActive = currentUntil != null && now < currentUntil
                    if (currentlyActive) {
                        prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                    } else {
                        prefs[KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS] = now + AUTO_SWAP_DURATION_MS
                    }
                }
                DirectionMode.HOME_TO_WORK -> {
                    prefs[KEY_DIRECTION_MODE] = DirectionMode.WORK_TO_HOME.name
                    prefs[KEY_LAST_RESOLVED_DIRECTION] = ResolvedDirection.WORK_TO_HOME.name
                    prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                }
                DirectionMode.WORK_TO_HOME -> {
                    prefs[KEY_DIRECTION_MODE] = DirectionMode.HOME_TO_WORK.name
                    prefs[KEY_LAST_RESOLVED_DIRECTION] = ResolvedDirection.HOME_TO_WORK.name
                    prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                }
            }
        }
    }

    suspend fun setApiKeyOverride(rawApiKey: String) {
        val trimmed = rawApiKey.trim()
        dataStore.edit { prefs ->
            if (trimmed.isEmpty()) {
                prefs.remove(KEY_API_KEY_OVERRIDE)
            } else {
                prefs[KEY_API_KEY_OVERRIDE] = ApiKeyCrypto.encrypt(trimmed)
            }
        }
    }

    suspend fun setDefaultDelayThreshold(minutes: Int) {
        dataStore.edit { prefs ->
            prefs[KEY_DEFAULT_DELAY_THRESHOLD] = minutes.coerceIn(1, 60)
        }
    }

    suspend fun setPeriodicWidgetRefreshEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_PERIODIC_REFRESH_ENABLED] = enabled
        }
    }

    suspend fun saveSchedules(schedules: List<NotificationSchedule>) {
        dataStore.edit { prefs ->
            prefs[KEY_SCHEDULES] = json.encodeToString(schedules)
        }
    }

    suspend fun saveCachedBoard(board: LiveBoardData) {
        dataStore.edit { prefs ->
            prefs[KEY_CACHED_BOARD] = json.encodeToString(board)
            prefs.remove(KEY_LAST_ERROR)
        }
    }

    suspend fun saveLastError(message: String?) {
        dataStore.edit { prefs ->
            if (message.isNullOrBlank()) {
                prefs.remove(KEY_LAST_ERROR)
            } else {
                prefs[KEY_LAST_ERROR] = message
            }
        }
    }

    companion object {
        const val AUTO_SWAP_DURATION_MS = 60 * 60_000L

        private val KEY_HOME_STATION = stringPreferencesKey("home_station_json")
        private val KEY_WORK_STATION = stringPreferencesKey("work_station_json")
        private val KEY_DIRECTION_MODE = stringPreferencesKey("direction_mode")
        private val KEY_LAST_RESOLVED_DIRECTION = stringPreferencesKey("last_resolved_direction")
        private val KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS = longPreferencesKey("auto_swap_until_epoch_millis")
        private val LEGACY_KEY_AUTO_SWAP_FLIPPED = booleanPreferencesKey("auto_swap_flipped")
        private val KEY_API_KEY_OVERRIDE = stringPreferencesKey("rdm_api_key_encrypted")
        private val KEY_DEFAULT_DELAY_THRESHOLD = intPreferencesKey("default_delay_threshold_min")
        private val KEY_PERIODIC_REFRESH_ENABLED = booleanPreferencesKey("periodic_refresh_enabled")
        private val KEY_SCHEDULES = stringPreferencesKey("notification_schedules_json")
        private val KEY_CACHED_BOARD = stringPreferencesKey("cached_live_board_json")
        private val KEY_LAST_ERROR = stringPreferencesKey("last_error_message")
    }
}
