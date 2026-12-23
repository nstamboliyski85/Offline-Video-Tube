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
        displayName = "Ember",
        isDark = true,
        swatchPrimary = Color(0xFFE05C4D),
        swatchSecondary = Color(0xFF569FB8),
        swatchTertiary = Color(0xFFE5BA4C),
        swatchSurface = Color(0xFF1E1A1B)
    ),
    AURORA(
        displayName = "Seafoam",
        isDark = true,
        swatchPrimary = Color(0xFF4CB3A7),
        swatchSecondary = Color(0xFF7FA3B8),
        swatchTertiary = Color(0xFFDFAD5C),
        swatchSurface = Color(0xFF161E1E)
    ),
    NEON_RETRO(
        displayName = "Dusk Blue",
        isDark = true,
        swatchPrimary = Color(0xFFE37856),
        swatchSecondary = Color(0xFF6BA6C4),
        swatchTertiary = Color(0xFFE0C569),
        swatchSurface = Color(0xFF181D24)
    ),
    COSMIC_NEBULA(
        displayName = "Berry Dusk",
        isDark = true,
        swatchPrimary = Color(0xFFCA7B92),
        swatchSecondary = Color(0xFF7AA3B2),
        swatchTertiary = Color(0xFFDEB05C),
        swatchSurface = Color(0xFF1E191E)
    ),
    TROPICAL_CORAL(
        displayName = "Coast",
        isDark = true,
        swatchPrimary = Color(0xFFE67F67),
        swatchSecondary = Color(0xFF5AB0AA),
        swatchTertiary = Color(0xFFE6C869),
        swatchSurface = Color(0xFF171F20)
    ),
    EMERALD(
        displayName = "Honey",
        isDark = true,
        swatchPrimary = Color(0xFFDBB246),
        swatchSecondary = Color(0xFF69A175),
        swatchTertiary = Color(0xFF7AA6BA),
        swatchSurface = Color(0xFF191D19)
    ),
    RAINFOREST(
        displayName = "Moss",
        isDark = true,
        swatchPrimary = Color(0xFF9AB858),
        swatchSecondary = Color(0xFF66A69D),
        swatchTertiary = Color(0xFFDF8B59),
        swatchSurface = Color(0xFF181D17)
    ),
    SUNSET(
        displayName = "Amber",
        isDark = true,
        swatchPrimary = Color(0xFFEB9947),
        swatchSecondary = Color(0xFFCC6847),
        swatchTertiary = Color(0xFFE8C868),
        swatchSurface = Color(0xFF1C1713)
    ),
    VOLCANIC_GOLD(
        displayName = "Copper",
        isDark = true,
        swatchPrimary = Color(0xFFDF964C),
        swatchSecondary = Color(0xFFBA5E43),
        swatchTertiary = Color(0xFFE0B27A),
        swatchSurface = Color(0xFF1E1714)
    ),
    MIDNIGHT(
        displayName = "Slate",
        isDark = true,
        swatchPrimary = Color(0xFF79A0CC),
        swatchSecondary = Color(0xFFE08253),
        swatchTertiary = Color(0xFF81B38E),
        swatchSurface = Color(0xFF161A20)
    ),
    CANDY_POP(
        displayName = "Warm Ivory",
        isDark = false,
        swatchPrimary = Color(0xFFD1543E),
        swatchSecondary = Color(0xFF3E769E),
        swatchTertiary = Color(0xFFD9A326),
        swatchSurface = Color(0xFFF8F6F2)
    ),
    LAGOON_BREEZE(
        displayName = "Sage Mist",
        isDark = false,
        swatchPrimary = Color(0xFF368579),
        swatchSecondary = Color(0xFF3B6B91),
        swatchTertiary = Color(0xFFD47633),
        swatchSurface = Color(0xFFF2F6F4)
    ),
    CITRUS_SPLASH(
        displayName = "Apricot",
        isDark = false,
        swatchPrimary = Color(0xFFD46428),
        swatchSecondary = Color(0xFF477D52),
        swatchTertiary = Color(0xFF72628A),
        swatchSurface = Color(0xFFF8F3EC)
    ),
    CHERRY_BLOSSOM(
        displayName = "Rose",
        isDark = false,
        swatchPrimary = Color(0xFFC95561),
        swatchSecondary = Color(0xFF46806F),
        swatchTertiary = Color(0xFF827099),
        swatchSurface = Color(0xFFF8F3F2)
    ),
    ARCTIC_PRISM(
        displayName = "Paper",
        isDark = false,
        swatchPrimary = Color(0xFF3A526E),
        swatchSecondary = Color(0xFFCF5F32),
        swatchTertiary = Color(0xFF4F8060),
        swatchSurface = Color(0xFFF4F4F2)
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
    onPrimary = Color(0xFF1F130D),
    primaryContainer = CrimsonSoftContainerDark,
    onPrimaryContainer = Color(0xFFFFD8C4),
    secondary = AudioIndigoDark,
    onSecondary = Color(0xFF0E1D26),
    secondaryContainer = Color(0xFF233845),
    onSecondaryContainer = Color(0xFFD5EBF5),
    tertiary = OfflineEmeraldDark,
    onTertiary = Color(0xFF112118),
    tertiaryContainer = Color(0xFF243B2E),
    onTertiaryContainer = Color(0xFFD4ECDC),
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
    outlineVariant = Color(0xFF332F2A),
)

