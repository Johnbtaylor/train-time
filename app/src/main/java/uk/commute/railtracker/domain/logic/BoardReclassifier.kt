package uk.commute.railtracker.domain.logic

import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.TrainStatus

/**
 * Purely reclassifies a cached [LiveBoardData] against a new delay threshold without an API call (M7, R6).
 */
object BoardReclassifier {
    fun reclassify(
        board: LiveBoardData,
        delayThresholdMinutes: Int,
    ): LiveBoardData {
        val threshold = DelayThreshold.clamp(delayThresholdMinutes)
        val reclassifiedTrains = board.trains.map { train ->
            val (status, delayMinutes) = TrainStatusClassifier.classify(
                std = train.std,
                etd = train.etd,
                isCancelled = train.status == TrainStatus.CANCELLED,
                delayThresholdMinutes = threshold,
            )
            train.copy(
                status = status,
                delayMinutes = delayMinutes,
            )
        }
        return board.copy(trains = reclassifiedTrains)
    }

    /**
     * Ensures the shared widget/app cache always uses the user's default delay threshold,
     * even when a scheduled check fetched the board using a schedule-specific override (R6).
     */
    fun forSharedCache(
        board: LiveBoardData,
        delayThresholdOverride: Int?,
        defaultDelayThresholdMinutes: Int,
    ): LiveBoardData {
        return if (delayThresholdOverride != null) {
            reclassify(board, defaultDelayThresholdMinutes)
        } else {
            board
        }
    }
}
