package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.domain.model.TrainStatus

object TrainStatusClassifier {
    private val TIME_REGEX = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$")

    /**
     * Parses an "HH:mm" string into minutes since midnight [0..1439], or null if not a valid time.
     */
    fun parseMinutesOfDay(time: String?): Int? {
        val trimmed = time?.trim() ?: return null
        val match = TIME_REGEX.matchEntire(trimmed) ?: return null
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].toInt()
        return hour * 60 + minute
    }

    /**
     * Computes signed delay in minutes (`etd - std`), safely handling midnight wrap-around.
     * Example: std = "23:55", etd = "00:05" -> +10 minutes.
     * Example: std = "00:02", etd = "23:59" -> -3 minutes (early).
     */
    fun computeDelayMinutes(std: String?, etd: String?): Int? {
        val stdMinutes = parseMinutesOfDay(std) ?: return null
        val etdMinutes = parseMinutesOfDay(etd) ?: return null
        var diff = etdMinutes - stdMinutes
        if (diff < -720) {
            diff += 1440
        } else if (diff > 720) {
            diff -= 1440
        }
        return diff
    }

    /**
     * Classifies a train service according to the specification:
     * - CANCELLED: isCancelled == true or etd == "Cancelled" (ignore case)
     * - DELAYED: etd == "Delayed" (ignore case) OR parsed etd is >= delayThresholdMinutes later than std
     * - ON_TIME: etd == "On time" (ignore case) or delay < threshold
     */
    fun classify(
        std: String,
        etd: String,
        isCancelled: Boolean,
        delayThresholdMinutes: Int = 3,
    ): Pair<TrainStatus, Int?> {
        val trimmedEtd = etd.trim()
        if (isCancelled || trimmedEtd.equals("Cancelled", ignoreCase = true)) {
            return TrainStatus.CANCELLED to null
        }
        if (trimmedEtd.equals("Delayed", ignoreCase = true)) {
            return TrainStatus.DELAYED to null
        }
        if (trimmedEtd.equals("On time", ignoreCase = true)) {
            return TrainStatus.ON_TIME to 0
        }
        val delay = computeDelayMinutes(std, trimmedEtd)
        return if (delay != null && delay >= delayThresholdMinutes) {
            TrainStatus.DELAYED to delay
        } else {
            TrainStatus.ON_TIME to delay
        }
    }
}