private val LightColorScheme = lightColorScheme(
    primary = CrimsonPrimary,
    onPrimary = Color(0xFFFAF6EE),
    primaryContainer = CrimsonSoftContainerLight,
    onPrimaryContainer = Color(0xFF5C1E05),
    secondary = AudioIndigoLight,
    onSecondary = Color(0xFFFAF6EE),
    secondaryContainer = Color(0xFFDCE8F0),
    onSecondaryContainer = Color(0xFF17364A),
    tertiary = OfflineEmeraldLight,
    onTertiary = Color(0xFFFAF6EE),
    tertiaryContainer = Color(0xFFDCECE2),
    onTertiaryContainer = Color(0xFF1E3B2B),
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceMuted,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurfaceVariant,
    surfaceContainerHigh = Color(0xFFE0D5C5),
    outline = LightOutline,
    outlineVariant = Color(0xFFDED4C6),
)

private val CyberpunkColorScheme = darkColorScheme(
    primary = Color(0xFFD94A38),
    onPrimary = Color(0xFFFAF6EE),
    primaryContainer = Color(0xFF4A201B),
    onPrimaryContainer = Color(0xFFF7D5CE),
    secondary = Color(0xFF4F8EA6),
    onSecondary = Color(0xFF101F26),
    secondaryContainer = Color(0xFF1F3842),
    onSecondaryContainer = Color(0xFFD4EBF2),
    tertiary = Color(0xFFE0B136),
    onTertiary = Color(0xFF241B08),
    tertiaryContainer = Color(0xFF473712),
    onTertiaryContainer = Color(0xFFF7E8BD),
    background = Color(0xFF181514),
    onBackground = Color(0xFFEFE9DE),
    surface = Color(0xFF211C1B),
    onSurface = Color(0xFFEFE9DE),
    surfaceVariant = Color(0xFF2E2826),
    onSurfaceVariant = Color(0xFFB5ABA2),
    surfaceContainerLow = Color(0xFF211C1B),
    surfaceContainer = Color(0xFF2E2826),
    surfaceContainerHigh = Color(0xFF3A3230),
    outline = Color(0xFF4A413E),
)

