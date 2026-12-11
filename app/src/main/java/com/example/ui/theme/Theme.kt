package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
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

enum class ThemePreference(
    val displayName: String,
    val isDark: Boolean,
    val swatchPrimary: Color,
    val swatchSecondary: Color,
    val swatchTertiary: Color,
    val swatchSurface: Color
) {
    SYSTEM(
        displayName = "System",
        isDark = true,
        swatchPrimary = CrimsonVibrantDark,
        swatchSecondary = AudioIndigoDark,
        swatchTertiary = OfflineEmeraldDark,
        swatchSurface = DarkSurfaceVariant
    ),
    DARK(
        displayName = "Dark",
        isDark = true,
        swatchPrimary = CrimsonVibrantDark,
        swatchSecondary = AudioIndigoDark,
        swatchTertiary = OfflineEmeraldDark,
        swatchSurface = DarkBackground
    ),
    LIGHT(
        displayName = "Light",
        isDark = false,
        swatchPrimary = CrimsonPrimary,
        swatchSecondary = AudioIndigoLight,
        swatchTertiary = OfflineEmeraldLight,
        swatchSurface = LightBackground
    ),
    CYBERPUNK(
        displayName = "Cyberpunk",
        isDark = true,
        swatchPrimary = Color(0xFFFF007F),
        swatchSecondary = Color(0xFF00E5FF),
        swatchTertiary = Color(0xFFFFEA00),
        swatchSurface = Color(0xFF160F20)
    ),
    AURORA(
        displayName = "Aurora",
        isDark = true,
        swatchPrimary = Color(0xFF00F5D4),
        swatchSecondary = Color(0xFF9B5DE5),
        swatchTertiary = Color(0xFFF15BB5),
        swatchSurface = Color(0xFF0A1F29)
    ),
    NEON_RETRO(
        displayName = "Synthwave",
        isDark = true,
        swatchPrimary = Color(0xFFFF2A85),
        swatchSecondary = Color(0xFF05D9E8),
        swatchTertiary = Color(0xFFFFE66D),
        swatchSurface = Color(0xFF1A0D35)
    ),
    COSMIC_NEBULA(
        displayName = "Nebula",
        isDark = true,
        swatchPrimary = Color(0xFFE040FB),
        swatchSecondary = Color(0xFF18FFFF),
        swatchTertiary = Color(0xFFFF6D00),
        swatchSurface = Color(0xFF170B2E)
    ),
    TROPICAL_CORAL(
        displayName = "Tropical",
        isDark = true,
        swatchPrimary = Color(0xFFFF5E5B),
        swatchSecondary = Color(0xFF00CECB),
        swatchTertiary = Color(0xFFFFED66),
        swatchSurface = Color(0xFF0D282D)
    ),
    EMERALD(
        displayName = "Emerald",
        isDark = true,
        swatchPrimary = Color(0xFFD4AF37),
        swatchSecondary = Color(0xFF00C853),
        swatchTertiary = Color(0xFF00B0FF),
        swatchSurface = Color(0xFF0D2214)
    ),
    RAINFOREST(
        displayName = "Jungle",
        isDark = true,
        swatchPrimary = Color(0xFFAEEA00),
        swatchSecondary = Color(0xFF00E5FF),
        swatchTertiary = Color(0xFFFF4081),
        swatchSurface = Color(0xFF0B2918)
    ),
    SUNSET(
        displayName = "Sunset",
        isDark = true,
        swatchPrimary = Color(0xFFFF6F00),
        swatchSecondary = Color(0xFFFF1744),
        swatchTertiary = Color(0xFFFFD54F),
        swatchSurface = Color(0xFF22110A)
    ),
    VOLCANIC_GOLD(
        displayName = "Lava Gold",
        isDark = true,
        swatchPrimary = Color(0xFFFFB300),
        swatchSecondary = Color(0xFFFF3D00),
        swatchTertiary = Color(0xFFFF80AB),
        swatchSurface = Color(0xFF23100B)
    ),
    MIDNIGHT(
        displayName = "Midnight",
        isDark = true,
        swatchPrimary = Color(0xFF7C4DFF),
        swatchSecondary = Color(0xFF00E5FF),
        swatchTertiary = Color(0xFF00E676),
        swatchSurface = Color(0xFF121424)
    ),
    CANDY_POP(
        displayName = "Candy Pop",
        isDark = false,
        swatchPrimary = Color(0xFFEC4899),
        swatchSecondary = Color(0xFF0EA5E9),
        swatchTertiary = Color(0xFFF59E0B),
        swatchSurface = Color(0xFFFFF0F7)
    ),
    LAGOON_BREEZE(
        displayName = "Lagoon",
        isDark = false,
        swatchPrimary = Color(0xFF00897B),
        swatchSecondary = Color(0xFF2563EB),
        swatchTertiary = Color(0xFFF97316),
        swatchSurface = Color(0xFFE6FAF7)
    ),
    CITRUS_SPLASH(
        displayName = "Citrus",
        isDark = false,
        swatchPrimary = Color(0xFFEA580C),
        swatchSecondary = Color(0xFF16A34A),
        swatchTertiary = Color(0xFF9333EA),
        swatchSurface = Color(0xFFFFF6E5)
    ),
    CHERRY_BLOSSOM(
        displayName = "Sakura",
        isDark = false,
        swatchPrimary = Color(0xFFE11D74),
        swatchSecondary = Color(0xFF10B981),
        swatchTertiary = Color(0xFF8B5CF6),
        swatchSurface = Color(0xFFFFEBF3)
    ),
    ARCTIC_PRISM(
        displayName = "Prism",
        isDark = false,
        swatchPrimary = Color(0xFF7C3AED),
        swatchSecondary = Color(0xFF06B6D4),
        swatchTertiary = Color(0xFFF43F5E),
        swatchSurface = Color(0xFFEEF0FF)
    )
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

private val CyberpunkColorScheme = darkColorScheme(
    primary = Color(0xFFFF007F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF5D0030),
    onPrimaryContainer = Color(0xFFFFD1EA),
    secondary = Color(0xFF00E5FF),
    onSecondary = Color(0xFF00363D),
    secondaryContainer = Color(0xFF004F59),
    onSecondaryContainer = Color(0xFFB8F8FF),
    tertiary = Color(0xFFFFEA00),
    onTertiary = Color(0xFF332F00),
    tertiaryContainer = Color(0xFF4D4600),
    onTertiaryContainer = Color(0xFFFFF9B0),
    background = Color(0xFF0B0712),
    onBackground = Color(0xFFF6EEFF),
    surface = Color(0xFF160F24),
    onSurface = Color(0xFFF6EEFF),
    surfaceVariant = Color(0xFF251A3A),
    onSurfaceVariant = Color(0xFFD2C4E3),
    surfaceContainerLow = Color(0xFF1A112A),
    surfaceContainer = Color(0xFF251A3A),
    surfaceContainerHigh = Color(0xFF33244F),
    outline = Color(0xFF5A3F80),
)

private val AuroraColorScheme = darkColorScheme(
    primary = Color(0xFF00F5D4),
    onPrimary = Color(0xFF003830),
    primaryContainer = Color(0xFF00574B),
    onPrimaryContainer = Color(0xFFA8FFF1),
    secondary = Color(0xFF9B5DE5),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF3D1C6E),
    onSecondaryContainer = Color(0xFFEBDCFF),
    tertiary = Color(0xFFF15BB5),
    onTertiary = Color(0xFF420029),
    tertiaryContainer = Color(0xFF6B144A),
    onTertiaryContainer = Color(0xFFFFD6EE),
    background = Color(0xFF04131A),
    onBackground = Color(0xFFE6FCFA),
    surface = Color(0xFF091E28),
    onSurface = Color(0xFFE6FCFA),
    surfaceVariant = Color(0xFF112E3C),
    onSurfaceVariant = Color(0xFFA7D4DE),
    surfaceContainerLow = Color(0xFF0C2430),
    surfaceContainer = Color(0xFF112E3C),
    surfaceContainerHigh = Color(0xFF194154),
    outline = Color(0xFF265C73),
)

