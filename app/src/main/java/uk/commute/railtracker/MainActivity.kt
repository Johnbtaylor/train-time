package uk.commute.railtracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import uk.commute.railtracker.ui.liveboard.LiveBoardScreen
import uk.commute.railtracker.ui.liveboard.LiveBoardViewModel
import uk.commute.railtracker.ui.settings.SettingsScreen
import uk.commute.railtracker.ui.settings.SettingsViewModel
import uk.commute.railtracker.ui.theme.UKRailTrackerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as RailTrackerApplication).container

        setContent {
            UKRailTrackerTheme {
                val navController = rememberNavController()

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_LIVE_BOARD,
                ) {
                    composable(ROUTE_LIVE_BOARD) {
                        val vm: LiveBoardViewModel = viewModel(
                            factory = LiveBoardViewModel.factory(
                                appContext = applicationContext,
                                preferencesRepository = container.preferencesRepository,
                                commuteRepository = container.commuteRepository,
                            ),
                        )
                        val uiState by vm.uiState.collectAsStateWithLifecycle()

                        LifecycleStartEffect(vm) {
                            vm.onScreenStarted()
                            onStopOrDispose {
                                vm.onScreenStopped()
                            }
                        }

                        LiveBoardScreen(
                            uiState = uiState,
                            onRefresh = vm::refresh,
                            onSwapDirection = vm::swapDirection,
                            onToggleDisruptions = vm::toggleDisruptionsExpanded,
                            onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                        )
                    }

                    composable(ROUTE_SETTINGS) {
                        val vm: SettingsViewModel = viewModel(
                            factory = SettingsViewModel.factory(
                                appContext = applicationContext,
                                preferencesRepository = container.preferencesRepository,
                                stationRepository = container.stationRepository,
                                commuteRepository = container.commuteRepository,
                                alarmScheduler = container.alarmScheduler,
                            ),
                        )
                        val prefs by vm.preferences.collectAsStateWithLifecycle()
                        val stationResults by vm.stationSearchResults.collectAsStateWithLifecycle()
                        val connectionTestState by vm.connectionTestState.collectAsStateWithLifecycle()
                        val apiKeySaveError by vm.apiKeySaveError.collectAsStateWithLifecycle()
                        val settingsErrorMessage by vm.settingsErrorMessage.collectAsStateWithLifecycle()

                        SettingsScreen(
                            prefs = prefs,
                            stationSearchResults = stationResults,
                            connectionTestState = connectionTestState,
                            apiKeySaveError = apiKeySaveError,
                            settingsErrorMessage = settingsErrorMessage,
                            onClearSettingsError = vm::clearSettingsError,
                            onNavigateBack = { navController.popBackStack() },
                            onSearchStations = vm::searchStations,
                            onSelectHomeStation = vm::setHomeStation,
                            onSelectWorkStation = vm::setWorkStation,
                            onSetDirectionMode = vm::setDirectionMode,
                            onSetDefaultDelayThreshold = vm::setDefaultDelayThreshold,
                            onSaveApiKey = vm::saveApiKey,
                            onTestConnection = vm::testConnection,
                            onTogglePeriodicWidgetRefresh = vm::setPeriodicWidgetRefresh,
                            onUpsertSchedule = vm::upsertSchedule,
                            onToggleSchedule = vm::toggleScheduleEnabled,
                            onDeleteSchedule = vm::deleteSchedule,
                            onRescheduleAlarms = vm::rescheduleAllAlarms,
                            onMarkLocationPermissionRequested = vm::markLocationPermissionRequested,
                            onMarkNotificationsPermissionRequested = vm::markNotificationsPermissionRequested,
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val ROUTE_LIVE_BOARD = "live_board"
        private const val ROUTE_SETTINGS = "settings"
    }
}
