package uk.commute.railtracker.data

import android.content.Context
import androidx.glance.appwidget.updateAll
import uk.commute.railtracker.data.api.ApiResult
import uk.commute.railtracker.data.api.DarwinApiClient
import uk.commute.railtracker.data.location.DirectionResolver
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.DirectionSource
import uk.commute.railtracker.domain.model.LiveBoardData
import uk.commute.railtracker.domain.model.ResolvedDirection
import uk.commute.railtracker.domain.model.Station
import uk.commute.railtracker.widget.RailTrackerWidget

class CommuteRepository(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val directionResolver: DirectionResolver,
    private val apiClient: DarwinApiClient,
) {
    suspend fun refreshLiveBoard(
        modeOverride: DirectionMode? = null,
        delayThresholdOverride: Int? = null,
        respectAutoSwap: Boolean = true,
        updateWidget: Boolean = true,
    ): ApiResult<LiveBoardData> {
        val prefs = preferencesRepository.currentPreferences()
        val route = directionResolver.resolveRoute(
            prefs = prefs,
            modeOverride = modeOverride,
            respectAutoSwap = respectAutoSwap,
        )

        val result = apiClient.fetchDepartures(
            originCrs = route.origin.crs,
            destinationCrs = route.destination.crs,
            apiKey = prefs.effectiveApiKey,
            delayThresholdMinutes = delayThresholdOverride ?: prefs.defaultDelayThresholdMinutes,
            directionSource = route.source,
            resolvedDirection = route.resolvedDirection,
            fallbackOriginName = route.origin.name,
            fallbackDestinationName = route.destination.name,
        )

        when (result) {
            is ApiResult.Success -> {
                preferencesRepository.saveCachedBoard(result.data)
            }
            is ApiResult.Error -> {
                preferencesRepository.saveLastError(result.message)
            }
        }

        if (updateWidget) {
            runCatching { RailTrackerWidget().updateAll(context) }
        }

        return result
    }

    suspend fun swapDirectionAndRefresh(): ApiResult<LiveBoardData> {
        preferencesRepository.toggleSwapDirection()
        return refreshLiveBoard(respectAutoSwap = true, updateWidget = true)
    }

    suspend fun testConnection(
        apiKey: String,
        origin: Station,
        destination: Station,
    ): ApiResult<LiveBoardData> {
        return apiClient.fetchDepartures(
            originCrs = origin.crs,
            destinationCrs = destination.crs,
            apiKey = apiKey,
            delayThresholdMinutes = 3,
            directionSource = DirectionSource.MANUAL_HOME_TO_WORK,
            resolvedDirection = ResolvedDirection.HOME_TO_WORK,
            fallbackOriginName = origin.name,
            fallbackDestinationName = destination.name,
        )
    }
}