private val NeonRetroColorScheme = darkColorScheme(
    primary = Color(0xFFFF2A85),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF6E0838),
    onPrimaryContainer = Color(0xFFFFD4E6),
    secondary = Color(0xFF05D9E8),
    onSecondary = Color(0xFF00343A),
    secondaryContainer = Color(0xFF045660),
    onSecondaryContainer = Color(0xFFB5F9FF),
    tertiary = Color(0xFFFFE66D),
    onTertiary = Color(0xFF3A3100),
    tertiaryContainer = Color(0xFF5C4E08),
    onTertiaryContainer = Color(0xFFFFF6BF),
    background = Color(0xFF120826),
    onBackground = Color(0xFFF9EEFF),
    surface = Color(0xFF1B0D38),
    onSurface = Color(0xFFF9EEFF),
    surfaceVariant = Color(0xFF291452),
    onSurfaceVariant = Color(0xFFD6B9F2),
    surfaceContainerLow = Color(0xFF201042),
    surfaceContainer = Color(0xFF291452),
    surfaceContainerHigh = Color(0xFF381C6E),
    outline = Color(0xFF6133AD),
)

private val CosmicNebulaColorScheme = darkColorScheme(
    primary = Color(0xFFE040FB),
    onPrimary = Color(0xFF32003D),
    primaryContainer = Color(0xFF5D0873),
    onPrimaryContainer = Color(0xFFFCD6FF),
    secondary = Color(0xFF18FFFF),
    onSecondary = Color(0xFF003737),
    secondaryContainer = Color(0xFF005759),
    onSecondaryContainer = Color(0xFFB8FFFF),
    tertiary = Color(0xFFFF6D00),
    onTertiary = Color(0xFF3E1800),
    tertiaryContainer = Color(0xFF662900),
    onTertiaryContainer = Color(0xFFFFDBC2),
    background = Color(0xFF0D051C),
    onBackground = Color(0xFFF5EBFF),
    surface = Color(0xFF160B2E),
    onSurface = Color(0xFFF5EBFF),
    surfaceVariant = Color(0xFF231347),
    onSurfaceVariant = Color(0xFFCBB6EB),
    surfaceContainerLow = Color(0xFF1B0E38),
    surfaceContainer = Color(0xFF231347),
    surfaceContainerHigh = Color(0xFF321C63),
    outline = Color(0xFF533399),
)

