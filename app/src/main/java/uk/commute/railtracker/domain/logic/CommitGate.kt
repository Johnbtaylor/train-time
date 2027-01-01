package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.model.ActiveRoute

/**
 * Pure decision gate for committing a fetched board (or error) to the shared cache (N6 / H2 / H5 / N4).
 *
 * A result may commit only if:
 * 1. [requestSequence] >= [lastCommittedSuccessSequence] (only successful commits advance the watermark,
 *    so an older success can still supersede and clear a newer fast-failing error, while an older error
 *    cannot overwrite a newer success), and
 * 2. The fetched route still matches what [latestPrefs] currently resolves to at [nowEpochMillis].
 */
object CommitGate {
    fun shouldCommit(
        fetchedRoute: ActiveRoute,
        latestPrefs: UserPreferences,
        requestSequence: Long,
        lastCommittedSuccessSequence: Long,
        nowEpochMillis: Long,
    ): Boolean {
        if (requestSequence < lastCommittedSuccessSequence) return false
        val expectedUserRoute = RouteResolver.routeFor(
            prefs = latestPrefs,
            nowEpochMillis = nowEpochMillis,
        )
        return RouteResolver.routesMatch(fetchedRoute, expectedUserRoute)
    }
}
