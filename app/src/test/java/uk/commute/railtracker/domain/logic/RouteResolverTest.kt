package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.DirectionSource
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.ResolvedDirection
import uk.commute.railtracker.domain.model.Station

class RouteResolverTest {

    private val now = 1_700_000_000_000L

    @Test
    fun `manual HOME_TO_WORK ignores cached direction and active auto-swap`() {
        val prefs = UserPreferences(
            directionMode = DirectionMode.HOME_TO_WORK,
            lastResolvedDirection = ResolvedDirection.WORK_TO_HOME,
            autoSwapUntilEpochMillis = now + PreferencesRepository.AUTO_SWAP_DURATION_MS,
        )

        val route = RouteResolver.routeFor(prefs = prefs, nowEpochMillis = now)
        assertEquals(Station.DEFAULT_HOME, route.origin)
        assertEquals(Station.DEFAULT_WORK, route.destination)
        assertEquals(ResolvedDirection.HOME_TO_WORK, route.resolvedDirection)
        assertEquals(DirectionSource.MANUAL_HOME_TO_WORK, route.source)
    }

    @Test
    fun `manual WORK_TO_HOME returns work to home`() {
        val prefs = UserPreferences(
            directionMode = DirectionMode.WORK_TO_HOME,
            lastResolvedDirection = ResolvedDirection.HOME_TO_WORK,
        )

        val route = RouteResolver.routeFor(prefs = prefs, nowEpochMillis = now)
        assertEquals(Station.DEFAULT_WORK, route.origin)
        assertEquals(Station.DEFAULT_HOME, route.destination)
        assertEquals(ResolvedDirection.WORK_TO_HOME, route.resolvedDirection)
        assertEquals(DirectionSource.MANUAL_WORK_TO_HOME, route.source)
    }

    @Test
    fun `auto mode uses live GPS locationDirection when available`() {
        val prefs = UserPreferences(
            directionMode = DirectionMode.AUTO_LOCATION,
            lastResolvedDirection = ResolvedDirection.HOME_TO_WORK,
        )

        val route = RouteResolver.routeFor(
            prefs = prefs,
            locationDirection = ResolvedDirection.WORK_TO_HOME,
            nowEpochMillis = now,
        )
        assertEquals("EUS", route.origin.crs)
        assertEquals("KGL", route.destination.crs)
        assertEquals(DirectionSource.AUTO_NEAR_WORK, route.source)
    }

    @Test
    fun `auto mode falls back to cached direction when GPS is unavailable`() {
        val prefs = UserPreferences(
            directionMode = DirectionMode.AUTO_LOCATION,
            lastResolvedDirection = ResolvedDirection.WORK_TO_HOME,
        )

        val route = RouteResolver.routeFor(
            prefs = prefs,
            locationDirection = null,
            nowEpochMillis = now,
        )
        assertEquals("EUS", route.origin.crs)
        assertEquals("KGL", route.destination.crs)
        assertEquals(DirectionSource.AUTO_CACHED, route.source)
    }

    @Test
    fun `auto-swap flips route while active and expires cleanly at boundary`() {
        val expiry = now + PreferencesRepository.AUTO_SWAP_DURATION_MS
        val prefs = UserPreferences(
            directionMode = DirectionMode.AUTO_LOCATION,
            lastResolvedDirection = ResolvedDirection.HOME_TO_WORK,
            autoSwapUntilEpochMillis = expiry,
        )

        // 1 ms before expiry -> still swapped
        val activeRoute = RouteResolver.routeFor(
            prefs = prefs,
            locationDirection = ResolvedDirection.HOME_TO_WORK,
            nowEpochMillis = expiry - 1L,
        )
        assertEquals("EUS", activeRoute.origin.crs)
        assertEquals("KGL", activeRoute.destination.crs)
        assertEquals(DirectionSource.AUTO_SWAPPED, activeRoute.source)

        // At exact expiry boundary -> expired, back to base direction
        val expiredAtBoundary = RouteResolver.routeFor(
            prefs = prefs,
            locationDirection = ResolvedDirection.HOME_TO_WORK,
            nowEpochMillis = expiry,
        )
        assertEquals("KGL", expiredAtBoundary.origin.crs)
        assertEquals("EUS", expiredAtBoundary.destination.crs)
        assertEquals(DirectionSource.AUTO_NEAR_HOME, expiredAtBoundary.source)
    }

    @Test
    fun `respectAutoSwap false ignores active auto-swap for scheduled checks`() {
        val prefs = UserPreferences(
            directionMode = DirectionMode.AUTO_LOCATION,
            lastResolvedDirection = ResolvedDirection.HOME_TO_WORK,
            autoSwapUntilEpochMillis = now + 30 * 60_000L,
        )

        val route = RouteResolver.routeFor(
            prefs = prefs,
            locationDirection = ResolvedDirection.HOME_TO_WORK,
            respectAutoSwap = false,
            nowEpochMillis = now,
        )
        assertEquals("KGL", route.origin.crs)
        assertEquals("EUS", route.destination.crs)
        assertEquals(DirectionSource.AUTO_NEAR_HOME, route.source)
    }

    @Test
    fun `modeOverride takes precedence over user directionMode`() {
        val prefs = UserPreferences(
            directionMode = DirectionMode.AUTO_LOCATION,
            lastResolvedDirection = ResolvedDirection.HOME_TO_WORK,
        )

        val route = RouteResolver.routeFor(
            prefs = prefs,
            modeOverride = DirectionMode.WORK_TO_HOME,
            nowEpochMillis = now,
        )
        assertEquals("EUS", route.origin.crs)
        assertEquals("KGL", route.destination.crs)
        assertEquals(DirectionSource.MANUAL_WORK_TO_HOME, route.source)
    }

    @Test
    fun `matchesRoute gates boards whose origin or destination differ from active route`() {
        val homeToWork = RouteResolver.routeFor(
            UserPreferences(directionMode = DirectionMode.HOME_TO_WORK),
            nowEpochMillis = now,
        )
        val matchingBoard = LiveBoardData(
            originCrs = "kgl",
            originName = "Kings Langley",
            destinationCrs = "eus",
            destinationName = "London Euston",
            generatedAt = "",
            updatedEpochMillis = now,
        )
        val reversedBoard = LiveBoardData(
            originCrs = "EUS",
            originName = "London Euston",
            destinationCrs = "KGL",
            destinationName = "Kings Langley",
            generatedAt = "",
            updatedEpochMillis = now,
        )

        assertTrue(RouteResolver.matchesRoute(matchingBoard, homeToWork))
        assertFalse(RouteResolver.matchesRoute(reversedBoard, homeToWork))
        assertFalse(RouteResolver.matchesRoute(null, homeToWork))
    }
}
