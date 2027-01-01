package uk.commute.railtracker.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.NotificationSchedule
import uk.commute.railtracker.domain.model.TrainService
import uk.commute.railtracker.domain.model.TrainStatus
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleAndNotificationTest {

    @Test
    fun `nextTriggerTime skips weekend from Friday after schedule time to Monday`() {
        val zone = ZoneId.of("Europe/London")
        // Friday 2026-05-01 at 08:00
        val now = ZonedDateTime.of(2026, 5, 1, 8, 0, 0, 0, zone)
        val schedule = NotificationSchedule(
            id = "morning",
            hour = 7,
            minute = 10,
            daysOfWeek = NotificationSchedule.WEEKDAYS,
            enabled = true,
        )

        val next = ScheduleTimeCalculator.nextTriggerTime(schedule, now)
        assertNotNull(next)
        // Monday 2026-05-04 at 07:10
        assertEquals(ZonedDateTime.of(2026, 5, 4, 7, 10, 0, 0, zone), next)
    }

    @Test
    fun `nextTriggerTime fires same day if time has not passed`() {
        val zone = ZoneId.of("Europe/London")
        val now = ZonedDateTime.of(2026, 5, 1, 7, 5, 0, 0, zone)
        val schedule = NotificationSchedule(
            id = "morning",
            hour = 7,
            minute = 10,
            daysOfWeek = NotificationSchedule.WEEKDAYS,
            enabled = true,
        )

        val next = ScheduleTimeCalculator.nextTriggerTime(schedule, now)
        assertEquals(ZonedDateTime.of(2026, 5, 1, 7, 10, 0, 0, zone), next)
    }

    @Test
    fun `formatter returns null when all next 3 trains are on time`() {
        val board = LiveBoardData(
            originCrs = "KGL",
            originName = "Kings Langley",
            destinationCrs = "EUS",
            destinationName = "London Euston",
            generatedAt = "2026-05-01T07:10:00+01:00",
            updatedEpochMillis = 1700000000000L,
            trains = listOf(
                TrainService("1", "07:42", "On time", "2", "LNR", TrainStatus.ON_TIME, 0),
                TrainService("2", "08:02", "08:04", "2", "LNR", TrainStatus.ON_TIME, 2),
                TrainService("3", "08:22", "On time", "2", "LNR", TrainStatus.ON_TIME, 0),
            ),
        )

        val payload = NotificationFormatter.buildDisruptionPayload(board, delayThresholdMinutes = 3)
        assertNull(payload)
    }

    @Test
    fun `formatter builds concise disruption summary matching spec format`() {
        val board = LiveBoardData(
            originCrs = "KGL",
            originName = "Kings Langley",
            destinationCrs = "EUS",
            destinationName = "London Euston",
            generatedAt = "2026-05-01T07:10:00+01:00",
            updatedEpochMillis = 1700000000000L,
            trains = listOf(
                TrainService("1", "07:42", "Cancelled", "2", "LNR", TrainStatus.CANCELLED),
                TrainService("2", "08:02", "08:11", "2", "LNR", TrainStatus.DELAYED, 9),
                TrainService("3", "08:22", "On time", "2", "LNR", TrainStatus.ON_TIME, 0),
            ),
        )

        val payload = NotificationFormatter.buildDisruptionPayload(board, delayThresholdMinutes = 3)
        assertNotNull(payload)
        assertEquals("07:42 to Euston CANCELLED; 08:02 delayed (08:11)", payload!!.summary)
        assertEquals(2, payload.disruptedCount)
    }
}