private val AuroraColorScheme = darkColorScheme(
    primary = Color(0xFF4C9E95),
    onPrimary = Color(0xFF0D211F),
    primaryContainer = Color(0xFF1E3B38),
    onPrimaryContainer = Color(0xFFCDEBE7),
    secondary = Color(0xFF8C7A6B),
    onSecondary = Color(0xFFFAF6EE),
    secondaryContainer = Color(0xFF362F2A),
    onSecondaryContainer = Color(0xFFE6DED6),
    tertiary = Color(0xFFD49E48),
    onTertiary = Color(0xFF261C0A),
    tertiaryContainer = Color(0xFF453418),
    onTertiaryContainer = Color(0xFFF5E3C4),
    background = Color(0xFF141A19),
    onBackground = Color(0xFFEBF0EE),
    surface = Color(0xFF1A2221),
    onSurface = Color(0xFFEBF0EE),
    surfaceVariant = Color(0xFF25302E),
    onSurfaceVariant = Color(0xFFA2B5B2),
    surfaceContainerLow = Color(0xFF1A2221),
    surfaceContainer = Color(0xFF25302E),
    surfaceContainerHigh = Color(0xFF303E3B),
    outline = Color(0xFF3E4F4C),
)

private val NeonRetroColorScheme = darkColorScheme(
    primary = Color(0xFFD9643A),
    onPrimary = Color(0xFF1F110B),
    primaryContainer = Color(0xFF4A2518),
    onPrimaryContainer = Color(0xFFF5D8CC),
    secondary = Color(0xFF5C8FA8),
    onSecondary = Color(0xFF0E1D24),
    secondaryContainer = Color(0xFF213640),
    onSecondaryContainer = Color(0xFFD2E6F0),
    tertiary = Color(0xFFE0BE5A),
    onTertiary = Color(0xFF261E0A),
    tertiaryContainer = Color(0xFF473B1A),
    onTertiaryContainer = Color(0xFFF7ECCB),
    background = Color(0xFF15191E),
    onBackground = Color(0xFFEDEAE3),
    surface = Color(0xFF1D2229),
    onSurface = Color(0xFFEDEAE3),
    surfaceVariant = Color(0xFF293038),
    onSurfaceVariant = Color(0xFFA6B0BA),
    surfaceContainerLow = Color(0xFF1D2229),
    surfaceContainer = Color(0xFF293038),
    surfaceContainerHigh = Color(0xFF343D47),
    outline = Color(0xFF444F5C),
)

private val CosmicNebulaColorScheme = darkColorScheme(
    primary = Color(0xFFB56E82),
    onPrimary = Color(0xFF241217),
    primaryContainer = Color(0xFF42262E),
    onPrimaryContainer = Color(0xFFF0D5DC),
    secondary = Color(0xFF6B8E9B),
    onSecondary = Color(0xFF121D21),
    secondaryContainer = Color(0xFF26353B),
    onSecondaryContainer = Color(0xFFD6E6EC),
    tertiary = Color(0xFFD6A44C),
    onTertiary = Color(0xFF261C0A),
    tertiaryContainer = Color(0xFF453418),
    onTertiaryContainer = Color(0xFFF5E5C6),
    background = Color(0xFF191418),
    onBackground = Color(0xFFEFE8EC),
    surface = Color(0xFF221C21),
    onSurface = Color(0xFFEFE8EC),
    surfaceVariant = Color(0xFF2E262D),
    onSurfaceVariant = Color(0xFFB5A7B2),
    surfaceContainerLow = Color(0xFF221C21),
    surfaceContainer = Color(0xFF2E262D),
    surfaceContainerHigh = Color(0xFF3A3039),
    outline = Color(0xFF4D404B),
)

private val TropicalCoralColorScheme = darkColorScheme(
    primary = Color(0xFFDE705A),
    onPrimary = Color(0xFF24110D),
    primaryContainer = Color(0xFF47251E),
    onPrimaryContainer = Color(0xFFF7D8D2),
    secondary = Color(0xFF529E99),
    onSecondary = Color(0xFF0E2120),
    secondaryContainer = Color(0xFF1F3B39),
    onSecondaryContainer = Color(0xFFCDEBE9),
    tertiary = Color(0xFFE0C15C),
    onTertiary = Color(0xFF26200B),
    tertiaryContainer = Color(0xFF473D1B),
    onTertiaryContainer = Color(0xFFF7EECC),
    background = Color(0xFF151C1C),
    onBackground = Color(0xFFEDEBE4),
    surface = Color(0xFF1B2323),
    onSurface = Color(0xFFEDEBE4),
    surfaceVariant = Color(0xFF273232),
    onSurfaceVariant = Color(0xFFA6B5B4),
    surfaceContainerLow = Color(0xFF1B2323),
    surfaceContainer = Color(0xFF273232),
    surfaceContainerHigh = Color(0xFF324040),
    outline = Color(0xFF425252),
)

