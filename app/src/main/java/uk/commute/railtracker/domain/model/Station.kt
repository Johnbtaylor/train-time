package uk.commute.railtracker.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class Station(
    val crs: String,
    val name: String,
    val lat: Double,
    val lon: Double,
) {
    companion object {
        val DEFAULT_HOME = Station(
            crs = "KGL",
            name = "Kings Langley",
            lat = 51.7124,
            lon = -0.4430,
        )

        val DEFAULT_WORK = Station(
            crs = "EUS",
            name = "London Euston",
            lat = 51.5282,
            lon = -0.1337,
        )
    }
}
