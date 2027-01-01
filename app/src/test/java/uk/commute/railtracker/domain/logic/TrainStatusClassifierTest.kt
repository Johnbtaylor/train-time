package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uk.commute.railtracker.domain.model.TrainStatus

class TrainStatusClassifierTest {

    @Test
    fun `cancelled flag overrides etd`() {
        val (status, delay) = TrainStatusClassifier.classify(
            std = "07:42",
            etd = "On time",
            isCancelled = true,
            delayThresholdMinutes = 3,
        )
        assertEquals(TrainStatus.CANCELLED, status)
        assertNull(delay)
    }

    @Test
    fun `etd Cancelled string is classified as CANCELLED`() {
        val (status, delay) = TrainStatusClassifier.classify(
            std = "07:42",
            etd = "cancelled",
            isCancelled = false,
            delayThresholdMinutes = 3,
        )
        assertEquals(TrainStatus.CANCELLED, status)
        assertNull(delay)
    }

    @Test
    fun `etd Delayed string is classified as DELAYED`() {
        val (status, delay) = TrainStatusClassifier.classify(
            std = "07:42",
            etd = "Delayed",
            isCancelled = false,
            delayThresholdMinutes = 3,
        )
        assertEquals(TrainStatus.DELAYED, status)
        assertNull(delay)
    }

    @Test
    fun `etd On time is classified as ON_TIME with zero delay`() {
        val (status, delay) = TrainStatusClassifier.classify(
            std = "07:42",
            etd = "On time",
            isCancelled = false,
            delayThresholdMinutes = 3,
        )
        assertEquals(TrainStatus.ON_TIME, status)
        assertEquals(0, delay)
    }

    @Test
    fun `delay below threshold is ON_TIME and at or above threshold is DELAYED`() {
        val (statusBelow, delayBelow) = TrainStatusClassifier.classify("07:42", "07:44", false, 3)
        assertEquals(TrainStatus.ON_TIME, statusBelow)
        assertEquals(2, delayBelow)

        val (statusAt, delayAt) = TrainStatusClassifier.classify("07:42", "07:45", false, 3)
        assertEquals(TrainStatus.DELAYED, statusAt)
        assertEquals(3, delayAt)
    }

    @Test
    fun `midnight wrap-around computes positive delay correctly`() {
        val (status, delay) = TrainStatusClassifier.classify("23:55", "00:05", false, 3)
        assertEquals(TrainStatus.DELAYED, status)
        assertEquals(10, delay)
    }

    @Test
    fun `early midnight wrap-around is negative delay and ON_TIME`() {
        val (status, delay) = TrainStatusClassifier.classify("00:02", "23:59", false, 3)
        assertEquals(TrainStatus.ON_TIME, status)
        assertEquals(-3, delay)
    }
}
