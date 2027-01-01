package uk.commute.railtracker.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import uk.commute.railtracker.domain.model.NotificationSchedule
import java.time.ZonedDateTime

class AlarmScheduler(
    private val context: Context,
) {
    private val alarmManager: AlarmManager =
        context.getSystemService(AlarmManager::class.java)

    fun canScheduleExactAlarms(): Boolean = alarmManager.canScheduleExactAlarms()

    fun rescheduleAll(
        schedules: List<NotificationSchedule>,
        previousScheduleIds: Set<String> = emptySet(),
    ) {
        val currentIds = schedules.map { it.id }.toSet()
        for (removedId in previousScheduleIds - currentIds) {
            cancelSchedule(removedId)
        }
        for (schedule in schedules) {
            if (schedule.enabled) {
                scheduleNext(schedule)
            } else {
                cancelSchedule(schedule.id)
            }
        }
    }

    fun scheduleNext(
        schedule: NotificationSchedule,
        now: ZonedDateTime = ZonedDateTime.now(),
    ): ZonedDateTime? {
        val nextTrigger = ScheduleTimeCalculator.nextTriggerTime(schedule, now)
        if (nextTrigger == null) {
            cancelSchedule(schedule.id)
            return null
        }

        val pendingIntent = buildPendingIntent(schedule.id)
        val triggerAtMillis = nextTrigger.toInstant().toEpochMilli()

        if (alarmManager.canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent,
            )
        } else {
            // Graceful fallback when user hasn't yet enabled Exact Alarms permission
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent,
            )
        }
        return nextTrigger
    }

    fun cancelSchedule(scheduleId: String) {
        val pendingIntent = buildPendingIntent(scheduleId)
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    private fun buildPendingIntent(scheduleId: String): PendingIntent {
        val intent = Intent(context, ScheduleAlarmReceiver::class.java).apply {
            action = ACTION_SCHEDULED_CHECK
            putExtra(EXTRA_SCHEDULE_ID, scheduleId)
        }
        val requestCode = REQUEST_CODE_BASE + (scheduleId.hashCode() and 0x7FFF)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ACTION_SCHEDULED_CHECK = "uk.commute.railtracker.ACTION_SCHEDULED_CHECK"
        const val EXTRA_SCHEDULE_ID = "extra_schedule_id"
        private const val REQUEST_CODE_BASE = 4000
    }
}
