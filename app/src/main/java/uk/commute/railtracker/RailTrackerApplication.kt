package uk.commute.railtracker

import android.app.Application
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import uk.commute.railtracker.data.CommuteRepository
import uk.commute.railtracker.data.api.DarwinApiClient
import uk.commute.railtracker.data.location.DirectionResolver
import uk.commute.railtracker.data.preferences.PreferencesRepository
import uk.commute.railtracker.data.stations.StationRepository
import uk.commute.railtracker.notifications.AlarmScheduler
import uk.commute.railtracker.notifications.DisruptionNotifier
import uk.commute.railtracker.work.WorkScheduler

class AppContainer(application: Application) {
    val json: Json = DarwinApiClient.defaultJson()

    val stationRepository: StationRepository = StationRepository(
        context = application,
        json = json,
    )

    val preferencesRepository: PreferencesRepository = PreferencesRepository(
        context = application,
        json = json,
    )

    val directionResolver: DirectionResolver = DirectionResolver(
        context = application,
        preferencesRepository = preferencesRepository,
    )

    val darwinApiClient: DarwinApiClient = DarwinApiClient(
        json = json,
    )

    val commuteRepository: CommuteRepository = CommuteRepository(
        context = application,
        preferencesRepository = preferencesRepository,
        directionResolver = directionResolver,
        apiClient = darwinApiClient,
    )

    val alarmScheduler: AlarmScheduler = AlarmScheduler(application)

    val disruptionNotifier: DisruptionNotifier = DisruptionNotifier(application)
}

class RailTrackerApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.disruptionNotifier.ensureChannelCreated()

        appScope.launch {
            try {
                container.preferencesRepository.migrateLegacyApiKeyIfNeeded()
                val prefs = container.preferencesRepository.currentPreferences()
                if (!prefs.legacyAlarmCleanupDone) {
                    container.alarmScheduler.cleanupLegacyAlarms(prefs.schedules.map { it.id })
                    container.preferencesRepository.markLegacyAlarmCleanupDone()
                }
                container.alarmScheduler.rescheduleAll(prefs.schedules)
                WorkScheduler.syncPeriodicWidgetRefresh(
                    context = this@RailTrackerApplication,
                    enabled = prefs.periodicWidgetRefreshEnabled,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to sync alarms and periodic refresh on startup", e)
            }
        }
    }

    companion object {
        private const val TAG = "RailTrackerApplication"
    }
}
