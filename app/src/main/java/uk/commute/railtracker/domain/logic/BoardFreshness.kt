package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.domain.model.ActiveRoute
import uk.commute.railtracker.domain.model.LiveBoardData
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure freshness evaluation and timestamp formatting helpers for the app screen and Glance widget (H4).
 */
object BoardFreshness {
    const val AUTO_REFRESH_AGE_MS = 2 * 60_000L
    const val STALE_WARNING_AGE_MS = 10 * 60_000L

    private val TIME_ONLY_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
    private val DATE_TIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.UK)

    /**
     * Resolves the best epoch millis representing when [board] was last refreshed.
     * Prefers [LiveBoardData.updatedEpochMillis] when populated, falling back to parsing [LiveBoardData.generatedAt].
     */
    fun boardTimestampMillis(board: LiveBoardData): Long? {
        if (board.updatedEpochMillis > 0L) return board.updatedEpochMillis
        val raw = board.generatedAt.takeIf { it.isNotBlank() } ?: return null
        return runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
    }

    /**
     * Returns true when returning to the app should trigger a refresh:
     * missing board, route mismatch, or cached board older than [AUTO_REFRESH_AGE_MS] (2 min).
     */
    fun needsRefreshOnStart(
        board: LiveBoardData?,
        activeRoute: ActiveRoute,
        nowEpochMillis: Long,
        maxAgeMillis: Long = AUTO_REFRESH_AGE_MS,
    ): Boolean {
        if (board == null || !RouteResolver.matchesRoute(board, activeRoute)) return true
        val updatedAt = boardTimestampMillis(board) ?: return true
        val ageMs = nowEpochMillis - updatedAt
        return ageMs >= maxAgeMillis || ageMs < 0L
    }

    /**
     * Returns true when the cached board is older than [STALE_WARNING_AGE_MS] (10 min).
     */
    fun isStale(
        board: LiveBoardData?,
        nowEpochMillis: Long,
        staleThresholdMillis: Long = STALE_WARNING_AGE_MS,
    ): Boolean {
        if (board == null) return false
        val updatedAt = boardTimestampMillis(board) ?: return true
        return (nowEpochMillis - updatedAt) >= staleThresholdMillis
    }

    /**
     * Formats an app footer label with relative age for same-day updates and explicit date for older days.
     */
    fun formatAppUpdatedLabel(
        board: LiveBoardData?,
        nowEpochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (board == null) return "Not updated yet"
        val updatedAt = boardTimestampMillis(board) ?: return "Not updated yet"
        val updatedZoned = Instant.ofEpochMilli(updatedAt).atZone(zoneId)
        val nowZoned = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId)

        if (updatedZoned.toLocalDate() != nowZoned.toLocalDate()) {
            return "Updated ${DATE_TIME_FORMATTER.format(updatedZoned)}"
        }

        val ageMinutes = ((nowEpochMillis - updatedAt) / 60_000L).coerceAtLeast(0L)
        val timeText = TIME_ONLY_FORMATTER.format(updatedZoned)
        return when {
            ageMinutes < 1L -> "Updated just now ($timeText)"
            ageMinutes == 1L -> "Updated 1 min ago ($timeText)"
            ageMinutes < 60L -> "Updated $ageMinutes min ago ($timeText)"
            else -> {
                val hours = ageMinutes / 60L
                val hourUnit = if (hours == 1L) "hr" else "hrs"
                "Updated $hours $hourUnit ago ($timeText)"
            }
        }
    }

    /**
     * Formats an absolute timestamp suitable for static Glance widget RemoteViews snapshots
     * (avoids drifting relative text when the widget is not redrawn every minute).
     */
    fun formatWidgetUpdatedLabel(
        board: LiveBoardData?,
        nowEpochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (board == null) return "Tap refresh to load"
        val updatedAt = boardTimestampMillis(board) ?: return "Tap refresh to load"
        val updatedZoned = Instant.ofEpochMilli(updatedAt).atZone(zoneId)
        val nowZoned = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId)

        return if (updatedZoned.toLocalDate() == nowZoned.toLocalDate()) {
            "Updated ${TIME_ONLY_FORMATTER.format(updatedZoned)}"
        } else {
            "Updated ${DATE_TIME_FORMATTER.format(updatedZoned)}"
        }
    }
}
