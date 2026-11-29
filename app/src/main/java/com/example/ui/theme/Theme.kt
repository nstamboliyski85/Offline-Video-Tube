package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class ThemePreference {
    SYSTEM,
    DARK,
    LIGHT
}

@Immutable
data class ExtendedColors(
    val offlineReady: Color,
    val scheduledAmber: Color,
    val audioIndigo: Color,
    val mutedText: Color,
    val subtleBorder: Color,
    val elevatedCard: Color,
)

val LocalExtendedColors = staticCompositionLocalOf {
    ExtendedColors(
        offlineReady = OfflineEmeraldDark,
        scheduledAmber = ScheduleAmberDark,
        audioIndigo = AudioIndigoDark,
        mutedText = DarkOnSurfaceMuted,
        subtleBorder = DarkOutline,
        elevatedCard = DarkSurfaceElevated,
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = CrimsonVibrantDark,
    onPrimary = Color.White,
    primaryContainer = CrimsonSoftContainerDark,
    onPrimaryContainer = Color(0xFFFFD9DF),
    secondary = AudioIndigoDark,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1F2242),
    onSecondaryContainer = Color(0xFFE0E7FF),
    tertiary = OfflineEmeraldDark,
    onTertiary = Color(0xFF032319),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceMuted,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurfaceVariant,
    surfaceContainerHigh = DarkSurfaceElevated,
    outline = DarkOutline,
    outlineVariant = Color(0xFF1F232B),
)

private val LightColorScheme = lightColorScheme(
    primary = CrimsonPrimary,
    onPrimary = Color.White,
    primaryContainer = CrimsonSoftContainerLight,
    onPrimaryContainer = Color(0xFF4C0519),
    secondary = AudioIndigoLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0E7FF),
    onSecondaryContainer = Color(0xFF1E1B4B),
    tertiary = OfflineEmeraldLight,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceMuted,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurfaceVariant,
    surfaceContainerHigh = Color(0xFFEAECEF),
    outline = LightOutline,
    outlineVariant = Color(0xFFECEFF3),
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun OfflineVideoTubeTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
    }

    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extendedColors = if (darkTheme) {
        ExtendedColors(
            offlineReady = OfflineEmeraldDark,
            scheduledAmber = ScheduleAmberDark,
            audioIndigo = AudioIndigoDark,
            mutedText = DarkOnSurfaceMuted,
            subtleBorder = DarkOutline,
            elevatedCard = DarkSurfaceElevated,
        )
    } else {
        ExtendedColors(
            offlineReady = OfflineEmeraldLight,
            scheduledAmber = ScheduleAmberLight,
            audioIndigo = AudioIndigoLight,
            mutedText = LightOnSurfaceMuted,
            subtleBorder = LightOutline,
            elevatedCard = LightSurfaceElevated,
        )
    }

    CompositionLocalProvider(LocalExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AppShapes,
            content = content,
        )
    }
}

@Composable
fun OfflineYouTubeTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit,
) = OfflineVideoTubeTheme(themePreference = themePreference, content = content)

