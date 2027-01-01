package uk.commute.railtracker.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val FallbackDarkColors = darkColorScheme(
    primary = Color(0xFF93C5FD),
    onPrimary = Color(0xFF0A2540),
    primaryContainer = Color(0xFF163D63),
    onPrimaryContainer = Color(0xFFD6E8FF),
    secondary = Color(0xFFCBD5E1),
    onSecondary = Color(0xFF1E293B),
    background = Color(0xFF0F1419),
    surface = Color(0xFF141B22),
    surfaceVariant = Color(0xFF1E2833),
)

private val FallbackLightColors = lightColorScheme(
    primary = Color(0xFF0F3D66),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E7FA),
    onPrimaryContainer = Color(0xFF07223B),
    secondary = Color(0xFF475569),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F8FA),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE9EEF5),
)

@Immutable
data class RailStatusColors(
    val onTimeContainer: Color,
    val onTimeContent: Color,
    val delayedContainer: Color,
    val delayedContent: Color,
    val cancelledContainer: Color,
    val cancelledContent: Color,
    val warningBannerContainer: Color,
    val warningBannerContent: Color,
)

private val LightStatusColors = RailStatusColors(
    onTimeContainer = Color(0xFFDCFCE7),
    onTimeContent = Color(0xFF166534),
    delayedContainer = Color(0xFFFEF3C7),
    delayedContent = Color(0xFF92400E),
    cancelledContainer = Color(0xFFFEE2E2),
    cancelledContent = Color(0xFF991B1B),
    warningBannerContainer = Color(0xFFFFF7ED),
    warningBannerContent = Color(0xFF9A3412),
)

private val DarkStatusColors = RailStatusColors(
    onTimeContainer = Color(0xFF14532D),
    onTimeContent = Color(0xFF86EFAC),
    delayedContainer = Color(0xFF78350F),
    delayedContent = Color(0xFFFDE68A),
    cancelledContainer = Color(0xFF7F1D1D),
    cancelledContent = Color(0xFFFECACA),
    warningBannerContainer = Color(0xFF431407),
    warningBannerContent = Color(0xFFFDBA74),
)

val LocalRailStatusColors = staticCompositionLocalOf { LightStatusColors }

@Composable
fun UKRailTrackerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && darkTheme -> dynamicDarkColorScheme(context)
        dynamicColor && !darkTheme -> dynamicLightColorScheme(context)
        darkTheme -> FallbackDarkColors
        else -> FallbackLightColors
    }

    val statusColors = if (darkTheme) DarkStatusColors else LightStatusColors

    CompositionLocalProvider(LocalRailStatusColors provides statusColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