private val EmeraldColorScheme = darkColorScheme(
    primary = Color(0xFFCFA538),
    onPrimary = Color(0xFF241B08),
    primaryContainer = Color(0xFF453612),
    onPrimaryContainer = Color(0xFFF5E6C0),
    secondary = Color(0xFF5E8C68),
    onSecondary = Color(0xFF101F13),
    secondaryContainer = Color(0xFF223626),
    onSecondaryContainer = Color(0xFFD2E8D6),
    tertiary = Color(0xFF7096A8),
    onTertiary = Color(0xFF121D21),
    background = Color(0xFF161A16),
    onBackground = Color(0xFFECEFE6),
    surface = Color(0xFF1C211C),
    onSurface = Color(0xFFECEFE6),
    surfaceVariant = Color(0xFF282F28),
    onSurfaceVariant = Color(0xFFA8B3A8),
    surfaceContainerLow = Color(0xFF1C211C),
    surfaceContainer = Color(0xFF282F28),
    surfaceContainerHigh = Color(0xFF333D33),
    outline = Color(0xFF434F43),
)

private val RainforestColorScheme = darkColorScheme(
    primary = Color(0xFF8FA648),
    onPrimary = Color(0xFF1C210C),
    primaryContainer = Color(0xFF323B18),
    onPrimaryContainer = Color(0xFFE3EBC7),
    secondary = Color(0xFF5E948C),
    onSecondary = Color(0xFF101F1D),
    secondaryContainer = Color(0xFF213633),
    onSecondaryContainer = Color(0xFFD0E8E4),
    tertiary = Color(0xFFD47B48),
    onTertiary = Color(0xFF24140B),
    tertiaryContainer = Color(0xFF452817),
    onTertiaryContainer = Color(0xFFF5DACA),
    background = Color(0xFF161A14),
    onBackground = Color(0xFFECEEE6),
    surface = Color(0xFF1C2119),
    onSurface = Color(0xFFECEEE6),
    surfaceVariant = Color(0xFF272E23),
    onSurfaceVariant = Color(0xFFABB3A2),
    surfaceContainerLow = Color(0xFF1C2119),
    surfaceContainer = Color(0xFF272E23),
    surfaceContainerHigh = Color(0xFF323B2D),
    outline = Color(0xFF424D3C),
)

private val SunsetColorScheme = darkColorScheme(
    primary = Color(0xFFE68A2E),
    onPrimary = Color(0xFF241505),
    primaryContainer = Color(0xFF472C10),
    onPrimaryContainer = Color(0xFFF7DEC2),
    secondary = Color(0xFFB85432),
    onSecondary = Color(0xFFFAF6EE),
    secondaryContainer = Color(0xFF421E12),
    onSecondaryContainer = Color(0xFFF0D2C7),
    tertiary = Color(0xFFE5C15C),
    onTertiary = Color(0xFF261F0B),
    background = Color(0xFF17130E),
    onBackground = Color(0xFFF2ECE1),
    surface = Color(0xFF1F1912),
    onSurface = Color(0xFFF2ECE1),
    surfaceVariant = Color(0xFF2E251B),
    onSurfaceVariant = Color(0xFFB8AA98),
    surfaceContainerLow = Color(0xFF1F1912),
    surfaceContainer = Color(0xFF2E251B),
    surfaceContainerHigh = Color(0xFF3B3023),
    outline = Color(0xFF4D3F2E),
)

