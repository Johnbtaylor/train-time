package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleLatenessTest {

    private val triggerAt = 1_700_000_000_000L

    @Test
    fun `returns false when intended trigger is missing or non-positive`() {
        assertFalse(ScheduleLateness.isTooLate(0L, triggerAt + 99 * 60_000L))
        assertFalse(ScheduleLateness.isTooLate(-1L, triggerAt + 99 * 60_000L))
    }

    @Test
    fun `returns false up to exact 30-minute boundary and true strictly after`() {
        assertFalse(ScheduleLateness.isTooLate(triggerAt, triggerAt))
        assertFalse(ScheduleLateness.isTooLate(triggerAt, triggerAt + 15 * 60_000L))
        assertFalse(ScheduleLateness.isTooLate(triggerAt, triggerAt + 30 * 60_000L))
        assertTrue(ScheduleLateness.isTooLate(triggerAt, triggerAt + 30 * 60_000L + 1L))
        assertTrue(ScheduleLateness.isTooLate(triggerAt, triggerAt + 180 * 60_000L))
    }
}
