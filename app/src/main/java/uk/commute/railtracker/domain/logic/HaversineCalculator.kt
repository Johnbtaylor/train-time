package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.domain.model.ResolvedDirection
import uk.commute.railtracker.domain.model.Station
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object HaversineCalculator {
    private const val EARTH_RADIUS_KM = 6371.0088

    /**
     * Returns great-circle distance in kilometers between two WGS84 coordinates.
     */
    fun distanceKm(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val radLat1 = Math.toRadians(lat1)
        val radLat2 = Math.toRadians(lat2)

        val a = sin(dLat / 2).pow(2) +
            cos(radLat1) * cos(radLat2) * sin(dLon / 2).pow(2)
        val c = 2 * asin(sqrt(a.coerceIn(0.0, 1.0)))
        return EARTH_RADIUS_KM * c
    }

    /**
     * Resolves commute direction by comparing distance to [home] vs [work].
     * Closer station becomes the origin.
     */
    fun resolveDirectionFromCoordinates(
        currentLat: Double,
        currentLon: Double,
        home: Station,
        work: Station,
    ): ResolvedDirection {
        val distToHome = distanceKm(currentLat, currentLon, home.lat, home.lon)
        val distToWork = distanceKm(currentLat, currentLon, work.lat, work.lon)
        return if (distToHome <= distToWork) {
            ResolvedDirection.HOME_TO_WORK
        } else {
            ResolvedDirection.WORK_TO_HOME
        }
    }
}
