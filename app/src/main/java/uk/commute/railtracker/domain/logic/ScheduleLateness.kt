package uk.commute.railtracker.domain.logic

/**
 * Pure guard preventing stale scheduled-check notifications when Doze or offline
 * connectivity delays execution well past the intended trigger time (M4).
 */
object ScheduleLateness {
    const val MAX_LATENESS_MS = 30 * 60_000L

    /**
     * Returns true when [nowEpochMillis] is strictly more than [maxLatenessMillis]
     * past [intendedTriggerAtMillis]. A non-positive [intendedTriggerAtMillis] (e.g.
     * legacy alarm without the extra) is treated as not too late.
     */
    fun isTooLate(
        intendedTriggerAtMillis: Long,
        nowEpochMillis: Long,
        maxLatenessMillis: Long = MAX_LATENESS_MS,
    ): Boolean {
        if (intendedTriggerAtMillis <= 0L) return false
        return (nowEpochMillis - intendedTriggerAtMillis) > maxLatenessMillis
    }
}
