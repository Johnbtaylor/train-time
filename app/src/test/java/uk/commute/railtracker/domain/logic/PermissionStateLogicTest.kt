package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionStateLogicTest {

    @Test
    fun `isPermanentlyDenied is true only when requested before, not granted, and rationale not shown`() {
        assertTrue(
            PermissionStateLogic.isPermanentlyDenied(
                requestedBefore = true,
                isGranted = false,
                shouldShowRationale = false,
            ),
        )

        // Never requested yet -> not permanently denied even though rationale is false
        assertFalse(
            PermissionStateLogic.isPermanentlyDenied(
                requestedBefore = false,
                isGranted = false,
                shouldShowRationale = false,
            ),
        )
        // Denied once (rationale true) -> can still show system prompt
        assertFalse(
            PermissionStateLogic.isPermanentlyDenied(
                requestedBefore = true,
                isGranted = false,
                shouldShowRationale = true,
            ),
        )
        // Granted -> never permanently denied
        assertFalse(
            PermissionStateLogic.isPermanentlyDenied(
                requestedBefore = true,
                isGranted = true,
                shouldShowRationale = false,
            ),
        )
        assertFalse(
            PermissionStateLogic.isPermanentlyDenied(
                requestedBefore = false,
                isGranted = true,
                shouldShowRationale = false,
            ),
        )
    }
}
