package uk.commute.railtracker.data.preferences

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import uk.commute.railtracker.BuildConfig
import uk.commute.railtracker.domain.logic.ApiKeyCodec
import uk.commute.railtracker.domain.logic.BoardReclassifier
import uk.commute.railtracker.domain.logic.CachingApiKeyDecoder
import uk.commute.railtracker.domain.logic.DecodedApiKey
import uk.commute.railtracker.domain.logic.DelayThreshold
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

enum class StationUpdateResult {
    UPDATED,
    REJECTED_SAME_STATION,
    IO_ERROR,
}

enum class ApiKeySaveResult {
    SAVED,
    ENCRYPTION_FAILED,
    IO_ERROR,
}

sealed interface SwapResult {
    data class Saved(val autoSwapUntil: Long?) : SwapResult
    data object Failed : SwapResult
}

data class ScheduleUpdateResult(
    val previous: List<NotificationSchedule>,
    val updated: List<NotificationSchedule>,
    val saved: Boolean,
)

data class UserPreferences(
    val homeStation: Station = Station.DEFAULT_HOME,
    val workStation: Station = Station.DEFAULT_WORK,
    val directionMode: DirectionMode = DirectionMode.AUTO_LOCATION,
    val lastResolvedDirection: ResolvedDirection = ResolvedDirection.HOME_TO_WORK,
    val autoSwapUntilEpochMillis: Long? = null,
    val apiKeyOverride: String = "",
    val storedKeyUnreadable: Boolean = false,
    val defaultDelayThresholdMinutes: Int = DelayThreshold.DEFAULT_MINUTES,
    val periodicWidgetRefreshEnabled: Boolean = true,
    val schedules: List<NotificationSchedule> = NotificationSchedule.defaultSchedules(),
    val cachedBoard: LiveBoardData? = null,
    val lastError: String? = null,
    val locationPermissionRequested: Boolean = false,
    val notificationsPermissionRequested: Boolean = false,
    val legacyAlarmCleanupDone: Boolean = false,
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
    private val keyDecoder = CachingApiKeyDecoder(keyCipher)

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

            // M12 + R1: Decode via ciphertext-keyed cache (never caches Unreadable).
            val decodedKey = keyDecoder.decode(prefs[KEY_API_KEY_OVERRIDE])
            val migrationFailed = prefs[KEY_API_KEY_MIGRATION_FAILED] == true
            val apiKeyOverride = when (decodedKey) {
                is DecodedApiKey.Available -> decodedKey.key
                DecodedApiKey.Empty, DecodedApiKey.Unreadable -> ""
            }
            val storedKeyUnreadable = decodedKey is DecodedApiKey.Unreadable ||
                (decodedKey is DecodedApiKey.Empty && migrationFailed)

            val threshold = DelayThreshold.clamp(
                prefs[KEY_DEFAULT_DELAY_THRESHOLD] ?: DelayThreshold.DEFAULT_MINUTES,
            )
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
                locationPermissionRequested = prefs[KEY_LOCATION_PERMISSION_REQUESTED] == true,
                notificationsPermissionRequested = prefs[KEY_NOTIFICATIONS_PERMISSION_REQUESTED] == true,
                legacyAlarmCleanupDone = prefs[KEY_LEGACY_ALARM_CLEANUP_DONE] == true,
            )
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    suspend fun currentPreferences(): UserPreferences = preferencesFlow.first()

    /**
     * One-time startup migration for any legacy unprefixed plaintext API key (M2, Q1).
     * Re-encrypts via [keyCipher] if possible; on failure, deletes the plaintext key from disk
     * and sets [KEY_API_KEY_MIGRATION_FAILED] so Settings prompts the user to re-enter it.
     */
    suspend fun migrateLegacyApiKeyIfNeeded() {
        safeEdit { prefs ->
            when (val action = ApiKeyCodec.planLegacyMigration(prefs[KEY_API_KEY_OVERRIDE], keyCipher)) {
                is LegacyMigrationAction.ReplaceWithEncrypted -> {
                    prefs[KEY_API_KEY_OVERRIDE] = action.encryptedValue
                    prefs.remove(KEY_API_KEY_MIGRATION_FAILED)
                }
                LegacyMigrationAction.Failed -> {
                    Log.w(TAG, "Failed to migrate legacy plaintext API key; removing plaintext from disk")
                    prefs.remove(KEY_API_KEY_OVERRIDE)
                    prefs[KEY_API_KEY_MIGRATION_FAILED] = true
                }
                LegacyMigrationAction.NoOp -> Unit
            }
        }
    }

    suspend fun markLegacyAlarmCleanupDone(): Boolean {
        return safeEdit { prefs ->
            prefs[KEY_LEGACY_ALARM_CLEANUP_DONE] = true
        }
    }

    suspend fun markLocationPermissionRequested(): Boolean {
        return safeEdit { prefs ->
            prefs[KEY_LOCATION_PERMISSION_REQUESTED] = true
        }
    }

    suspend fun markNotificationsPermissionRequested(): Boolean {
        return safeEdit { prefs ->
            prefs[KEY_NOTIFICATIONS_PERMISSION_REQUESTED] = true
        }
    }

    /**
     * Persists a new Home station if it differs from the current Work station (M6).
     * Also clears any active auto-swap and stale route error (N3).
     */
    suspend fun setHomeStation(station: Station): StationUpdateResult {
        var rejected = false
        val saved = safeEdit { prefs ->
            val currentWork = decodeStation(prefs[KEY_WORK_STATION], Station.DEFAULT_WORK)
            if (StationSelectionValidator.canSelect(station, currentWork)) {
                prefs[KEY_HOME_STATION] = json.encodeToString(station)
                prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)
                prefs.remove(KEY_LAST_ERROR)
            } else {
                rejected = true
            }
        }
        return when {
            !saved -> StationUpdateResult.IO_ERROR
            rejected -> StationUpdateResult.REJECTED_SAME_STATION
            else -> StationUpdateResult.UPDATED
        }
    }

    /**
     * Persists a new Work station if it differs from the current Home station (M6).
     * Also clears any active auto-swap and stale route error (N3).
     */
    suspend fun setWorkStation(station: Station): StationUpdateResult {
        var rejected = false
        val saved = safeEdit { prefs ->
            val currentHome = decodeStation(prefs[KEY_HOME_STATION], Station.DEFAULT_HOME)
            if (StationSelectionValidator.canSelect(station, currentHome)) {
                prefs[KEY_WORK_STATION] = json.encodeToString(station)
                prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)
                prefs.remove(KEY_LAST_ERROR)
            } else {
                rejected = true
            }
        }
        return when {
            !saved -> StationUpdateResult.IO_ERROR
            rejected -> StationUpdateResult.REJECTED_SAME_STATION
            else -> StationUpdateResult.UPDATED
        }
    }

    suspend fun setDirectionMode(mode: DirectionMode): Boolean {
        return safeEdit { prefs ->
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
    ): Boolean {
        return safeEdit { prefs ->
            prefs[KEY_LAST_RESOLVED_DIRECTION] = direction.name
            if (clearAutoSwap) {
                prefs.remove(KEY_AUTO_SWAP_UNTIL_EPOCH_MILLIS)
                prefs.remove(LEGACY_KEY_AUTO_SWAP_FLIPPED)
            }
        }
    }

    /**
     * One-tap Swap action (R2):
     * - In AUTO_LOCATION mode, toggles a temporary swap overlay that expires after [AUTO_SWAP_DURATION_MS] (60 min).
     * - In manual mode, permanently switches between HOME_TO_WORK and WORK_TO_HOME.
     * Clears [KEY_LAST_ERROR] from the previous route (N3) and returns [SwapResult.Saved] with the new
     * auto-swap expiry timestamp (or null when inactive / manual mode), or [SwapResult.Failed] on IO error.
     */
    suspend fun toggleSwapDirection(): SwapResult {
        val now = clockMillis()
        var resultingAutoSwapUntil: Long? = null
        val saved = safeEdit { prefs ->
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
        return if (saved) SwapResult.Saved(resultingAutoSwapUntil) else SwapResult.Failed
    }

    /**
     * Encrypts and stores [rawApiKey] via [keyCipher], or clears the key when blank (M2, P3).
     * Never falls back to plaintext: returns [ApiKeySaveResult.ENCRYPTION_FAILED] without modifying DataStore.
     */
    suspend fun setApiKeyOverride(rawApiKey: String): ApiKeySaveResult {
        val encodedResult = ApiKeyCodec.encode(rawApiKey, keyCipher)
        val encoded = encodedResult.getOrElse { ex ->
            Log.w(TAG, "Refusing to store API key: encryption failed", ex)
            return ApiKeySaveResult.ENCRYPTION_FAILED
        }
        val saved = safeEdit { prefs ->
            prefs.remove(KEY_API_KEY_MIGRATION_FAILED)
            if (encoded == null) {
                prefs.remove(KEY_API_KEY_OVERRIDE)
            } else {
                prefs[KEY_API_KEY_OVERRIDE] = encoded
            }
        }
        return if (saved) ApiKeySaveResult.SAVED else ApiKeySaveResult.IO_ERROR
    }

    /**
     * Persists the clamped delay threshold [DelayThreshold.MIN_MINUTES]..[DelayThreshold.MAX_MINUTES]
     * and immediately reclassifies any cached board locally without an API call (M7).
     */
    suspend fun setDefaultDelayThreshold(minutes: Int): Boolean {
        val clamped = DelayThreshold.clamp(minutes)
        return safeEdit { prefs ->
            prefs[KEY_DEFAULT_DELAY_THRESHOLD] = clamped
            prefs[KEY_CACHED_BOARD]?.let { rawBoard ->
                runCatching { json.decodeFromString<LiveBoardData>(rawBoard) }.getOrNull()?.let { board ->
                    val reclassified = BoardReclassifier.reclassify(board, clamped)
                    prefs[KEY_CACHED_BOARD] = json.encodeToString(reclassified)
                }
            }
        }
    }

    suspend fun setPeriodicWidgetRefreshEnabled(enabled: Boolean): Boolean {
        return safeEdit { prefs ->
            prefs[KEY_PERIODIC_REFRESH_ENABLED] = enabled
        }
    }

    /**
     * Atomically reads, transforms, and persists the schedule list inside a single DataStore edit (M5, P3).
     */
    suspend fun updateSchedules(
        transform: (List<NotificationSchedule>) -> List<NotificationSchedule>,
    ): ScheduleUpdateResult {
        var previous: List<NotificationSchedule> = emptyList()
        var updated: List<NotificationSchedule> = emptyList()
        val saved = safeEdit { prefs ->
            previous = decodeSchedules(prefs[KEY_SCHEDULES])
            updated = transform(previous)
            prefs[KEY_SCHEDULES] = json.encodeToString(updated)
        }
        return ScheduleUpdateResult(previous = previous, updated = updated, saved = saved)
    }

    suspend fun saveCachedBoard(board: LiveBoardData): Boolean {
        return safeEdit { prefs ->
            prefs[KEY_CACHED_BOARD] = json.encodeToString(board)
            prefs.remove(KEY_LAST_ERROR)
        }
    }

    suspend fun saveLastError(message: String?): Boolean {
        return safeEdit { prefs ->
            if (message.isNullOrBlank()) {
                prefs.remove(KEY_LAST_ERROR)
            } else {
                prefs[KEY_LAST_ERROR] = message
            }
        }
    }

    /**
     * Guards every DataStore write against transient disk/IO errors so viewModelScope coroutines
     * cannot crash the app (P3), while always rethrowing [CancellationException].
     */
    private suspend fun safeEdit(
        block: suspend (MutablePreferences) -> Unit,
    ): Boolean {
        return try {
            dataStore.edit { block(it) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "IOException writing Preferences DataStore", e)
            false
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
        private val KEY_API_KEY_MIGRATION_FAILED = booleanPreferencesKey("rdm_api_key_migration_failed")
        private val KEY_DEFAULT_DELAY_THRESHOLD = intPreferencesKey("default_delay_threshold_min")
        private val KEY_PERIODIC_REFRESH_ENABLED = booleanPreferencesKey("periodic_refresh_enabled")
        private val KEY_SCHEDULES = stringPreferencesKey("notification_schedules_json")
        private val KEY_CACHED_BOARD = stringPreferencesKey("cached_live_board_json")
        private val KEY_LAST_ERROR = stringPreferencesKey("last_error_message")
        private val KEY_LOCATION_PERMISSION_REQUESTED = booleanPreferencesKey("location_permission_requested")
        private val KEY_NOTIFICATIONS_PERMISSION_REQUESTED = booleanPreferencesKey("notifications_permission_requested")
        private val KEY_LEGACY_ALARM_CLEANUP_DONE = booleanPreferencesKey("legacy_alarm_cleanup_done")
    }
}
