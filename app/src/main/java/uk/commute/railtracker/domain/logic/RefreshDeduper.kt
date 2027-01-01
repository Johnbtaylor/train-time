package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.domain.model.ActiveRoute

/**
 * Pure refresh deduplication predicate preventing back-to-back duplicate fetches
 * for the same route within [windowMs] (N9, R5).
 */
object RefreshDeduper {
    fun shouldSkip(
        previousRoute: ActiveRoute?,
        previousStartedAtMs: Long,
        route: ActiveRoute,
        nowMs: Long,
        windowMs: Long,
    ): Boolean {
        if (windowMs <= 0L || previousRoute == null) return false
        if (!RouteResolver.routesMatch(previousRoute, route)) return false
        val elapsed = nowMs - previousStartedAtMs
        return elapsed in 0L until windowMs
    }
}
