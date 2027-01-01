package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.model.DirectionMode

class RefreshDeduperTest {

    private val now = 1_700_000_000_000L
    private val homeToWork = RouteResolver.routeFor(
        UserPreferences(directionMode = DirectionMode.HOME_TO_WORK),
        nowEpochMillis = now,
    )
    private val workToHome = RouteResolver.routeFor(
        UserPreferences(directionMode = DirectionMode.WORK_TO_HOME),
        nowEpochMillis = now,
    )

    @Test
    fun `skips duplicate same-route refresh inside window`() {
        assertTrue(
            RefreshDeduper.shouldSkip(
                previousRoute = homeToWork,
                previousStartedAtMs = now,
                route = homeToWork,
                nowMs = now + 4_999L,
                windowMs = 5_000L,
            ),
        )
    }

    @Test
    fun `does not skip at or outside window boundary`() {
        assertFalse(
            RefreshDeduper.shouldSkip(
                previousRoute = homeToWork,
                previousStartedAtMs = now,
                route = homeToWork,
                nowMs = now + 5_000L,
                windowMs = 5_000L,
            ),
        )
    }

    @Test
    fun `does not skip for a different route or when no previous refresh exists`() {
        assertFalse(
            RefreshDeduper.shouldSkip(
                previousRoute = homeToWork,
                previousStartedAtMs = now,
                route = workToHome,
                nowMs = now + 1_000L,
                windowMs = 5_000L,
            ),
        )
        assertFalse(
            RefreshDeduper.shouldSkip(
                previousRoute = null,
                previousStartedAtMs = now,
                route = homeToWork,
                nowMs = now + 1_000L,
                windowMs = 5_000L,
            ),
        )
    }

    @Test
    fun `does not skip when windowMs is zero or clock moves backwards`() {
        assertFalse(
            RefreshDeduper.shouldSkip(
                previousRoute = homeToWork,
                previousStartedAtMs = now,
                route = homeToWork,
                nowMs = now + 100L,
                windowMs = 0L,
            ),
        )
        assertFalse(
            RefreshDeduper.shouldSkip(
                previousRoute = homeToWork,
                previousStartedAtMs = now,
                route = homeToWork,
                nowMs = now - 1_000L,
                windowMs = 5_000L,
            ),
        )
    }
}
