package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.commute.railtracker.domain.model.Station

class StationSelectionValidatorTest {

    @Test
    fun `rejects selecting the same station case-insensitively`() {
        assertFalse(StationSelectionValidator.canSelect(Station.DEFAULT_HOME, Station.DEFAULT_HOME))
        assertFalse(StationSelectionValidator.canSelectCrs("kgl", "KGL"))
        assertFalse(StationSelectionValidator.canSelectCrs("  EUS ", "eus"))
        assertFalse(StationSelectionValidator.canSelectCrs("", "EUS"))
    }

    @Test
    fun `allows selecting distinct home and work stations`() {
        assertTrue(StationSelectionValidator.canSelect(Station.DEFAULT_HOME, Station.DEFAULT_WORK))
        assertTrue(StationSelectionValidator.canSelectCrs("WFJ", "EUS"))
    }
}
