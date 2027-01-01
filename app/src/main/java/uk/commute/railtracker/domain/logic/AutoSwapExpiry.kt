package uk.commute.railtracker.domain.logic

/**
 * Pure delay calculation for scheduling an auto-swap expiry refresh (N2).
 */
object AutoSwapExpiry {
    /**
     * Returns the milliseconds until [autoSwapUntilEpochMillis] expires relative to [nowEpochMillis],
     * `0L` if already expired, or `null` if no auto-swap timestamp is set.
     */
    fun delayUntilExpiryMillis(
        autoSwapUntilEpochMillis: Long?,
        nowEpochMillis: Long,
    ): Long? {
        val until = autoSwapUntilEpochMillis ?: return null
        return (until - nowEpochMillis).coerceAtLeast(0L)
    }
}
