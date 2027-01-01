package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.model.ActiveRoute
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.DirectionSource
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.ResolvedDirection

/**
 * Single source of truth for mapping [UserPreferences] (plus optional live GPS direction
 * or schedule override) to an [ActiveRoute], and for checking whether a cached board matches it.
 */
object RouteResolver {

    fun routeFor(
        prefs: UserPreferences,
        modeOverride: DirectionMode? = null,
        locationDirection: ResolvedDirection? = null,
        respectAutoSwap: Boolean = true,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): ActiveRoute {
        val effectiveMode = modeOverride ?: prefs.directionMode
        val home = prefs.homeStation
        val work = prefs.workStation

        return when (effectiveMode) {
            DirectionMode.HOME_TO_WORK -> ActiveRoute(
                origin = home,
                destination = work,
                resolvedDirection = ResolvedDirection.HOME_TO_WORK,
                source = DirectionSource.MANUAL_HOME_TO_WORK,
            )
            DirectionMode.WORK_TO_HOME -> ActiveRoute(
                origin = work,
                destination = home,
                resolvedDirection = ResolvedDirection.WORK_TO_HOME,
                source = DirectionSource.MANUAL_WORK_TO_HOME,
            )
            DirectionMode.AUTO_LOCATION -> {
                val baseDirection: ResolvedDirection
                val baseSource: DirectionSource
                if (locationDirection != null) {
                    baseDirection = locationDirection
                    baseSource = if (locationDirection == ResolvedDirection.HOME_TO_WORK) {
                        DirectionSource.AUTO_NEAR_HOME
                    } else {
                        DirectionSource.AUTO_NEAR_WORK
                    }
                } else {
                    baseDirection = prefs.lastResolvedDirection
                    baseSource = DirectionSource.AUTO_CACHED
                }

                val isSwapped = respectAutoSwap && prefs.isAutoSwapActive(nowEpochMillis)
                val finalDirection = if (isSwapped) baseDirection.flipped() else baseDirection
                val finalSource = if (isSwapped) DirectionSource.AUTO_SWAPPED else baseSource

                if (finalDirection == ResolvedDirection.HOME_TO_WORK) {
                    ActiveRoute(
                        origin = home,
                        destination = work,
                        resolvedDirection = finalDirection,
                        source = finalSource,
                    )
                } else {
                    ActiveRoute(
                        origin = work,
                        destination = home,
                        resolvedDirection = finalDirection,
                        source = finalSource,
                    )
                }
            }
        }
    }

    fun matchesRoute(board: LiveBoardData?, route: ActiveRoute): Boolean {
        if (board == null) return false
        return board.originCrs.equals(route.origin.crs, ignoreCase = true) &&
            board.destinationCrs.equals(route.destination.crs, ignoreCase = true)
    }

    fun routesMatch(first: ActiveRoute, second: ActiveRoute): Boolean {
        return first.origin.crs.equals(second.origin.crs, ignoreCase = true) &&
            first.destination.crs.equals(second.destination.crs, ignoreCase = true)
    }
}