private val VolcanicGoldColorScheme = darkColorScheme(
    primary = Color(0xFFD4883C),
    onPrimary = Color(0xFF241608),
    primaryContainer = Color(0xFF452C14),
    onPrimaryContainer = Color(0xFFF5DEC7),
    secondary = Color(0xFFA84C32),
    onSecondary = Color(0xFFFAF6EE),
    secondaryContainer = Color(0xFF401D13),
    onSecondaryContainer = Color(0xFFEDD1C9),
    tertiary = Color(0xFFD9A66C),
    onTertiary = Color(0xFF241B10),
    background = Color(0xFF19120F),
    onBackground = Color(0xFFF0E8E2),
    surface = Color(0xFF211814),
    onSurface = Color(0xFFF0E8E2),
    surfaceVariant = Color(0xFF30231D),
    onSurfaceVariant = Color(0xFFB8A69C),
    surfaceContainerLow = Color(0xFF211814),
    surfaceContainer = Color(0xFF30231D),
    surfaceContainerHigh = Color(0xFF3D2D25),
    outline = Color(0xFF4F3B31),
)

private val MidnightColorScheme = darkColorScheme(
    primary = Color(0xFF6B8FB8),
    onPrimary = Color(0xFF101924),
    primaryContainer = Color(0xFF223040),
    onPrimaryContainer = Color(0xFFD2E2F2),
    secondary = Color(0xFFD97240),
    onSecondary = Color(0xFF1F110A),
    secondaryContainer = Color(0xFF452516),
    onSecondaryContainer = Color(0xFFF5D8C9),
    tertiary = Color(0xFF78A382),
    onTertiary = Color(0xFF112115),
    background = Color(0xFF14171C),
    onBackground = Color(0xFFEBECE8),
    surface = Color(0xFF1A1E24),
    onSurface = Color(0xFFEBECE8),
    surfaceVariant = Color(0xFF252B33),
    onSurfaceVariant = Color(0xFFA3ACB8),
    surfaceContainerLow = Color(0xFF1A1E24),
    surfaceContainer = Color(0xFF252B33),
    surfaceContainerHigh = Color(0xFF303842),
    outline = Color(0xFF404A57),
)

private val CandyPopColorScheme = lightColorScheme(
    primary = Color(0xFFC94B38),
    onPrimary = Color(0xFFFAF6EE),
    primaryContainer = Color(0xFFF5DBD6),
    onPrimaryContainer = Color(0xFF521A11),
    secondary = Color(0xFF3E7094),
    onSecondary = Color(0xFFFAF6EE),
    secondaryContainer = Color(0xFFD9E6F0),
    onSecondaryContainer = Color(0xFF173145),
    tertiary = Color(0xFFD49D1E),
    onTertiary = Color(0xFFFAF6EE),
    tertiaryContainer = Color(0xFFF5E9C4),
    onTertiaryContainer = Color(0xFF4F3806),
    background = Color(0xFFF6F1E6),
    onBackground = Color(0xFF24201C),
    surface = Color(0xFFFDFBF5),
    onSurface = Color(0xFF24201C),
    surfaceVariant = Color(0xFFEAE2D3),
    onSurfaceVariant = Color(0xFF665D50),
    surfaceContainerLow = Color(0xFFF6F1E6),
    surfaceContainer = Color(0xFFEAE2D3),
    surfaceContainerHigh = Color(0xFFE0D6C5),
    outline = Color(0xFFCEC3B0),
)

private val LagoonBreezeColorScheme = lightColorScheme(
    primary = Color(0xFF3A7D72),
    onPrimary = Color(0xFFFAF6EE),
    primaryContainer = Color(0xFFD4E8E4),
    onPrimaryContainer = Color(0xFF163833),
    secondary = Color(0xFF3B6485),
    onSecondary = Color(0xFFFAF6EE),
    secondaryContainer = Color(0xFFD6E3ED),
    onSecondaryContainer = Color(0xFF162C3D),
    tertiary = Color(0xFFC96E2E),
    onTertiary = Color(0xFFFAF6EE),
    tertiaryContainer = Color(0xFFF2DFD0),
    onTertiaryContainer = Color(0xFF4F280D),
    background = Color(0xFFECF2EE),
    onBackground = Color(0xFF1C2421),
    surface = Color(0xFFF8FBF9),
    onSurface = Color(0xFF1C2421),
    surfaceVariant = Color(0xFFDEE8E2),
    onSurfaceVariant = Color(0xFF52665E),
    surfaceContainerLow = Color(0xFFECF2EE),
    surfaceContainer = Color(0xFFDEE8E2),
    surfaceContainerHigh = Color(0xFFD2DDD7),
    outline = Color(0xFFBAC9C1),
)

