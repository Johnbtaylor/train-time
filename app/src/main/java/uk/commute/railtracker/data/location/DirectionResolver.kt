package uk.commute.railtracker.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.domain.logic.HaversineCalculator
import uk.commute.railtracker.domain.logic.RouteResolver
import uk.commute.railtracker.domain.model.ActiveRoute
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.UserPreferences

data class ResolvedRouteResult(
    val route: ActiveRoute,
    val baseDirectionChanged: Boolean = false,
)

class DirectionResolver(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context),
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {
    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Resolves the active commute route using [modeOverride] (if provided, e.g., from a notification schedule)
     * or the user's configured [UserPreferences.directionMode].
     *
     * In AUTO_LOCATION mode:
     * 1. Attempts FusedLocationProviderClient.getCurrentLocation(PRIORITY_BALANCED_POWER_ACCURACY),
     *    falling back to lastLocation.
     * 2. Computes Haversine distance to Home vs Work; closer station becomes Origin.
     * 3. Caches the resolved direction in DataStore so widget/UI never blanks out if location is unavailable.
     * 4. Clears any temporary auto-swap overlay in DataStore if the fresh location fix flips the base
     *    direction and signals [ResolvedRouteResult.baseDirectionChanged] so the caller can cancel any
     *    pending expiry worker, otherwise delegates route mapping and expiry evaluation to [RouteResolver.routeFor].
     */
    suspend fun resolveRoute(
        prefs: UserPreferences,
        modeOverride: DirectionMode? = null,
        respectAutoSwap: Boolean = true,
    ): ResolvedRouteResult {
        val effectiveMode = modeOverride ?: prefs.directionMode
        val now = clockMillis()

        if (effectiveMode != DirectionMode.AUTO_LOCATION) {
            return ResolvedRouteResult(
                route = RouteResolver.routeFor(
                    prefs = prefs,
                    modeOverride = modeOverride,
                    locationDirection = null,
                    respectAutoSwap = respectAutoSwap,
                    nowEpochMillis = now,
                ),
            )
        }

        val location = fetchCurrentOrLastLocation()
        if (location == null) {
            return ResolvedRouteResult(
                route = RouteResolver.routeFor(
                    prefs = prefs,
                    modeOverride = modeOverride,
                    locationDirection = null,
                    respectAutoSwap = respectAutoSwap,
                    nowEpochMillis = now,
                ),
            )
        }

        val locationDirection = HaversineCalculator.resolveDirectionFromCoordinates(
            currentLat = location.latitude,
            currentLon = location.longitude,
            home = prefs.homeStation,
            work = prefs.workStation,
        )
        val baseDirectionChanged = locationDirection != prefs.lastResolvedDirection
        preferencesRepository.setLastResolvedDirection(
            direction = locationDirection,
            clearAutoSwap = baseDirectionChanged,
        )

        val effectivePrefs = if (baseDirectionChanged) {
            prefs.copy(
                lastResolvedDirection = locationDirection,
                autoSwapUntilEpochMillis = null,
            )
        } else {
            prefs.copy(lastResolvedDirection = locationDirection)
        }

        return ResolvedRouteResult(
            route = RouteResolver.routeFor(
                prefs = effectivePrefs,
                modeOverride = modeOverride,
                locationDirection = locationDirection,
                respectAutoSwap = respectAutoSwap,
                nowEpochMillis = now,
            ),
            baseDirectionChanged = baseDirectionChanged,
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchCurrentOrLastLocation(): Location? {
        if (!hasLocationPermission()) return null

        val cancellationTokenSource = CancellationTokenSource()
        val current = try {
            withTimeoutOrNull(CURRENT_LOCATION_TIMEOUT_MS) {
                fusedLocationClient.getCurrentLocation(
                    Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                    cancellationTokenSource.token,
                ).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            cancellationTokenSource.cancel()
        }

        if (current != null) return current

        return try {
            withTimeoutOrNull(LAST_LOCATION_TIMEOUT_MS) {
                fusedLocationClient.lastLocation.await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val CURRENT_LOCATION_TIMEOUT_MS = 5_000L
        private const val LAST_LOCATION_TIMEOUT_MS = 2_000L
    }
}