private val TropicalCoralColorScheme = darkColorScheme(
    primary = Color(0xFFFF5E5B),
    onPrimary = Color(0xFF3B0605),
    primaryContainer = Color(0xFF6E1615),
    onPrimaryContainer = Color(0xFFFFD8D7),
    secondary = Color(0xFF00CECB),
    onSecondary = Color(0xFF003534),
    secondaryContainer = Color(0xFF005755),
    onSecondaryContainer = Color(0xFFB3FFFE),
    tertiary = Color(0xFFFFED66),
    onTertiary = Color(0xFF383200),
    tertiaryContainer = Color(0xFF595000),
    onTertiaryContainer = Color(0xFFFFFABD),
    background = Color(0xFF071A1D),
    onBackground = Color(0xFFE8FBF9),
    surface = Color(0xFF0D282D),
    onSurface = Color(0xFFE8FBF9),
    surfaceVariant = Color(0xFF163B42),
    onSurfaceVariant = Color(0xFFADD8D6),
    surfaceContainerLow = Color(0xFF102F35),
    surfaceContainer = Color(0xFF163B42),
    surfaceContainerHigh = Color(0xFF1F5059),
    outline = Color(0xFF317480),
)

private val EmeraldColorScheme = darkColorScheme(
    primary = Color(0xFFD4AF37),
    onPrimary = Color(0xFF1F1800),
    primaryContainer = Color(0xFF524200),
    onPrimaryContainer = Color(0xFFFFEFA8),
    secondary = Color(0xFF00C853),
    onSecondary = Color(0xFF003613),
    secondaryContainer = Color(0xFF00531F),
    onSecondaryContainer = Color(0xFFB4FFCC),
    tertiary = Color(0xFF00B0FF),
    onTertiary = Color(0xFF003352),
    background = Color(0xFF05120A),
    onBackground = Color(0xFFE2F8EC),
    surface = Color(0xFF0D2214),
    onSurface = Color(0xFFE2F8EC),
    surfaceVariant = Color(0xFF163822),
    onSurfaceVariant = Color(0xFFB8D9C5),
    surfaceContainerLow = Color(0xFF0D2214),
    surfaceContainer = Color(0xFF163822),
    surfaceContainerHigh = Color(0xFF214E32),
    outline = Color(0xFF326B49),
)

