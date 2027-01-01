package uk.commute.railtracker.ui.liveboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import uk.commute.railtracker.domain.logic.BoardFreshness
import uk.commute.railtracker.domain.model.TrainService
import uk.commute.railtracker.domain.model.TrainStatus
import uk.commute.railtracker.ui.theme.LocalRailStatusColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveBoardScreen(
    uiState: LiveBoardUiState,
    onRefresh: () -> Unit,
    onSwapDirection: () -> Unit,
    onToggleDisruptions: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val routeCrs = "${uiState.origin.crs} → ${uiState.destination.crs}"
    val routeNames = "${uiState.origin.name} → ${uiState.destination.name}"
    val statusColors = LocalRailStatusColors.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Lightweight UI-only ticker to keep relative age and 10-minute staleness badge current.
    var nowEpochMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lifecycleOwner, uiState.board?.updatedEpochMillis) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowEpochMillis = System.currentTimeMillis()
                delay(30_000L)
            }
        }
    }

    val isStale = BoardFreshness.isStale(uiState.board, nowEpochMillis)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = routeCrs,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = routeNames,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onSwapDirection) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = "Swap direction",
                        )
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh departures",
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (uiState.isRefreshing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Active location / direction badge bar (tappable to swap, with clear TalkBack action label)
                    item(key = "route_status_bar") {
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            AssistChip(
                                onClick = onSwapDirection,
                                label = { Text(uiState.directionBadge) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.MyLocation,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.SwapHoriz,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                modifier = Modifier.semantics {
                                    onClick(label = "Swap direction", action = null)
                                },
                            )
                            Text(
                                text = "Next 3 trains",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // Stale data warning banner when cached board is >= 10 minutes old
                    if (isStale && uiState.board != null) {
                        item(key = "stale_banner") {
                            StaleDataBanner(
                                updatedText = BoardFreshness.formatAppUpdatedLabel(uiState.board, nowEpochMillis),
                                onRefresh = onRefresh,
                            )
                        }
                    }

                    // Collapsible NRCC disruption alert card
                    val nrccMessages = uiState.board?.nrccMessages.orEmpty()
                    if (nrccMessages.isNotEmpty()) {
                        item(key = "nrcc_banner") {
                            DisruptionAlertCard(
                                messages = nrccMessages,
                                expanded = uiState.disruptionsExpanded,
                                onToggle = onToggleDisruptions,
                            )
                        }
                    }

                    // Error / missing API key card (shown alongside stale trains when applicable)
                    if (uiState.isMissingApiKey) {
                        item(key = "missing_api_key") {
                            MissingApiKeyCard(onOpenSettings = onOpenSettings)
                        }
                    } else if (!uiState.errorMessage.isNullOrBlank()) {
                        item(key = "error_banner") {
                            ErrorBannerCard(
                                message = uiState.errorMessage,
                                onRetry = onRefresh,
                            )
                        }
                    }

                    // Next 3 trains (only shown when board matches the current route)
                    val board = uiState.board
                    val trains = board?.trains.orEmpty().take(3)
                    when {
                        trains.isNotEmpty() -> {
                            items(
                                items = trains,
                                key = { it.serviceId },
                            ) { train ->
                                TrainServiceCard(
                                    train = train,
                                    destinationCrs = board?.destinationCrs ?: uiState.destination.crs,
                                )
                            }
                        }
                        board == null && !uiState.isMissingApiKey -> {
                            if (uiState.isRefreshing || uiState.errorMessage == null) {
                                item(key = "loading_route") {
                                    UpdatingRouteCard(
                                        routeCrs = routeCrs,
                                        isRefreshing = uiState.isRefreshing,
                                        onRefresh = onRefresh,
                                    )
                                }
                            }
                        }
                        board != null && !uiState.isMissingApiKey && !uiState.isRefreshing && uiState.errorMessage == null -> {
                            item(key = "empty_trains") {
                                EmptyTrainsCard(
                                    originName = uiState.origin.name,
                                    destinationName = uiState.destination.name,
                                    onRefresh = onRefresh,
                                )
                            }
                        }
                    }

                    // Footer timestamp with relative age and staleness tint
                    item(key = "footer") {
                        val updatedText = BoardFreshness.formatAppUpdatedLabel(
                            board = uiState.board,
                            nowEpochMillis = nowEpochMillis,
                        )
                        val footerColor = if (isStale) {
                            statusColors.delayedContent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = footerColor,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isStale) "$updatedText • May be out of date" else updatedText,
                                style = MaterialTheme.typography.bodySmall,
                                color = footerColor,
                                fontWeight = if (isStale) FontWeight.Medium else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StaleDataBanner(
    updatedText: String,
    onRefresh: () -> Unit,
) {
    val statusColors = LocalRailStatusColors.current
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = statusColors.delayedContainer,
            contentColor = statusColors.delayedContent,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Departures may be out of date",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = updatedText,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            FilledTonalButton(onClick = onRefresh) {
                Text("Refresh")
            }
        }
    }
}

@Composable
private fun UpdatingRouteCard(
    routeCrs: String,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isRefreshing) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                Text(
                    text = "Updating departures for $routeCrs…",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Train,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "No cached departures for $routeCrs yet",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(onClick = onRefresh) {
                    Text("Load Departures")
                }
            }
        }
    }
}

