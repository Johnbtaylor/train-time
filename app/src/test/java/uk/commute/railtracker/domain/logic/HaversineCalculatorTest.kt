package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.commute.railtracker.domain.model.ResolvedDirection
import uk.commute.railtracker.domain.model.Station

class HaversineCalculatorTest {

    @Test
    fun `distance between Kings Langley and London Euston is roughly 29 to 30 km`() {
        val dist = HaversineCalculator.distanceKm(
            Station.DEFAULT_HOME.lat,
            Station.DEFAULT_HOME.lon,
            Station.DEFAULT_WORK.lat,
            Station.DEFAULT_WORK.lon,
        )
        assertTrue("Expected ~29.6 km but got $dist", dist in 28.0..31.5)
    }

    @Test
    fun `location near Kings Langley resolves HOME_TO_WORK`() {
        val dir = HaversineCalculator.resolveDirectionFromCoordinates(
            currentLat = 51.7100,
            currentLon = -0.4400,
            home = Station.DEFAULT_HOME,
            work = Station.DEFAULT_WORK,
        )
        assertEquals(ResolvedDirection.HOME_TO_WORK, dir)
    }

    @Test
    fun `location near London Euston resolves WORK_TO_HOME`() {
        val dir = HaversineCalculator.resolveDirectionFromCoordinates(
            currentLat = 51.5290,
            currentLon = -0.1320,
            home = Station.DEFAULT_HOME,
            work = Station.DEFAULT_WORK,
        )
        assertEquals(ResolvedDirection.WORK_TO_HOME, dir)
    }
}