private val RainforestColorScheme = darkColorScheme(
    primary = Color(0xFFAEEA00),
    onPrimary = Color(0xFF213000),
    primaryContainer = Color(0xFF3D5700),
    onPrimaryContainer = Color(0xFFE9FF9E),
    secondary = Color(0xFF00E5FF),
    onSecondary = Color(0xFF00363D),
    secondaryContainer = Color(0xFF005561),
    onSecondaryContainer = Color(0xFFB5F9FF),
    tertiary = Color(0xFFFF4081),
    onTertiary = Color(0xFF42001B),
    tertiaryContainer = Color(0xFF6B0C34),
    onTertiaryContainer = Color(0xFFFFD4E3),
    background = Color(0xFF06180E),
    onBackground = Color(0xFFE6FAED),
    surface = Color(0xFF0B2918),
    onSurface = Color(0xFFE6FAED),
    surfaceVariant = Color(0xFF123D25),
    onSurfaceVariant = Color(0xFFB2DEC3),
    surfaceContainerLow = Color(0xFF0E301D),
    surfaceContainer = Color(0xFF123D25),
    surfaceContainerHigh = Color(0xFF1A5233),
    outline = Color(0xFF2D784E),
)

private val SunsetColorScheme = darkColorScheme(
    primary = Color(0xFFFF6F00),
    onPrimary = Color(0xFF381A00),
    primaryContainer = Color(0xFF733800),
    onPrimaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFFFF1744),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFF69001A),
    onSecondaryContainer = Color(0xFFFFD9DF),
    tertiary = Color(0xFFFFD54F),
    onTertiary = Color(0xFF402D00),
    background = Color(0xFF140805),
    onBackground = Color(0xFFFBEFEF),
    surface = Color(0xFF22110A),
    onSurface = Color(0xFFFBEFEF),
    surfaceVariant = Color(0xFF361C11),
    onSurfaceVariant = Color(0xFFE7BDB2),
    surfaceContainerLow = Color(0xFF22110A),
    surfaceContainer = Color(0xFF361C11),
    surfaceContainerHigh = Color(0xFF4C2718),
    outline = Color(0xFF783E28),
)

private val VolcanicGoldColorScheme = darkColorScheme(
    primary = Color(0xFFFFB300),
    onPrimary = Color(0xFF382400),
    primaryContainer = Color(0xFF634100),
    onPrimaryContainer = Color(0xFFFFE4A3),
    secondary = Color(0xFFFF3D00),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF6B1700),
    onSecondaryContainer = Color(0xFFFFD8CC),
    tertiary = Color(0xFFFF80AB),
    onTertiary = Color(0xFF47001E),
    background = Color(0xFF150906),
    onBackground = Color(0xFFFFEFEA),
    surface = Color(0xFF23100B),
    onSurface = Color(0xFFFFEFEA),
    surfaceVariant = Color(0xFF361912),
    onSurfaceVariant = Color(0xFFE8BEB3),
    surfaceContainerLow = Color(0xFF29130D),
    surfaceContainer = Color(0xFF361912),
    surfaceContainerHigh = Color(0xFF4B231A),
    outline = Color(0xFF7A3B2B),
)

