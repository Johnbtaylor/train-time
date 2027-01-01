package uk.commute.railtracker.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Scheduled delay/cancellation check rule.
 * [daysOfWeek] uses ISO-8601 day integers (1 = Monday ... 7 = Sunday).
 */
@Serializable
data class NotificationSchedule(
    val id: String = UUID.randomUUID().toString(),
    val hour: Int,
    val minute: Int,
    val daysOfWeek: Set<Int> = WEEKDAYS,
    val delayThresholdMinutes: Int = DEFAULT_DELAY_THRESHOLD_MINUTES,
    val directionOverride: DirectionMode = DirectionMode.AUTO_LOCATION,
    val enabled: Boolean = true,
) {
    fun formattedTime(): String = "%02d:%02d".format(hour, minute)

    companion object {
        const val DEFAULT_DELAY_THRESHOLD_MINUTES = 3
        val WEEKDAYS: Set<Int> = setOf(1, 2, 3, 4, 5)
        val ALL_DAYS: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7)

        fun defaultSchedules(): List<NotificationSchedule> = listOf(
            NotificationSchedule(
                id = "default-morning-commute",
                hour = 7,
                minute = 10,
                daysOfWeek = WEEKDAYS,
                delayThresholdMinutes = DEFAULT_DELAY_THRESHOLD_MINUTES,
                directionOverride = DirectionMode.HOME_TO_WORK,
                enabled = true,
            ),
            NotificationSchedule(
                id = "default-evening-commute",
                hour = 17,
                minute = 5,
                daysOfWeek = WEEKDAYS,
                delayThresholdMinutes = DEFAULT_DELAY_THRESHOLD_MINUTES,
                directionOverride = DirectionMode.WORK_TO_HOME,
                enabled = true,
            ),
        )
    }
}