@Composable
private fun DisruptionAlertCard(
    messages: List<String>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val statusColors = LocalRailStatusColors.current
    Card(
        colors = CardDefaults.cardColors(
            containerColor = statusColors.warningBannerContainer,
            contentColor = statusColors.warningBannerContent,
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = "Disruption alert",
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (messages.size == 1) {
                        "Station disruption alert"
                    } else {
                        "${messages.size} station disruption alerts"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse alerts" else "Expand alerts",
                )
            }

            if (!expanded) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = messages.first(),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    messages.forEachIndexed { idx, msg ->
                        if (idx > 0) {
                            HorizontalDivider(
                                color = statusColors.warningBannerContent.copy(alpha = 0.2f),
                            )
                        }
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrainServiceCard(
    train: TrainService,
    destinationCrs: String,
) {
    val statusColors = LocalRailStatusColors.current
    val (badgeContainer, badgeContent, statusLabel) = when (train.status) {
        TrainStatus.ON_TIME -> Triple(
            statusColors.onTimeContainer,
            statusColors.onTimeContent,
            "On time",
        )
        TrainStatus.DELAYED -> {
            val detail = when {
                train.etd.equals("Delayed", ignoreCase = true) -> "Delayed"
                train.delayMinutes != null && train.delayMinutes > 0 ->
                    "Delayed • ${train.etd} (+${train.delayMinutes}m)"
                else -> "Delayed • ${train.etd}"
            }
            Triple(statusColors.delayedContainer, statusColors.delayedContent, detail)
        }
        TrainStatus.CANCELLED -> Triple(
            statusColors.cancelledContainer,
            statusColors.cancelledContent,
            "Cancelled",
        )
    }

    ElevatedCard(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = train.std,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(badgeContainer)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeContent,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Platform pill
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    val platLabel = if (train.platform.equals("TBC", ignoreCase = true)) {
                        "Plat TBC"
                    } else {
                        "Plat ${train.platform}"
                    }
                    Text(
                        text = platLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = train.operator,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp),
                )

                if (!train.estimatedArrivalAtDestination.isNullOrBlank()) {
                    Text(
                        text = "Arr $destinationCrs ${train.estimatedArrivalAtDestination}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }

            val reason = train.cancelReason ?: train.delayReason
            if (!reason.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MissingApiKeyCard(onOpenSettings: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Rail Data Marketplace API Key Required",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = "Enter your Rail Data Marketplace (Darwin LDBWS) consumer key in Settings to load live UK departures.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Button(onClick = onOpenSettings) {
                Text("Open Settings")
            }
        }
    }
}

@Composable
private fun ErrorBannerCard(
    message: String,
    onRetry: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(onClick = onRetry) {
                Text("Retry")
            }
        }
    }
}

@Composable
private fun EmptyTrainsCard(
    originName: String,
    destinationName: String,
    onRefresh: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Train,
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "No upcoming direct trains found",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "$originName → $destinationName",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(onClick = onRefresh) {
                Text("Refresh")
            }
        }
    }
}