private val MidnightColorScheme = darkColorScheme(
    primary = Color(0xFF7C4DFF),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF311199),
    onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFF00E5FF),
    onSecondary = Color(0xFF00363D),
    secondaryContainer = Color(0xFF004E59),
    onSecondaryContainer = Color(0xFFB8F8FF),
    tertiary = Color(0xFF00E676),
    onTertiary = Color(0xFF003915),
    background = Color(0xFF080914),
    onBackground = Color(0xFFE4E1EC),
    surface = Color(0xFF121424),
    onSurface = Color(0xFFE4E1EC),
    surfaceVariant = Color(0xFF1F2236),
    onSurfaceVariant = Color(0xFFC6C5D0),
    surfaceContainerLow = Color(0xFF121424),
    surfaceContainer = Color(0xFF1F2236),
    surfaceContainerHigh = Color(0xFF2D304A),
    outline = Color(0xFF494D73),
)

private val CandyPopColorScheme = lightColorScheme(
    primary = Color(0xFFEC4899),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD6EC),
    onPrimaryContainer = Color(0xFF570831),
    secondary = Color(0xFF0EA5E9),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1F0FF),
    onSecondaryContainer = Color(0xFF043652),
    tertiary = Color(0xFFF59E0B),
    onTertiary = Color(0xFF3B2200),
    tertiaryContainer = Color(0xFFFFECC2),
    onTertiaryContainer = Color(0xFF4A2B00),
    background = Color(0xFFFFF5FA),
    onBackground = Color(0xFF24101B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF24101B),
    surfaceVariant = Color(0xFFFCE4F1),
    onSurfaceVariant = Color(0xFF6E475C),
    surfaceContainerLow = Color(0xFFFFF0F7),
    surfaceContainer = Color(0xFFFCE4F1),
    surfaceContainerHigh = Color(0xFFF8D2E7),
    outline = Color(0xFFF0B6D6),
)

private val LagoonBreezeColorScheme = lightColorScheme(
    primary = Color(0xFF00897B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFBDF5EE),
    onPrimaryContainer = Color(0xFF003832),
    secondary = Color(0xFF2563EB),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD8E6FF),
    onSecondaryContainer = Color(0xFF0A2463),
    tertiary = Color(0xFFF97316),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE1CC),
    onTertiaryContainer = Color(0xFF4D1D00),
    background = Color(0xFFEEFCFA),
    onBackground = Color(0xFF0B2421),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0B2421),
    surfaceVariant = Color(0xFFDDF6F2),
    onSurfaceVariant = Color(0xFF3E635E),
    surfaceContainerLow = Color(0xFFE6FAF7),
    surfaceContainer = Color(0xFFDDF6F2),
    surfaceContainerHigh = Color(0xFFC8EDE7),
    outline = Color(0xFF9EDCD3),
)

private val CitrusSplashColorScheme = lightColorScheme(
    primary = Color(0xFFEA580C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDEC9),
    onPrimaryContainer = Color(0xFF4D1A00),
    secondary = Color(0xFF16A34A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1FAD7),
    onSecondaryContainer = Color(0xFF053B17),
    tertiary = Color(0xFF9333EA),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF0DBFF),
    onTertiaryContainer = Color(0xFF390866),
    background = Color(0xFFFFFBEB),
    onBackground = Color(0xFF291807),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF291807),
    surfaceVariant = Color(0xFFFEF0D6),
    onSurfaceVariant = Color(0xFF6B4E2D),
    surfaceContainerLow = Color(0xFFFFF6E5),
    surfaceContainer = Color(0xFFFEF0D6),
    surfaceContainerHigh = Color(0xFFFCE3B8),
    outline = Color(0xFFF2C88B),
)

