package uk.commute.railtracker.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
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

        val triggerAtMillis = nextTrigger.toInstant().toEpochMilli()
        val pendingIntent = buildPendingIntent(
            scheduleId = schedule.id,
            triggerAtMillis = triggerAtMillis,
        )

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
        val pendingIntent = buildPendingIntent(scheduleId, triggerAtMillis = null)
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    /**
     * One-time upgrade cleanup (P5): disarms any alarms previously armed with the legacy
     * no-data PendingIntent scheme (pre-M8) without allocating new PendingIntents.
     * Safe to delete entirely once all installs have upgraded past 1.0.0.
     */
    fun cleanupLegacyAlarms(scheduleIds: Collection<String>) {
        for (scheduleId in scheduleIds) {
            val legacyIntent = Intent(context, ScheduleAlarmReceiver::class.java).apply {
                action = ACTION_SCHEDULED_CHECK
                putExtra(EXTRA_SCHEDULE_ID, scheduleId)
            }
            val legacyRequestCode = LEGACY_REQUEST_CODE_BASE + (scheduleId.hashCode() and 0x7FFF)
            val existing = PendingIntent.getBroadcast(
                context,
                legacyRequestCode,
                legacyIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            if (existing != null) {
                alarmManager.cancel(existing)
                existing.cancel()
            }
        }
    }

    private fun buildPendingIntent(
        scheduleId: String,
        triggerAtMillis: Long?,
    ): PendingIntent {
        val intent = Intent(context, ScheduleAlarmReceiver::class.java).apply {
            action = ACTION_SCHEDULED_CHECK
            data = buildScheduleUri(scheduleId)
            putExtra(EXTRA_SCHEDULE_ID, scheduleId)
            if (triggerAtMillis != null) {
                putExtra(EXTRA_TRIGGER_AT_MILLIS, triggerAtMillis)
            }
        }
        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildScheduleUri(scheduleId: String): Uri {
        return Uri.Builder()
            .scheme("railtracker")
            .authority("schedule")
            .appendPath(scheduleId)
            .build()
    }

    companion object {
        const val ACTION_SCHEDULED_CHECK = "uk.commute.railtracker.ACTION_SCHEDULED_CHECK"
        const val EXTRA_SCHEDULE_ID = "extra_schedule_id"
        const val EXTRA_TRIGGER_AT_MILLIS = "extra_trigger_at_millis"
        private const val LEGACY_REQUEST_CODE_BASE = 4000
    }
}
