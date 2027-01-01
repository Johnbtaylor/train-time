package uk.commute.railtracker.domain.logic

/**
 * Pure derivation of whether an Android runtime permission has been permanently denied (R3).
 *
 * `shouldShowRequestPermissionRationale` returns `false` both before the first prompt and after
 * a permanent denial, so [requestedBefore] (persisted in DataStore) disambiguates the two states.
 */
object PermissionStateLogic {
    fun isPermanentlyDenied(
        requestedBefore: Boolean,
        isGranted: Boolean,
        shouldShowRationale: Boolean,
    ): Boolean {
        return requestedBefore && !isGranted && !shouldShowRationale
    }
}