private val CherryBlossomColorScheme = lightColorScheme(
    primary = Color(0xFFE11D74),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD4E6),
    onPrimaryContainer = Color(0xFF540529),
    secondary = Color(0xFF10B981),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFCE8),
    onSecondaryContainer = Color(0xFF034029),
    tertiary = Color(0xFF8B5CF6),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEBDEFF),
    onTertiaryContainer = Color(0xFF301070),
    background = Color(0xFFFFF0F6),
    onBackground = Color(0xFF290E1B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF290E1B),
    surfaceVariant = Color(0xFFFCE0ED),
    onSurfaceVariant = Color(0xFF704558),
    surfaceContainerLow = Color(0xFFFFEBF3),
    surfaceContainer = Color(0xFFFCE0ED),
    surfaceContainerHigh = Color(0xFFF7CCE0),
    outline = Color(0xFFEDAEC9),
)

private val ArcticPrismColorScheme = lightColorScheme(
    primary = Color(0xFF7C3AED),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEADFFF),
    onPrimaryContainer = Color(0xFF2E0B6E),
    secondary = Color(0xFF06B6D4),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCF7FF),
    onSecondaryContainer = Color(0xFF033B47),
    tertiary = Color(0xFFF43F5E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFD9E0),
    onTertiaryContainer = Color(0xFF540617),
    background = Color(0xFFF3F4FF),
    onBackground = Color(0xFF14132B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14132B),
    surfaceVariant = Color(0xFFE5E7FF),
    onSurfaceVariant = Color(0xFF4E4C73),
    surfaceContainerLow = Color(0xFFEEF0FF),
    surfaceContainer = Color(0xFFE5E7FF),
    surfaceContainerHigh = Color(0xFFD6D9FC),
    outline = Color(0xFFBDC2F5),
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
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> systemDark
        else -> themePreference.isDark
    }

    val colorScheme: ColorScheme = when (themePreference) {
        ThemePreference.SYSTEM -> if (systemDark) DarkColorScheme else LightColorScheme
        ThemePreference.DARK -> DarkColorScheme
        ThemePreference.LIGHT -> LightColorScheme
        ThemePreference.CYBERPUNK -> CyberpunkColorScheme
        ThemePreference.AURORA -> AuroraColorScheme
        ThemePreference.NEON_RETRO -> NeonRetroColorScheme
        ThemePreference.COSMIC_NEBULA -> CosmicNebulaColorScheme
        ThemePreference.TROPICAL_CORAL -> TropicalCoralColorScheme
        ThemePreference.EMERALD -> EmeraldColorScheme
        ThemePreference.RAINFOREST -> RainforestColorScheme
        ThemePreference.SUNSET -> SunsetColorScheme
        ThemePreference.VOLCANIC_GOLD -> VolcanicGoldColorScheme
        ThemePreference.MIDNIGHT -> MidnightColorScheme
        ThemePreference.CANDY_POP -> CandyPopColorScheme
        ThemePreference.LAGOON_BREEZE -> LagoonBreezeColorScheme
        ThemePreference.CITRUS_SPLASH -> CitrusSplashColorScheme
        ThemePreference.CHERRY_BLOSSOM -> CherryBlossomColorScheme
        ThemePreference.ARCTIC_PRISM -> ArcticPrismColorScheme
    }

    val extendedColors = when (themePreference) {
        ThemePreference.SYSTEM,
        ThemePreference.DARK,
        ThemePreference.LIGHT -> if (darkTheme) {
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
        else -> ExtendedColors(
            offlineReady = colorScheme.tertiary,
            scheduledAmber = colorScheme.secondary,
            audioIndigo = colorScheme.primary,
            mutedText = colorScheme.onSurfaceVariant,
            subtleBorder = colorScheme.outline,
            elevatedCard = colorScheme.surfaceContainerHigh,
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
