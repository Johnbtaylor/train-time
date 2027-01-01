package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.domain.model.Station

/**
 * Prevents selecting the same station for both Home and Work (M6).
 */
object StationSelectionValidator {
    fun canSelect(candidate: Station, otherStation: Station): Boolean {
        return canSelectCrs(candidate.crs, otherStation.crs)
    }

    fun canSelectCrs(candidateCrs: String, otherCrs: String): Boolean {
        val c1 = candidateCrs.trim()
        val c2 = otherCrs.trim()
        if (c1.isEmpty()) return false
        return !c1.equals(c2, ignoreCase = true)
    }
}