private val CitrusSplashColorScheme = lightColorScheme(
    primary = Color(0xFFC95A1E),
    onPrimary = Color(0xFFFAF6EE),
    primaryContainer = Color(0xFFF5DFCE),
    onPrimaryContainer = Color(0xFF522208),
    secondary = Color(0xFF477350),
    onSecondary = Color(0xFFFAF6EE),
    secondaryContainer = Color(0xFFD9E8DC),
    onSecondaryContainer = Color(0xFF1B3620),
    tertiary = Color(0xFF6A5C7D),
    onTertiary = Color(0xFFFAF6EE),
    tertiaryContainer = Color(0xFFE3DEE8),
    onTertiaryContainer = Color(0xFF2D2538),
    background = Color(0xFFF5ECD9),
    onBackground = Color(0xFF261F17),
    surface = Color(0xFFFDF8ED),
    onSurface = Color(0xFF261F17),
    surfaceVariant = Color(0xFFEBE0C7),
    onSurfaceVariant = Color(0xFF6B5D47),
    surfaceContainerLow = Color(0xFFF5ECD9),
    surfaceContainer = Color(0xFFEBE0C7),
    surfaceContainerHigh = Color(0xFFE0D3B8),
    outline = Color(0xFFCEC0A4),
)

private val CherryBlossomColorScheme = lightColorScheme(
    primary = Color(0xFFBF4D58),
    onPrimary = Color(0xFFFAF6EE),
    primaryContainer = Color(0xFFF2D8DB),
    onPrimaryContainer = Color(0xFF4F1A20),
    secondary = Color(0xFF48786A),
    onSecondary = Color(0xFFFAF6EE),
    secondaryContainer = Color(0xFFD6E6E1),
    onSecondaryContainer = Color(0xFF1B3830),
    tertiary = Color(0xFF7A6A8C),
    onTertiary = Color(0xFFFAF6EE),
    tertiaryContainer = Color(0xFFE4DFE8),
    onTertiaryContainer = Color(0xFF31283B),
    background = Color(0xFFF5ECEA),
    onBackground = Color(0xFF261E1D),
    surface = Color(0xFFFCF7F5),
    onSurface = Color(0xFF261E1D),
    surfaceVariant = Color(0xFFEBE0DD),
    onSurfaceVariant = Color(0xFF695854),
    surfaceContainerLow = Color(0xFFF5ECEA),
    surfaceContainer = Color(0xFFEBE0DD),
    surfaceContainerHigh = Color(0xFFDFD2CF),
    outline = Color(0xFFCCC0BD),
)

private val ArcticPrismColorScheme = lightColorScheme(
    primary = Color(0xFF384C63),
    onPrimary = Color(0xFFFAF6EE),
    primaryContainer = Color(0xFFD8E0E8),
    onPrimaryContainer = Color(0xFF172330),
    secondary = Color(0xFFC45529),
    onSecondary = Color(0xFFFAF6EE),
    secondaryContainer = Color(0xFFF2DDD4),
    onSecondaryContainer = Color(0xFF4F1F0D),
    tertiary = Color(0xFF567A62),
    onTertiary = Color(0xFFFAF6EE),
    tertiaryContainer = Color(0xFFD9E6DD),
    onTertiaryContainer = Color(0xFF203628),
    background = Color(0xFFEFEDE8),
    onBackground = Color(0xFF1F1E1C),
    surface = Color(0xFFFAF8F5),
    onSurface = Color(0xFF1F1E1C),
    surfaceVariant = Color(0xFFE3E0D8),
    onSurfaceVariant = Color(0xFF5E5B53),
    surfaceContainerLow = Color(0xFFEFEDE8),
    surfaceContainer = Color(0xFFE3E0D8),
    surfaceContainerHigh = Color(0xFFD6D2C9),
    outline = Color(0xFFC4BFB5),
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(22.dp),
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
