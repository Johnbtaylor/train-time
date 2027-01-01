package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoSwapExpiryTest {

    private val now = 1_700_000_000_000L

    @Test
    fun `returns null when no expiry timestamp is set`() {
        assertNull(AutoSwapExpiry.delayUntilExpiryMillis(null, now))
    }

    @Test
    fun `returns exact remaining delay while expiry is in the future`() {
        assertEquals(
            60 * 60_000L,
            AutoSwapExpiry.delayUntilExpiryMillis(now + 60 * 60_000L, now),
        )
        assertEquals(
            1L,
            AutoSwapExpiry.delayUntilExpiryMillis(now + 1L, now),
        )
    }

    @Test
    fun `clamps to zero at and after expiry`() {
        assertEquals(0L, AutoSwapExpiry.delayUntilExpiryMillis(now, now))
        assertEquals(0L, AutoSwapExpiry.delayUntilExpiryMillis(now - 5_000L, now))
    }
}
