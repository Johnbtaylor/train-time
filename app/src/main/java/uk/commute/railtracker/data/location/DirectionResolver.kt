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
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.logic.HaversineCalculator
import uk.commute.railtracker.domain.model.ActiveRoute
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.DirectionSource
import uk.commute.railtracker.domain.model.ResolvedDirection

class DirectionResolver(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context),
) {
    fun hasLocationPermission(): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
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
     * 4. Applies temporary one-tap swap when [respectAutoSwap] is true and [UserPreferences.autoSwapFlipped] is set.
     */
    suspend fun resolveRoute(
        prefs: UserPreferences,
        modeOverride: DirectionMode? = null,
        respectAutoSwap: Boolean = true,
    ): ActiveRoute {
        val effectiveMode = modeOverride ?: prefs.directionMode
        val home = prefs.homeStation
        val work = prefs.workStation

        when (effectiveMode) {
            DirectionMode.HOME_TO_WORK -> {
                return ActiveRoute(
                    origin = home,
                    destination = work,
                    resolvedDirection = ResolvedDirection.HOME_TO_WORK,
                    source = DirectionSource.MANUAL_HOME_TO_WORK,
                )
            }
            DirectionMode.WORK_TO_HOME -> {
                return ActiveRoute(
                    origin = work,
                    destination = home,
                    resolvedDirection = ResolvedDirection.WORK_TO_HOME,
                    source = DirectionSource.MANUAL_WORK_TO_HOME,
                )
            }
            DirectionMode.AUTO_LOCATION -> {
                val location = fetchCurrentOrLastLocation()
                val baseDirection: ResolvedDirection
                val baseSource: DirectionSource

                if (location != null) {
                    baseDirection = HaversineCalculator.resolveDirectionFromCoordinates(
                        currentLat = location.latitude,
                        currentLon = location.longitude,
                        home = home,
                        work = work,
                    )
                    preferencesRepository.setLastResolvedDirection(baseDirection)
                    baseSource = if (baseDirection == ResolvedDirection.HOME_TO_WORK) {
                        DirectionSource.AUTO_NEAR_HOME
                    } else {
                        DirectionSource.AUTO_NEAR_WORK
                    }
                } else {
                    baseDirection = prefs.lastResolvedDirection
                    baseSource = DirectionSource.AUTO_CACHED
                }

                val isSwapped = respectAutoSwap && prefs.autoSwapFlipped
                val finalDirection = if (isSwapped) baseDirection.flipped() else baseDirection
                val finalSource = if (isSwapped) DirectionSource.AUTO_SWAPPED else baseSource

                return if (finalDirection == ResolvedDirection.HOME_TO_WORK) {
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
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val CURRENT_LOCATION_TIMEOUT_MS = 5_000L
        private const val LAST_LOCATION_TIMEOUT_MS = 2_000L
    }
}
