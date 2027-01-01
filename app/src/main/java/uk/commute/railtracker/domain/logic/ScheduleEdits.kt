package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.domain.model.NotificationSchedule

/**
 * Pure schedule list transformations for atomic DataStore updates (M5).
 */
object ScheduleEdits {

    fun upsert(
        current: List<NotificationSchedule>,
        schedule: NotificationSchedule,
    ): List<NotificationSchedule> {
        val updated = if (current.any { it.id == schedule.id }) {
            current.map { if (it.id == schedule.id) schedule else it }
        } else {
            current + schedule
        }
        return updated.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id }))
    }

    fun toggle(
        current: List<NotificationSchedule>,
        scheduleId: String,
        enabled: Boolean,
    ): List<NotificationSchedule> {
        return current.map {
            if (it.id == scheduleId) it.copy(enabled = enabled) else it
        }
    }

    fun delete(
        current: List<NotificationSchedule>,
        scheduleId: String,
    ): List<NotificationSchedule> {
        return current.filterNot { it.id == scheduleId }
    }
}
