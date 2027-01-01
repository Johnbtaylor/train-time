package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.NotificationSchedule

class ScheduleEditsTest {

    private val morning = NotificationSchedule(
        id = "morning",
        hour = 7,
        minute = 10,
        directionOverride = DirectionMode.HOME_TO_WORK,
        enabled = true,
    )
    private val evening = NotificationSchedule(
        id = "evening",
        hour = 17,
        minute = 5,
        directionOverride = DirectionMode.WORK_TO_HOME,
        enabled = true,
    )

    @Test
    fun `upsert adds new schedule sorted by time and updates existing in place`() {
        val midday = NotificationSchedule(id = "midday", hour = 12, minute = 30)
        val afterAdd = ScheduleEdits.upsert(listOf(evening, morning), midday)
        assertEquals(listOf("morning", "midday", "evening"), afterAdd.map { it.id })

        val updatedMorning = morning.copy(hour = 8, minute = 0, delayThresholdMinutes = 5)
        val afterUpdate = ScheduleEdits.upsert(afterAdd, updatedMorning)
        assertEquals(3, afterUpdate.size)
        assertEquals(8, afterUpdate.first().hour)
        assertEquals(5, afterUpdate.first().delayThresholdMinutes)
    }

    @Test
    fun `toggle updates only matching schedule id`() {
        val updated = ScheduleEdits.toggle(listOf(morning, evening), "morning", enabled = false)
        assertFalse(updated.first { it.id == "morning" }.enabled)
        assertTrue(updated.first { it.id == "evening" }.enabled)
    }

    @Test
    fun `delete removes matching schedule id while preserving others`() {
        val updated = ScheduleEdits.delete(listOf(morning, evening), "morning")
        assertEquals(listOf("evening"), updated.map { it.id })
    }

    @Test
    fun `chained atomic transforms preserve both toggle and delete`() {
        val afterToggle = ScheduleEdits.toggle(listOf(morning, evening), "morning", enabled = false)
        val afterDelete = ScheduleEdits.delete(afterToggle, "evening")
        assertEquals(1, afterDelete.size)
        assertEquals("morning", afterDelete.single().id)
        assertFalse(afterDelete.single().enabled)
    }
}
