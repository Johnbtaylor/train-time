package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleLatenessTest {

    private val triggerAt = 1_700_000_000_000L

    @Test
    fun `missing or non-positive trigger timestamp evaluates to RUN`() {
        assertEquals(ScheduleLatenessOutcome.RUN, ScheduleLateness.evaluate(0L, triggerAt + 99 * 60_000L))
        assertEquals(ScheduleLatenessOutcome.RUN, ScheduleLateness.evaluate(-1L, triggerAt + 99 * 60_000L))
        assertFalse(ScheduleLateness.isTooLate(0L, triggerAt + 99 * 60_000L))
    }

    @Test
    fun `evaluates RUN up to 30m, NOTIFY_MISSED up to 3h, and SKIP_SILENTLY past 3h`() {
        assertEquals(ScheduleLatenessOutcome.RUN, ScheduleLateness.evaluate(triggerAt, triggerAt))
        assertEquals(ScheduleLatenessOutcome.RUN, ScheduleLateness.evaluate(triggerAt, triggerAt + 30 * 60_000L))

        assertEquals(
            ScheduleLatenessOutcome.NOTIFY_MISSED,
            ScheduleLateness.evaluate(triggerAt, triggerAt + 30 * 60_000L + 1L),
        )
        assertEquals(
            ScheduleLatenessOutcome.NOTIFY_MISSED,
            ScheduleLateness.evaluate(triggerAt, triggerAt + 2 * 60 * 60_000L),
        )
        assertEquals(
            ScheduleLatenessOutcome.NOTIFY_MISSED,
            ScheduleLateness.evaluate(triggerAt, triggerAt + 3 * 60 * 60_000L),
        )

        assertEquals(
            ScheduleLatenessOutcome.SKIP_SILENTLY,
            ScheduleLateness.evaluate(triggerAt, triggerAt + 3 * 60 * 60_000L + 1L),
        )
    }

    @Test
    fun `isTooLate aligns with 30-minute run boundary`() {
        assertFalse(ScheduleLateness.isTooLate(triggerAt, triggerAt + 30 * 60_000L))
        assertTrue(ScheduleLateness.isTooLate(triggerAt, triggerAt + 30 * 60_000L + 1L))
    }
}
