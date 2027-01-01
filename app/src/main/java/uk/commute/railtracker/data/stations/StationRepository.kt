package uk.commute.railtracker.data.stations

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import uk.commute.railtracker.domain.model.Station

class StationRepository(
    private val context: Context,
    private val json: Json,
) {
    private val mutex = Mutex()
    private var cachedStations: List<Station>? = null

    suspend fun getAllStations(): List<Station> {
        cachedStations?.let { return it }
        return mutex.withLock {
            cachedStations?.let { return it }
            val loaded = withContext(Dispatchers.IO) {
                context.assets.open(ASSET_FILE_NAME).bufferedReader().use { reader ->
                    json.decodeFromString<List<Station>>(reader.readText())
                }
            }
            cachedStations = loaded
            loaded
        }
    }

    suspend fun searchStations(query: String, limit: Int = 50): List<Station> {
        val stations = getAllStations()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return stations.take(limit)

        val lower = trimmed.lowercase()
        val exactCrs = mutableListOf<Station>()
        val prefixMatches = mutableListOf<Station>()
        val containsMatches = mutableListOf<Station>()

        for (station in stations) {
            val crsLower = station.crs.lowercase()
            val nameLower = station.name.lowercase()
            when {
                crsLower == lower -> exactCrs.add(station)
                crsLower.startsWith(lower) || nameLower.startsWith(lower) -> prefixMatches.add(station)
                nameLower.contains(lower) || crsLower.contains(lower) -> containsMatches.add(station)
            }
        }

        return (exactCrs + prefixMatches + containsMatches).take(limit)
    }

    suspend fun findByCrs(crs: String): Station? {
        val upper = crs.trim().uppercase()
        return getAllStations().firstOrNull { it.crs.equals(upper, ignoreCase = true) }
    }

    companion object {
        private const val ASSET_FILE_NAME = "uk_stations.json"
    }
}
