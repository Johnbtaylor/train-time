package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.model.ActiveRoute

/**
 * Pure decision gate for committing a fetched board (or error) to the shared cache (N6 / H2 / H5).
 *
 * A result may commit only if:
 * 1. The fetched route still matches what [latestPrefs] currently resolves to at [nowEpochMillis], and
 * 2. No newer request ([requestSequence] < [lastCommittedSequence]) has already committed.
 */
object CommitGate {
    fun shouldCommit(
        fetchedRoute: ActiveRoute,
        latestPrefs: UserPreferences,
        requestSequence: Long,
        lastCommittedSequence: Long,
        nowEpochMillis: Long,
    ): Boolean {
        if (requestSequence < lastCommittedSequence) return false
        val expectedUserRoute = RouteResolver.routeFor(
            prefs = latestPrefs,
            nowEpochMillis = nowEpochMillis,
        )
        return RouteResolver.routesMatch(fetchedRoute, expectedUserRoute)
    }
}
