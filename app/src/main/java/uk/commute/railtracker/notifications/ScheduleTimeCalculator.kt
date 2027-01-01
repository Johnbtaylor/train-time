package uk.commute.railtracker.notifications

import uk.commute.railtracker.domain.model.NotificationSchedule
import java.time.ZonedDateTime

object ScheduleTimeCalculator {
    /**
     * Computes the next trigger instant strictly after [now] for the given [schedule].
     * Returns null if [schedule.enabled] is false or [schedule.daysOfWeek] is empty.
     */
    fun nextTriggerTime(
        schedule: NotificationSchedule,
        now: ZonedDateTime = ZonedDateTime.now(),
    ): ZonedDateTime? {
        if (!schedule.enabled || schedule.daysOfWeek.isEmpty()) return null

        val targetHour = schedule.hour.coerceIn(0, 23)
        val targetMinute = schedule.minute.coerceIn(0, 59)

        for (daysAhead in 0L..7L) {
            val candidateDate = now.toLocalDate().plusDays(daysAhead)
            val isoDayOfWeek = candidateDate.dayOfWeek.value // 1 = Monday .. 7 = Sunday
            if (isoDayOfWeek !in schedule.daysOfWeek) continue

            val candidate = candidateDate
                .atTime(targetHour, targetMinute)
                .atZone(now.zone)

            if (candidate.isAfter(now)) {
                return candidate
            }
        }
        return null
    }
}
