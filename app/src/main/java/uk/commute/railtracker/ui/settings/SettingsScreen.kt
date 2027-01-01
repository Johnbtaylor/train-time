package uk.commute.railtracker.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import uk.commute.railtracker.BuildConfig
import uk.commute.railtracker.R
import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.logic.DelayThreshold
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.NotificationSchedule
import uk.commute.railtracker.domain.model.Station
import uk.commute.railtracker.ui.theme.LocalRailStatusColors
import kotlin.math.roundToInt

private enum class StationPickTarget { HOME, WORK }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefs: UserPreferences,
    stationSearchResults: List<Station>,
    connectionTestState: ConnectionTestState,
    apiKeySaveError: String?,
    settingsErrorMessage: String?,
    onClearSettingsError: () -> Unit,
    onNavigateBack: () -> Unit,
    onSearchStations: (String) -> Unit,
    onSelectHomeStation: (Station) -> Unit,
    onSelectWorkStation: (Station) -> Unit,
    onSetDirectionMode: (DirectionMode) -> Unit,
    onSetDefaultDelayThreshold: (Int) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onTestConnection: (String) -> Unit,
    onTogglePeriodicWidgetRefresh: (Boolean) -> Unit,
    onUpsertSchedule: (NotificationSchedule) -> Unit,
    onToggleSchedule: (String, Boolean) -> Unit,
    onDeleteSchedule: (String) -> Unit,
    onRescheduleAlarms: () -> Unit,
    onMarkLocationPermissionRequested: () -> Unit,
    onMarkNotificationsPermissionRequested: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val statusColors = LocalRailStatusColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var stationPickerTarget by remember { mutableStateOf<StationPickTarget?>(null) }
    var editingSchedule by remember { mutableStateOf<NotificationSchedule?>(null) }
    var showNewScheduleDialog by remember { mutableStateOf(false) }

    var apiKeyDraft by remember(prefs.apiKeyOverride) { mutableStateOf(prefs.apiKeyOverride) }
    var apiKeyVisible by remember { mutableStateOf(false) }

    // M7: Local slider state avoids writing to DataStore on every drag frame.
    var delayThresholdSlider by remember(prefs.defaultDelayThresholdMinutes) {
        mutableFloatStateOf(DelayThreshold.clamp(prefs.defaultDelayThresholdMinutes).toFloat())
    }

    var permissions by remember { mutableStateOf(PermissionHelper.checkAll(context)) }
    var permissionCheckTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(settingsErrorMessage) {
        if (!settingsErrorMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(
                message = settingsErrorMessage,
                duration = SnackbarDuration.Short,
            )
            onClearSettingsError()
        }
    }

    // Re-check permissions whenever user returns from system settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = PermissionHelper.checkAll(context)
                val exactChanged = !permissions.exactAlarmsGranted && updated.exactAlarmsGranted
                permissions = updated
                permissionCheckTick++
                if (exactChanged) {
                    onRescheduleAlarms()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        permissions = PermissionHelper.checkAll(context)
        permissionCheckTick++
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        permissions = PermissionHelper.checkAll(context)
        permissionCheckTick++
    }

    LaunchedEffect(Unit) {
        permissions = PermissionHelper.checkAll(context)
    }

    // R3: Derive permanent denial from persisted requested-before flags so it survives closing Settings.
    val locationPermanentlyDenied = remember(
        prefs.locationPermissionRequested,
        permissions.locationGranted,
        permissionCheckTick,
        activity,
    ) {
        val showRationale = activity?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(
                it,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            )
        } ?: true
        uk.commute.railtracker.domain.logic.PermissionStateLogic.isPermanentlyDenied(
            requestedBefore = prefs.locationPermissionRequested,
            isGranted = permissions.locationGranted,
            shouldShowRationale = showRationale,
        )
    }

    val notificationsPermanentlyDenied = remember(
        prefs.notificationsPermissionRequested,
        permissions.notificationsGranted,
        permissionCheckTick,
        activity,
    ) {
        val showRationale = activity?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(
                it,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        } ?: true
        uk.commute.railtracker.domain.logic.PermissionStateLogic.isPermanentlyDenied(
            requestedBefore = prefs.notificationsPermissionRequested,
            isGranted = permissions.notificationsGranted,
            shouldShowRationale = showRationale,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Stations & Direction
            item(key = "stations_section") {
                SettingsSectionCard(title = "Commute Route & Direction") {
                    StationRow(
                        label = "Home Station",
                        station = prefs.homeStation,
                        icon = Icons.Rounded.Home,
                        onClick = { stationPickerTarget = StationPickTarget.HOME },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    StationRow(
                        label = "Work Station",
                        station = prefs.workStation,
                        icon = Icons.Rounded.WorkOutline,
                        onClick = { stationPickerTarget = StationPickTarget.WORK },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    Column(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Direction Mode",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        val modes = listOf(
                            DirectionMode.AUTO_LOCATION to "Auto (GPS)",
                            DirectionMode.HOME_TO_WORK to "${prefs.homeStation.crs}→${prefs.workStation.crs}",
                            DirectionMode.WORK_TO_HOME to "${prefs.workStation.crs}→${prefs.homeStation.crs}",
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            modes.forEachIndexed { idx, (mode, label) ->
                                SegmentedButton(
                                    selected = prefs.directionMode == mode,
                                    onClick = { onSetDirectionMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                                ) {
                                    Text(label, maxLines = 1)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Column {
                        val displayThreshold = DelayThreshold.clamp(delayThresholdSlider.roundToInt())
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Live Board Delay Threshold",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                text = "≥ $displayThreshold min",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Slider(
                            value = delayThresholdSlider,
                            onValueChange = { delayThresholdSlider = it },
                            onValueChangeFinished = {
                                onSetDefaultDelayThreshold(DelayThreshold.clamp(delayThresholdSlider.roundToInt()))
                            },
                            valueRange = DelayThreshold.MIN_MINUTES.toFloat()..DelayThreshold.MAX_MINUTES.toFloat(),
                            steps = DelayThreshold.SLIDER_STEPS,
                        )
                    }
                }
            }

            // 2. Rail Data Marketplace API Key
            item(key = "api_key_section") {
                SettingsSectionCard(title = "Rail Data Marketplace API") {
                    Text(
                        text = when {
                            prefs.storedKeyUnreadable ->
                                "Your saved API key couldn't be read (e.g. after a device restore). Please re-enter it."
                            prefs.hasBuildConfigKey && prefs.apiKeyOverride.isBlank() ->
                                "Using debug key from local.properties. Enter a key below to override."
                            prefs.apiKeyOverride.isNotBlank() ->
                                "Using encrypted custom API key stored in DataStore."
                            else ->
                                "Enter your Darwin LDBWS consumer key from raildata.org.uk."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (prefs.storedKeyUnreadable) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )

                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = { apiKeyDraft = it },
                        label = { Text("x-apikey (Consumer Key)") },
                        singleLine = true,
                        visualTransformation = if (apiKeyVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                                Icon(
                                    imageVector = if (apiKeyVisible) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = if (apiKeyVisible) "Hide key" else "Show key",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { onSaveApiKey(apiKeyDraft) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Save Key")
                        }
                        // L8c: Test the draft key without overwriting the saved key.
                        FilledTonalButton(
                            onClick = { onTestConnection(apiKeyDraft) },
                            enabled = connectionTestState !is ConnectionTestState.Testing,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (connectionTestState is ConnectionTestState.Testing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text("Test Connection")
                        }
                    }

                    if (!apiKeySaveError.isNullOrBlank()) {
                        Text(
                            text = apiKeySaveError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    when (connectionTestState) {
                        is ConnectionTestState.Success -> {
                            Text(
                                text = connectionTestState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = statusColors.onTimeContent,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        is ConnectionTestState.Failure -> {
                            Text(
                                text = connectionTestState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        else -> Unit
                    }
                }
            }

            // 3. Home Screen Widget Background Refresh
            item(key = "widget_section") {
                SettingsSectionCard(title = "Home Screen Widget") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Periodic 15-min Refresh",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "Keep the Glance widget fresh in the background. Disable to save battery (tap-to-refresh still works).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = prefs.periodicWidgetRefreshEnabled,
                            onCheckedChange = onTogglePeriodicWidgetRefresh,
                        )
                    }
                }
            }

            // 4. Notification Schedules
            item(key = "schedules_section") {
                SettingsSectionCard(title = "Notification Schedules") {
                    Text(
                        text = "Checks your next 3 trains at each scheduled time and notifies you only if a train is delayed or cancelled.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (prefs.schedules.isEmpty()) {
                        Text(
                            text = "No schedules configured yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        prefs.schedules.forEachIndexed { idx, schedule ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                )
                            }
                            ScheduleRow(
                                schedule = schedule,
                                homeCrs = prefs.homeStation.crs,
                                workCrs = prefs.workStation.crs,
                                onEdit = { editingSchedule = schedule },
                                onToggle = { enabled -> onToggleSchedule(schedule.id, enabled) },
                                onDelete = {
                                    // L8b: Delete with Undo snackbar to prevent accidental loss.
                                    onDeleteSchedule(schedule.id)
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val result = snackbarHostState.showSnackbar(
                                            message = "Deleted ${schedule.formattedTime()} schedule",
                                            actionLabel = "Undo",
                                            duration = SnackbarDuration.Short,
                                        )
                                        if (result == SnackbarResult.ActionPerformed) {
                                            onUpsertSchedule(schedule)
                                        }
                                    }
                                },
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { showNewScheduleDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Check Schedule")
                    }
                }
            }

            // 5. Permission Status Checklist
            item(key = "permissions_section") {
                SettingsSectionCard(title = "Permissions Checklist") {
                    PermissionChecklistRow(
                        title = "Location (Approximate)",
                        subtitle = "Approximate location is used to detect whether you are closer to Home or Work.",
                        granted = permissions.locationGranted,
                        actionLabel = if (locationPermanentlyDenied) "Settings" else "Grant",
                        onFix = {
                            if (locationPermanentlyDenied) {
                                PermissionHelper.openAppDetailsSettings(context)
                            } else {
                                onMarkLocationPermissionRequested()
                                locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                            }
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    PermissionChecklistRow(
                        title = "Background Location (Optional)",
                        subtitle = "Lets the widget and scheduled checks flip direction automatically without opening the app. Without it, background checks use your last known direction.",
                        granted = permissions.backgroundLocationGranted,
                        actionLabel = "Settings",
                        onFix = { PermissionHelper.openAppDetailsSettings(context) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    PermissionChecklistRow(
                        title = "Notifications",
                        subtitle = "Required to post delay and cancellation alerts.",
                        granted = permissions.notificationsGranted,
                        actionLabel = if (notificationsPermanentlyDenied) "Settings" else "Enable",
                        onFix = {
                            if (notificationsPermanentlyDenied) {
                                PermissionHelper.openNotificationSettings(context)
                            } else {
                                onMarkNotificationsPermissionRequested()
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    PermissionChecklistRow(
                        title = "Exact Alarms",
                        subtitle = "Required for on-time checks; without it, Android may delay checks in Doze mode.",
                        granted = permissions.exactAlarmsGranted,
                        actionLabel = "Allow",
                        onFix = { PermissionHelper.openExactAlarmSettings(context) },
                    )
                }
            }

            // 6. Attribution / About Footer
            item(key = "about_footer") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.nre_attribution),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "UK Commute Rail Tracker v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    // Station picker modal
    stationPickerTarget?.let { target ->
        val isHome = target == StationPickTarget.HOME
        StationPickerDialog(
            title = if (isHome) "Select Home Station" else "Select Work Station",
            selectedCrs = if (isHome) prefs.homeStation.crs else prefs.workStation.crs,
            disabledCrs = if (isHome) prefs.workStation.crs else prefs.homeStation.crs,
            disabledReason = if (isHome) "Already your Work station" else "Already your Home station",
            results = stationSearchResults,
            onQueryChange = onSearchStations,
            onStationSelected = { station ->
                if (isHome) {
                    onSelectHomeStation(station)
                } else {
                    onSelectWorkStation(station)
                }
                stationPickerTarget = null
            },
            onDismiss = { stationPickerTarget = null },
        )
    }

    // Add / Edit schedule modal
    if (showNewScheduleDialog || editingSchedule != null) {
        ScheduleEditorDialog(
            initialSchedule = editingSchedule,
            homeCrs = prefs.homeStation.crs,
            workCrs = prefs.workStation.crs,
            onSave = { schedule ->
                onUpsertSchedule(schedule)
                showNewScheduleDialog = false
                editingSchedule = null
            },
            onDismiss = {
                showNewScheduleDialog = false
                editingSchedule = null
            },
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}

@Composable
private fun StationRow(
    label: String,
    station: Station,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "${station.name} (${station.crs})",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
        }
        Text(
            text = "Change",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun ScheduleRow(
    schedule: NotificationSchedule,
    homeCrs: String,
    workCrs: String,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val dirLabel = when (schedule.directionOverride) {
        DirectionMode.AUTO_LOCATION -> "Auto"
        DirectionMode.HOME_TO_WORK -> "$homeCrs→$workCrs"
        DirectionMode.WORK_TO_HOME -> "$workCrs→$homeCrs"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = schedule.formattedTime(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "${formatDaysSummary(schedule.daysOfWeek)} • $dirLabel • ≥${schedule.delayThresholdMinutes}m",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Switch(
            checked = schedule.enabled,
            onCheckedChange = onToggle,
        )

        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = "Delete schedule",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PermissionChecklistRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    onFix: () -> Unit,
) {
    val statusColors = LocalRailStatusColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
            contentDescription = if (granted) "Granted" else "Missing",
            tint = if (granted) statusColors.onTimeContent else statusColors.delayedContent,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!granted) {
            FilledTonalButton(onClick = onFix) {
                Text(actionLabel)
            }
        } else {
            Text(
                text = "Granted",
                style = MaterialTheme.typography.labelMedium,
                color = statusColors.onTimeContent,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private fun formatDaysSummary(days: Set<Int>): String {
    return when {
        days == NotificationSchedule.ALL_DAYS -> "Every day"
        days == NotificationSchedule.WEEKDAYS -> "Mon–Fri"
        days == setOf(6, 7) -> "Sat–Sun"
        else -> {
            val names = mapOf(
                1 to "Mon",
                2 to "Tue",
                3 to "Wed",
                4 to "Thu",
                5 to "Fri",
                6 to "Sat",
                7 to "Sun",
            )
            days.sorted().mapNotNull { names[it] }.joinToString(", ")
        }
    }
}
