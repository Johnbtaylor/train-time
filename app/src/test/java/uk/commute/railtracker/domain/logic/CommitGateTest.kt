package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.ResolvedDirection
import uk.commute.railtracker.domain.model.Station

class CommitGateTest {

    private val now = 1_700_000_000_000L

    @Test
    fun `commits when fetched route matches current prefs and sequence is latest`() {
        val prefs = UserPreferences(
            directionMode = DirectionMode.AUTO_LOCATION,
            lastResolvedDirection = ResolvedDirection.HOME_TO_WORK,
        )
        val fetchedRoute = RouteResolver.routeFor(prefs, nowEpochMillis = now)

        assertTrue(
            CommitGate.shouldCommit(
                fetchedRoute = fetchedRoute,
                latestPrefs = prefs,
                requestSequence = 2L,
                lastCommittedSuccessSequence = 1L,
                nowEpochMillis = now,
            ),
        )
    }

    @Test
    fun `discards when user swapped direction mid-flight`() {
        val initialPrefs = UserPreferences(
            directionMode = DirectionMode.AUTO_LOCATION,
            lastResolvedDirection = ResolvedDirection.HOME_TO_WORK,
        )
        val fetchedRoute = RouteResolver.routeFor(initialPrefs, nowEpochMillis = now)
        val swappedPrefs = initialPrefs.copy(
            autoSwapUntilEpochMillis = now + PreferencesRepository.AUTO_SWAP_DURATION_MS,
        )

        assertFalse(
            CommitGate.shouldCommit(
                fetchedRoute = fetchedRoute,
                latestPrefs = swappedPrefs,
                requestSequence = 2L,
                lastCommittedSuccessSequence = 1L,
                nowEpochMillis = now + 1_000L,
            ),
        )
    }

    @Test
    fun `discards swapped fetch if auto-swap expired mid-flight`() {
        val expiry = now + 5_000L
        val prefs = UserPreferences(
            directionMode = DirectionMode.AUTO_LOCATION,
            lastResolvedDirection = ResolvedDirection.HOME_TO_WORK,
            autoSwapUntilEpochMillis = expiry,
        )
        val fetchedSwappedRoute = RouteResolver.routeFor(prefs, nowEpochMillis = now)

        assertFalse(
            CommitGate.shouldCommit(
                fetchedRoute = fetchedSwappedRoute,
                latestPrefs = prefs,
                requestSequence = 2L,
                lastCommittedSuccessSequence = 1L,
                nowEpochMillis = expiry + 1_000L,
            ),
        )
    }

    @Test
    fun `discards older error or older success after a newer success already committed`() {
        val prefs = UserPreferences(directionMode = DirectionMode.HOME_TO_WORK)
        val fetchedRoute = RouteResolver.routeFor(prefs, nowEpochMillis = now)

        assertFalse(
            CommitGate.shouldCommit(
                fetchedRoute = fetchedRoute,
                latestPrefs = prefs,
                requestSequence = 1L,
                lastCommittedSuccessSequence = 2L,
                nowEpochMillis = now,
            ),
        )
    }

    @Test
    fun `commits older success after a newer error because errors do not advance lastCommittedSuccessSequence (N4)`() {
        val prefs = UserPreferences(directionMode = DirectionMode.HOME_TO_WORK)
        val fetchedRoute = RouteResolver.routeFor(prefs, nowEpochMillis = now)

        // Request #2 failed fast (error committed, so lastCommittedSuccessSequence remained 0).
        // Request #1 now succeeds for the same route -> must be allowed to commit and clear the error.
        assertTrue(
            CommitGate.shouldCommit(
                fetchedRoute = fetchedRoute,
                latestPrefs = prefs,
                requestSequence = 1L,
                lastCommittedSuccessSequence = 0L,
                nowEpochMillis = now,
            ),
        )
    }

    @Test
    fun `discards opposite-direction schedule override without clobbering active cache`() {
        val prefs = UserPreferences(
            directionMode = DirectionMode.AUTO_LOCATION,
            lastResolvedDirection = ResolvedDirection.HOME_TO_WORK,
        )
        val scheduleOverrideRoute = RouteResolver.routeFor(
            prefs = prefs,
            modeOverride = DirectionMode.WORK_TO_HOME,
            respectAutoSwap = false,
            nowEpochMillis = now,
        )

        assertFalse(
            CommitGate.shouldCommit(
                fetchedRoute = scheduleOverrideRoute,
                latestPrefs = prefs,
                requestSequence = 2L,
                lastCommittedSuccessSequence = 1L,
                nowEpochMillis = now,
            ),
        )
    }

    @Test
    fun `discards when user changed home or work station mid-flight`() {
        val initialPrefs = UserPreferences(directionMode = DirectionMode.HOME_TO_WORK)
        val fetchedRoute = RouteResolver.routeFor(initialPrefs, nowEpochMillis = now)
        val updatedPrefs = initialPrefs.copy(
            homeStation = Station("WFJ", "Watford Junction", 51.6636, -0.3963),
        )

        assertFalse(
            CommitGate.shouldCommit(
                fetchedRoute = fetchedRoute,
                latestPrefs = updatedPrefs,
                requestSequence = 2L,
                lastCommittedSuccessSequence = 1L,
                nowEpochMillis = now,
            ),
        )
    }
}
