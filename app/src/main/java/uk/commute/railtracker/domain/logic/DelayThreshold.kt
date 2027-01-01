package uk.commute.railtracker.domain.logic

/**
 * Single source of truth for delay-threshold bounds across UI sliders and DataStore (M7).
 */
object DelayThreshold {
    const val MIN_MINUTES = 1
    const val MAX_MINUTES = 30
    const val DEFAULT_MINUTES = 3
    const val SLIDER_STEPS = MAX_MINUTES - MIN_MINUTES - 1

    fun clamp(minutes: Int): Int = minutes.coerceIn(MIN_MINUTES, MAX_MINUTES)
}
