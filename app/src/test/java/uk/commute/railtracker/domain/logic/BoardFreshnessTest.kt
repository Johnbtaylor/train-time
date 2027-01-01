package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.LiveBoardData
import java.time.ZoneId
import java.time.ZonedDateTime

class BoardFreshnessTest {

    private val londonZone = ZoneId.of("Europe/London")
    private val baseTime = ZonedDateTime.of(2026, 5, 1, 7, 5, 0, 0, londonZone).toInstant().toEpochMilli()
    private val kglToEus = RouteResolver.routeFor(
        UserPreferences(directionMode = DirectionMode.HOME_TO_WORK),
        nowEpochMillis = baseTime,
    )

    private fun boardAt(updatedMillis: Long, origin: String = "KGL", dest: String = "EUS") = LiveBoardData(
        originCrs = origin,
        originName = origin,
        destinationCrs = dest,
        destinationName = dest,
        generatedAt = "",
        updatedEpochMillis = updatedMillis,
    )

    @Test
    fun `needsRefreshOnStart triggers for null board, route mismatch, or age at least 2 minutes`() {
        assertTrue(BoardFreshness.needsRefreshOnStart(null, kglToEus, baseTime))

        val mismatched = boardAt(baseTime, origin = "EUS", dest = "KGL")
        assertTrue(BoardFreshness.needsRefreshOnStart(mismatched, kglToEus, baseTime))

        val fresh = boardAt(baseTime)
        assertFalse(BoardFreshness.needsRefreshOnStart(fresh, kglToEus, baseTime + 119_000L))
        assertTrue(BoardFreshness.needsRefreshOnStart(fresh, kglToEus, baseTime + 120_000L))
    }

    @Test
    fun `isStale returns true at or after 10 minutes`() {
        val board = boardAt(baseTime)
        assertFalse(BoardFreshness.isStale(null, baseTime))
        assertFalse(BoardFreshness.isStale(board, baseTime + 9 * 60_000L + 59_000L))
        assertTrue(BoardFreshness.isStale(board, baseTime + 10 * 60_000L))
    }

    @Test
    fun `formatAppUpdatedLabel formats relative age for same day and date for prior day`() {
        assertEquals("Not updated yet", BoardFreshness.formatAppUpdatedLabel(null, baseTime, londonZone))

        val board = boardAt(baseTime)
        assertEquals(
            "Updated just now (07:05)",
            BoardFreshness.formatAppUpdatedLabel(board, baseTime + 30_000L, londonZone),
        )
        assertEquals(
            "Updated 1 min ago (07:05)",
            BoardFreshness.formatAppUpdatedLabel(board, baseTime + 60_000L, londonZone),
        )
        assertEquals(
            "Updated 12 min ago (07:05)",
            BoardFreshness.formatAppUpdatedLabel(board, baseTime + 12 * 60_000L, londonZone),
        )
        assertEquals(
            "Updated 2 hrs ago (07:05)",
            BoardFreshness.formatAppUpdatedLabel(board, baseTime + 2 * 60 * 60_000L, londonZone),
        )

        val nextDay = ZonedDateTime.of(2026, 5, 2, 7, 5, 0, 0, londonZone).toInstant().toEpochMilli()
        assertEquals(
            "Updated 1 May, 07:05",
            BoardFreshness.formatAppUpdatedLabel(board, nextDay, londonZone),
        )
    }

    @Test
    fun `formatWidgetUpdatedLabel formats absolute time on same day and date on prior day`() {
        assertEquals("Tap refresh to load", BoardFreshness.formatWidgetUpdatedLabel(null, baseTime, londonZone))

        val board = boardAt(baseTime)
        assertEquals(
            "Updated 07:05",
            BoardFreshness.formatWidgetUpdatedLabel(board, baseTime + 30 * 60_000L, londonZone),
        )

        val nextDay = ZonedDateTime.of(2026, 5, 2, 9, 0, 0, 0, londonZone).toInstant().toEpochMilli()
        assertEquals(
            "Updated 1 May, 07:05",
            BoardFreshness.formatWidgetUpdatedLabel(board, nextDay, londonZone),
        )
    }
}
