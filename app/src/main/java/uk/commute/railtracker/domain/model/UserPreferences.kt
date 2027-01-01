package uk.commute.railtracker.domain.model

import uk.commute.railtracker.BuildConfig
import uk.commute.railtracker.domain.logic.DelayThreshold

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
