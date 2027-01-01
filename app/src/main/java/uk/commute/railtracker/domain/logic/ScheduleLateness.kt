package uk.commute.railtracker.domain.logic

enum class ScheduleLatenessOutcome {
    RUN,
    NOTIFY_MISSED,
    SKIP_SILENTLY,
}

/**
 * Pure guard controlling how late scheduled checks behave when Doze or offline
 * connectivity delays execution past the intended trigger time (M4, P1).
 */
object ScheduleLateness {
    const val MAX_LATENESS_MS = 30 * 60_000L
    const val MAX_MISSED_NOTICE_LATENESS_MS = 3 * 60 * 60_000L

    /**
     * Classifies a scheduled check firing at [nowEpochMillis] against [intendedTriggerAtMillis]:
     * - `<= 30 min` late (or missing timestamp): [ScheduleLatenessOutcome.RUN]
     * - `> 30 min` and `<= 3 h` late: [ScheduleLatenessOutcome.NOTIFY_MISSED]
     * - `> 3 h` late: [ScheduleLatenessOutcome.SKIP_SILENTLY]
     */
    fun evaluate(
        intendedTriggerAtMillis: Long,
        nowEpochMillis: Long,
        maxRunLatenessMillis: Long = MAX_LATENESS_MS,
        maxMissedNoticeLatenessMillis: Long = MAX_MISSED_NOTICE_LATENESS_MS,
    ): ScheduleLatenessOutcome {
        if (intendedTriggerAtMillis <= 0L) return ScheduleLatenessOutcome.RUN
        val latenessMs = nowEpochMillis - intendedTriggerAtMillis
        return when {
            latenessMs <= maxRunLatenessMillis -> ScheduleLatenessOutcome.RUN
            latenessMs <= maxMissedNoticeLatenessMillis -> ScheduleLatenessOutcome.NOTIFY_MISSED
            else -> ScheduleLatenessOutcome.SKIP_SILENTLY
        }
    }

    fun isTooLate(
        intendedTriggerAtMillis: Long,
        nowEpochMillis: Long,
        maxLatenessMillis: Long = MAX_LATENESS_MS,
    ): Boolean {
        return evaluate(
            intendedTriggerAtMillis = intendedTriggerAtMillis,
            nowEpochMillis = nowEpochMillis,
            maxRunLatenessMillis = maxLatenessMillis,
        ) != ScheduleLatenessOutcome.RUN
    }
}
