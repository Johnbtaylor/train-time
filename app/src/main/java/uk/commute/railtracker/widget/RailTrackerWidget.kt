package uk.commute.railtracker.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import uk.commute.railtracker.MainActivity
import uk.commute.railtracker.R
import uk.commute.railtracker.RailTrackerApplication
import uk.commute.railtracker.data.preferences.UserPreferences
import uk.commute.railtracker.domain.logic.BoardFreshness
import uk.commute.railtracker.domain.logic.RouteResolver
import uk.commute.railtracker.domain.model.TrainService
import uk.commute.railtracker.domain.model.TrainStatus

class RailTrackerWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as RailTrackerApplication
        val initialPrefs = app.container.preferencesRepository.currentPreferences()

        provideContent {
            val prefs by app.container.preferencesRepository.preferencesFlow
                .collectAsState(initial = initialPrefs)

            GlanceTheme {
                WidgetContent(
                    prefs = prefs,
                    nowEpochMillis = System.currentTimeMillis(),
                )
            }
        }
    }
}

@Composable
private fun WidgetContent(
    prefs: UserPreferences,
    nowEpochMillis: Long,
) {
    val activeRoute = RouteResolver.routeFor(
        prefs = prefs,
        nowEpochMillis = nowEpochMillis,
    )
    val routeLabel = "${activeRoute.origin.crs} → ${activeRoute.destination.crs}"

    // H2: Only display cached trains when the board matches the currently active route.
    val matchingBoard = prefs.cachedBoard?.takeIf { RouteResolver.matchesRoute(it, activeRoute) }
    val isStale = BoardFreshness.isStale(matchingBoard, nowEpochMillis)
    val hasError = !prefs.lastError.isNullOrBlank()

    val baseUpdatedText = BoardFreshness.formatWidgetUpdatedLabel(
        board = matchingBoard,
        nowEpochMillis = nowEpochMillis,
    )

    val footerStatusText = when {
        matchingBoard == null && prefs.cachedBoard != null -> "Updating $routeLabel…"
        hasError && matchingBoard != null -> "${baseUpdatedText.removePrefix("Updated ")} • Refresh failed"
        isStale && matchingBoard != null -> "$baseUpdatedText • Stale"
        else -> baseUpdatedText
    }

    val footerStatusColor = when {
        hasError && matchingBoard != null -> ColorProvider(day = Color(0xFFB91C1C), night = Color(0xFFF87171))
        isStale && matchingBoard != null -> ColorProvider(day = Color(0xFFB45309), night = Color(0xFFFBBF24))
        else -> GlanceTheme.colors.onSurfaceVariant
    }

    val badgeLabel = matchingBoard?.directionSource?.badgeLabel() ?: activeRoute.source.badgeLabel()

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(16.dp)
            .clickable(actionStartActivity<MainActivity>())
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        // Header: Route + Swap + Refresh
        // R4: Use full 48dp height when resized tall (>=160dp); in compact 4x2 cells (minHeight 110dp),
        // 48dp width x 36dp height keeps all 3 train rows legible without vertical clipping.
        val widgetSize = androidx.glance.LocalSize.current
        val buttonHeight = if (widgetSize.height >= 160.dp) 48.dp else 36.dp
        val buttonWidth = 48.dp

        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = routeLabel,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                ),
                modifier = GlanceModifier.defaultWeight(),
                maxLines = 1,
            )

            Box(
                modifier = GlanceModifier
                    .width(buttonWidth)
                    .height(buttonHeight)
                    .clickable(actionRunCallback<SwapDirectionWidgetAction>()),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = GlanceModifier
                        .size(32.dp)
                        .cornerRadius(16.dp)
                        .background(GlanceTheme.colors.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_swap_horiz),
                        contentDescription = "Swap direction",
                        modifier = GlanceModifier.size(18.dp),
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.onSecondaryContainer),
                    )
                }
            }

            Box(
                modifier = GlanceModifier
                    .width(buttonWidth)
                    .height(buttonHeight)
                    .clickable(actionRunCallback<RefreshWidgetAction>()),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = GlanceModifier
                        .size(32.dp)
                        .cornerRadius(16.dp)
                        .background(GlanceTheme.colors.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_refresh),
                        contentDescription = "Refresh departures",
                        modifier = GlanceModifier.size(18.dp),
                        colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer),
                    )
                }
            }
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        // Compact 3-row train list
        val trains = matchingBoard?.trains.orEmpty().take(3)
        if (trains.isNotEmpty()) {
            Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                trains.forEachIndexed { index, train ->
                    TrainWidgetRow(train = train)
                    if (index < trains.lastIndex) {
                        Spacer(modifier = GlanceModifier.height(4.dp))
                    }
                }
            }
        } else {
            Box(
                modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                contentAlignment = Alignment.Center,
            ) {
                val emptyText = when {
                    prefs.effectiveApiKey.isBlank() -> "Add API key in Settings"
                    matchingBoard == null && prefs.cachedBoard != null -> "Updating $routeLabel…"
                    hasError -> prefs.lastError.orEmpty()
                    matchingBoard != null -> "No upcoming trains found"
                    else -> "Tap refresh for live trains"
                }
                Text(
                    text = emptyText,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    ),
                    maxLines = 2,
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(4.dp))

        // Footer timestamp / inline error / staleness + direction badge
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = footerStatusText,
                style = TextStyle(
                    color = footerStatusColor,
                    fontSize = 11.sp,
                ),
                modifier = GlanceModifier.defaultWeight(),
                maxLines = 1,
            )
            Spacer(modifier = GlanceModifier.width(6.dp))
            Text(
                text = badgeLabel,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurfaceVariant,
                    fontSize = 10.sp,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TrainWidgetRow(train: TrainService) {
    val statusColor = when (train.status) {
        TrainStatus.ON_TIME -> ColorProvider(day = Color(0xFF15803D), night = Color(0xFF4ADE80))
        TrainStatus.DELAYED -> ColorProvider(day = Color(0xFFB45309), night = Color(0xFFFBBF24))
        TrainStatus.CANCELLED -> ColorProvider(day = Color(0xFFB91C1C), night = Color(0xFFF87171))
    }

    val statusText = when (train.status) {
        TrainStatus.ON_TIME -> "On time"
        TrainStatus.CANCELLED -> "Cancelled"
        TrainStatus.DELAYED -> {
            if (train.etd.equals("Delayed", ignoreCase = true)) {
                "Delayed"
            } else if (train.delayMinutes != null && train.delayMinutes > 0) {
                "${train.etd} (+${train.delayMinutes}m)"
            } else {
                train.etd
            }
        }
    }

    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(GlanceTheme.colors.surfaceVariant)
            .cornerRadius(8.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = train.std,
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            ),
            modifier = GlanceModifier.width(44.dp),
            maxLines = 1,
        )

        Text(
            text = statusText,
            style = TextStyle(
                color = statusColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            modifier = GlanceModifier.defaultWeight(),
            maxLines = 1,
        )

        val platformText = if (train.platform.equals("TBC", ignoreCase = true)) {
            "TBC"
        } else {
            "Plat ${train.platform}"
        }
        Text(
            text = platformText,
            style = TextStyle(
                color = GlanceTheme.colors.onSurfaceVariant,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}
