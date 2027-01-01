package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.TrainService
import uk.commute.railtracker.domain.model.TrainStatus

class BoardReclassifierTest {

    @Test
    fun `reclassifies cached trains immediately against updated threshold without altering cancellations`() {
        val board = LiveBoardData(
            originCrs = "KGL",
            originName = "Kings Langley",
            destinationCrs = "EUS",
            destinationName = "London Euston",
            generatedAt = "2026-05-01T07:35:00+01:00",
            updatedEpochMillis = 1_700_000_000_000L,
            trains = listOf(
                TrainService("1", "07:42", "07:47", "2", "LNR", TrainStatus.DELAYED, 5),
                TrainService("2", "08:02", "08:12", "2", "LNR", TrainStatus.DELAYED, 10),
                TrainService("3", "08:22", "Cancelled", "2", "LNR", TrainStatus.CANCELLED, null),
            ),
        )

        val reclassified = BoardReclassifier.reclassify(board, delayThresholdMinutes = 8)
        assertEquals(TrainStatus.ON_TIME, reclassified.trains[0].status)
        assertEquals(5, reclassified.trains[0].delayMinutes)
        assertEquals(TrainStatus.DELAYED, reclassified.trains[1].status)
        assertEquals(10, reclassified.trains[1].delayMinutes)
        assertEquals(TrainStatus.CANCELLED, reclassified.trains[2].status)
    }

    @Test
    fun `forSharedCache reclassifies scheduled override board back to user default threshold (R6)`() {
        // Scheduled check had a 10-min threshold, so a 5-min-late train came back as ON_TIME
        val scheduledBoard = LiveBoardData(
            originCrs = "KGL",
            originName = "Kings Langley",
            destinationCrs = "EUS",
            destinationName = "London Euston",
            generatedAt = "2026-05-01T07:10:00+01:00",
            updatedEpochMillis = 1_700_000_000_000L,
            trains = listOf(
                TrainService("1", "07:42", "07:47", "2", "LNR", TrainStatus.ON_TIME, 5),
                TrainService("2", "08:02", "08:04", "2", "LNR", TrainStatus.ON_TIME, 2),
            ),
        )

        val cached = BoardReclassifier.forSharedCache(
            board = scheduledBoard,
            delayThresholdOverride = 10,
            defaultDelayThresholdMinutes = 3,
        )
        // Shared cache must reflect user's 3-min default: 5-min-late is DELAYED, 2-min-late stays ON_TIME
        assertEquals(TrainStatus.DELAYED, cached.trains[0].status)
        assertEquals(TrainStatus.ON_TIME, cached.trains[1].status)

        // When no override was used, board is returned untouched
        val unoverridden = BoardReclassifier.forSharedCache(
            board = scheduledBoard,
            delayThresholdOverride = null,
            defaultDelayThresholdMinutes = 3,
        )
        assertEquals(scheduledBoard, unoverridden)
    }

    @Test
    fun `DelayThreshold clamp enforces single 1 to 30 minute range`() {
        assertEquals(1, DelayThreshold.clamp(0))
        assertEquals(1, DelayThreshold.clamp(-5))
        assertEquals(15, DelayThreshold.clamp(15))
        assertEquals(30, DelayThreshold.clamp(60))
    }
}
