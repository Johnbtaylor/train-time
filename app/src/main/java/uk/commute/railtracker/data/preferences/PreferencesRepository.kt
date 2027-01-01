package uk.commute.railtracker.data.preferences

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import uk.commute.railtracker.BuildConfig
import uk.commute.railtracker.domain.logic.ApiKeyCodec
import uk.commute.railtracker.domain.logic.DecodedApiKey
import uk.commute.railtracker.domain.logic.LegacyMigrationAction
import uk.commute.railtracker.domain.logic.StationSelectionValidator
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.NotificationSchedule
import uk.commute.railtracker.domain.model.ResolvedDirection
import uk.commute.railtracker.domain.model.Station
import java.io.IOException

private const val TAG = "PreferencesRepository"

private val Context.railTrackerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "uk_commute_rail_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { ex ->
        Log.w(TAG, "Preferences DataStore corrupted; resetting to defaults", ex)
        emptyPreferences()
    },
)

data class ScheduleUpdateResult(
    val previous: List<NotificationSchedule>,
    val updated: List<NotificationSchedule>,
)

data class UserPreferences(
    val homeStation: Station = Station.DEFAULT_HOME,
    val workStation: Station = Station.DEFAULT_WORK,
    val directionMode: DirectionMode = DirectionMode.AUTO_LOCATION,
    val lastResolvedDirection: ResolvedDirection = ResolvedDirection.HOME_TO_WORK,
    val autoSwapUntilEpochMillis: Long? = null,
    val apiKeyOverride: String = "",
    val storedKeyUnreadable: Boolean = false,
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
    private val keyCipher: KeyCipher = AndroidKeystoreKeyCipher,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val dataStore: DataStore<Preferences> = context.railTrackerDataStore

    val preferencesFlow: Flow<UserPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                Log.w(TAG, "IOException reading DataStore; emitting defaults", exception)
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val home = decodeStation(prefs[KEY_HOME_STATION], Station.DEFAULT_HOME)
            val work = decodeStation(prefs[KEY_WORK_STATION], Station.DEFAULT_WORK)

            val mode = prefs[KEY_DIRECTION_MODE]?.let {
                runCatching { DirectionMode.valueOf(it) }.getOrNull()
            } ?: DirectionMode.AUTO_LOCATION

            val lastDir = prefs[KEY_LAST_RESOLVED_DIRECTION]?.let {
                runCatching { ResolvedDirection.valueOf(it) }.getOrNull()
            } ?: ResolvedDirection.HOME_TO_WORK

            val autoSwapUntil = prefs[KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS]

            val decodedKey = ApiKeyCodec.decode(prefs[KEY_API_KEY_OVERRIDE], keyCipher)
            val apiKeyOverride = when (decodedKey) {
                is DecodedApiKey.Available -> decodedKey.key
                DecodedApiKey.Empty, DecodedApiKey.Unreadable -> ""
            }
            val storedKeyUnreadable = decodedKey is DecodedApiKey.Unreadable

            val threshold = (prefs[KEY_DEFAULT_DELAY_THRESHOLD] ?: NotificationSchedule.DEFAULT_DELAY_THRESHOLD_MINUTES)
                .coerceIn(1, 60)
            val periodicRefresh = prefs[KEY_PERIODIC_REFRESH_ENABLED] ?: true
            val schedules = decodeSchedules(prefs[KEY_SCHEDULES])

            val cachedBoard = prefs[KEY_CACHED_BOARD]?.let {
                runCatching { json.decodeFromString<LiveBoardData>(it) }.getOrNull()
            }

            UserPreferences(
                homeStation = home,
                workStation = work,
                directionMode = mode,
                lastResolvedDirection = lastDir,
                autoSwapUntilEpochMillis = autoSwapUntil,
                apiKeyOverride = apiKeyOverride,
                storedKeyUnreadable = storedKeyUnreadable,
                defaultDelayThresholdMinutes = threshold,
                periodicWidgetRefreshEnabled = periodicRefresh,
                schedules = schedules,
                cachedBoard = cachedBoard,
                lastError = prefs[KEY_LAST_ERROR],
            )
        }

    suspend fun currentPreferences(): UserPreferences = preferencesFlow.first()

    /**
     * One-time startup migration for any legacy unprefixed plaintext API key (M2).
     * Re-encrypts via [keyCipher] if possible; otherwise leaves unaccepted on normal reads.
     */
    suspend fun migrateLegacyApiKeyIfNeeded() {
        dataStore.edit { prefs ->
            when (val action = ApiKeyCodec.planLegacyMigration(prefs[KEY_API_KEY_OVERRIDE], keyCipher)) {
                is LegacyMigrationAction.ReplaceWithEncrypted -> {
                    prefs[KEY_API_KEY_OVERRIDE] = action.encryptedValue
                }
                LegacyMigrationAction.Failed -> {
                    Log.w(TAG, "Failed to migrate legacy plaintext API key to Keystore encryption")
                }
                LegacyMigrationAction.NoOp -> Unit
            }
        }
    }

    /**
     * Persists a new Home station if it differs from the current Work station (M6).
     * Also clears any active auto-swap and stale route error (N3).
     * Returns true if updated, false if rejected as identical to Work.
     */
    suspend fun setHomeStation(station: Station): Boolean {
        var applied = false
        dataStore.edit { prefs ->
            val currentWork = decodeStation(prefs[KEY_WORK_STATION], Station.DEFAULT_WORK)
            if (StationSelectionValidator.canSelect(station, currentWork)) {
                prefs[KEY_HOME_STATION] = json.encodeToString(station)
                prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)
                prefs.remove(KEY_LAST_ERROR)
                applied = true
            }
        }
        return applied
    }

    /**
     * Persists a new Work station if it differs from the current Home station (M6).
     * Also clears any active auto-swap and stale route error (N3).
     * Returns true if updated, false if rejected as identical to Home.
     */
    suspend fun setWorkStation(station: Station): Boolean {
        var applied = false
        dataStore.edit { prefs ->
            val currentHome = decodeStation(prefs[KEY_HOME_STATION], Station.DEFAULT_HOME)
            if (StationSelectionValidator.canSelect(station, currentHome)) {
                prefs[KEY_WORK_STATION] = json.encodeToString(station)
                prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)
                prefs.remove(KEY_LAST_ERROR)
                applied = true
            }
        }
        return applied
    }

    suspend fun setDirectionMode(mode: DirectionMode) {
        dataStore.edit { prefs ->
            prefs[KEY_DIRECTION_MODE] = mode.name
            prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
            prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)
            prefs.remove(KEY_LAST_ERROR)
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
     * Clears [KEY_LAST_ERROR] from the previous route (N3) and returns the new auto-swap expiry timestamp
     * (or null when inactive / manual mode) so callers can sync expiry refresh work (N2).
     */
    suspend fun toggleSwapDirection(): Long? {
        val now = clockMillis()
        var resultingAutoSwapUntil: Long? = null
        dataStore.edit { prefs ->
            val mode = prefs[KEY_DIRECTION_MODE]?.let {
                runCatching { DirectionMode.valueOf(it) }.getOrNull()
            } ?: DirectionMode.AUTO_LOCATION

            prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)
            prefs.remove(KEY_LAST_ERROR)

            when (mode) {
                DirectionMode.AUTO_LOCATION -> {
                    val currentUntil = prefs[KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS]
                    val currentlyActive = currentUntil != null && now < currentUntil
                    if (currentlyActive) {
                        prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                        resultingAutoSwapUntil = null
                    } else {
                        val until = now + AUTO_SWAP_DURATION_MS
                        prefs[KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS] = until
                        resultingAutoSwapUntil = until
                    }
                }
                DirectionMode.HOME_TO_WORK -> {
                    prefs[KEY_DIRECTION_MODE] = DirectionMode.WORK_TO_HOME.name
                    prefs[KEY_LAST_RESOLVED_DIRECTION] = ResolvedDirection.WORK_TO_HOME.name
                    prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                    resultingAutoSwapUntil = null
                }
                DirectionMode.WORK_TO_HOME -> {
                    prefs[KEY_DIRECTION_MODE] = DirectionMode.HOME_TO_WORK.name
                    prefs[KEY_LAST_RESOLVED_DIRECTION] = ResolvedDirection.HOME_TO_WORK.name
                    prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                    resultingAutoSwapUntil = null
                }
            }
        }
        return resultingAutoSwapUntil
    }

    /**
     * Encrypts and stores [rawApiKey] via [keyCipher], or clears the key when blank (M2).
     * Never falls back to plaintext: returns false without modifying DataStore if encryption fails.
     */
    suspend fun setApiKeyOverride(rawApiKey: String): Boolean {
        val encodedResult = ApiKeyCodec.encode(rawApiKey, keyCipher)
        val encoded = encodedResult.getOrElse { ex ->
            Log.w(TAG, "Refusing to store API key: encryption failed", ex)
            return false
        }
        dataStore.edit { prefs ->
            if (encoded == null) {
                prefs.remove(KEY_API_KEY_OVERRIDE)
            } else {
                prefs[KEY_API_KEY_OVERRIDE] = encoded
            }
        }
        return true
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

    /**
     * Atomically reads, transforms, and persists the schedule list inside a single DataStore edit (M5).
     */
    suspend fun updateSchedules(
        transform: (List<NotificationSchedule>) -> List<NotificationSchedule>,
    ): ScheduleUpdateResult {
        var previous: List<NotificationSchedule> = emptyList()
        var updated: List<NotificationSchedule> = emptyList()
        dataStore.edit { prefs ->
            previous = decodeSchedules(prefs[KEY_SCHEDULES])
            updated = transform(previous)
            prefs[KEY_SCHEDULES] = json.encodeToString(updated)
        }
        return ScheduleUpdateResult(previous = previous, updated = updated)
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

    private fun decodeStation(raw: String?, fallback: Station): Station {
        return raw?.let { runCatching { json.decodeFromString<Station>(it) }.getOrNull() } ?: fallback
    }

    private fun decodeSchedules(raw: String?): List<NotificationSchedule> {
        return raw?.let {
            runCatching { json.decodeFromString<List<NotificationSchedule>>(it) }.getOrNull()
        } ?: NotificationSchedule.defaultSchedules()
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
