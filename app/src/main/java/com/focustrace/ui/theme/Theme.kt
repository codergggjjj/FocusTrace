package com.focustrace.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focustrace.data.datastore.ThemeMode

private val LightColors = lightColorScheme(
    primary = Color(0xFFD6336C), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE9F0), onPrimaryContainer = Color(0xFF641F39),
    secondary = Color(0xFF087DA4), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDF3FC), onSecondaryContainer = Color(0xFF075571),
    tertiary = Color(0xFF7854AA), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEFE6FB), onTertiaryContainer = Color(0xFF523476),
    background = Color(0xFFF7F7F9), onBackground = Color(0xFF242632),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF242632),
    surfaceVariant = Color(0xFFEEF0F6), onSurfaceVariant = Color(0xFF656B7B),
    surfaceTint = Color(0xFFFFFFFF),
    outline = Color(0xFF858C9D), outlineVariant = Color(0xFFE7EAF2),
    error = Color(0xFFBA1A1A), onError = Color.White
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFADCB), onPrimary = Color(0xFF650C32),
    primaryContainer = Color(0xFF572138), onPrimaryContainer = Color(0xFFFFD9E7),
    secondary = Color(0xFF89D4F3), onSecondary = Color(0xFF003548),
    secondaryContainer = Color(0xFF143E50), onSecondaryContainer = Color(0xFFC4EDFF),
    tertiary = Color(0xFFD6BBFF), onTertiary = Color(0xFF402066),
    tertiaryContainer = Color(0xFF493361), onTertiaryContainer = Color(0xFFECDDFF),
    background = Color(0xFF15171E), onBackground = Color(0xFFE8EAF3),
    surface = Color(0xFF20232D), onSurface = Color(0xFFE8EAF3),
    surfaceVariant = Color(0xFF2B303D), onSurfaceVariant = Color(0xFFB9C0D1),
    surfaceTint = Color(0xFF20232D),
    outline = Color(0xFF8D96A9), outlineVariant = Color(0xFF3B4354)
)
private val WarmJournalColors = lightColorScheme(
    primary = Color(0xFF24583F), onPrimary = Color.White,
    primaryContainer = Color(0xFFDDF0E5), onPrimaryContainer = Color(0xFF183D2D),
    secondary = Color(0xFFA65305), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEBCB), onSecondaryContainer = Color(0xFF713600),
    tertiary = Color(0xFF3A765C), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE4F0E7), onTertiaryContainer = Color(0xFF234F3D),
    background = Color(0xFFFAF7F0), onBackground = Color(0xFF242821),
    surface = Color(0xFFFFFDFA), onSurface = Color(0xFF242821),
    surfaceVariant = Color(0xFFF1ECE2), onSurfaceVariant = Color(0xFF68645C),
    surfaceTint = Color(0xFF24583F),
    surfaceBright = Color(0xFFFFFDFA), surfaceDim = Color(0xFFE6DED0),
    surfaceContainerLowest = Color(0xFFFFFEFC), surfaceContainerLow = Color(0xFFF9F6EF),
    surfaceContainer = Color(0xFFF5F0E7), surfaceContainerHigh = Color(0xFFF0EBE0),
    surfaceContainerHighest = Color(0xFFEAE4D8),
    outline = Color(0xFF82796D), outlineVariant = Color(0xFFE5DDD1),
    inverseSurface = Color(0xFF2E342D), inverseOnSurface = Color(0xFFF8F4EA),
    inversePrimary = Color(0xFFB6DECA),
    error = Color(0xFFBA1A1A), onError = Color.White
)

private val SoftBlueColors = lightColorScheme(
    primary = Color(0xFF2D6A94), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEEF9), onPrimaryContainer = Color(0xFF244963),
    secondary = Color(0xFF526D8D), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9F1FA), onSecondaryContainer = Color(0xFF2E4B6D),
    tertiary = Color(0xFF68719A), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEBECF9), onTertiaryContainer = Color(0xFF414973),
    background = Color(0xFFF9FBFD), onBackground = Color(0xFF263747),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF263747),
    surfaceVariant = Color(0xFFE7EEF8), onSurfaceVariant = Color(0xFF536476),
    surfaceTint = Color(0xFF2D6A94),
    surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFDEE7F1),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF6F9FC),
    surfaceContainer = Color(0xFFEDF3FA), surfaceContainerHigh = Color(0xFFE6EEF6),
    surfaceContainerHighest = Color(0xFFDDE7F1),
    outline = Color(0xFF73859A), outlineVariant = Color(0xFFDCE5EF),
    inverseSurface = Color(0xFF2A3B4D), inverseOnSurface = Color(0xFFF0F5FA),
    inversePrimary = Color(0xFFA6D3F1), error = Color(0xFFBA1A1A), onError = Color.White
)

private val InkMinimalColors = lightColorScheme(
    primary = Color(0xFF303B43), onPrimary = Color.White,
    primaryContainer = Color(0xFFE5E8E9), onPrimaryContainer = Color(0xFF202B32),
    secondary = Color(0xFF52666C), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2EBEB), onSecondaryContainer = Color(0xFF293E43),
    tertiary = Color(0xFF665B55), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF0E9E3), onTertiaryContainer = Color(0xFF463A34),
    background = Color(0xFFF5F5F2), onBackground = Color(0xFF242A2D),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF242A2D),
    surfaceVariant = Color(0xFFEBEDEB), onSurfaceVariant = Color(0xFF566064),
    surfaceTint = Color(0xFF303B43), surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F7F4), surfaceContainer = Color(0xFFF0F1EE),
    surfaceContainerHigh = Color(0xFFE7E9E5), surfaceContainerHighest = Color(0xFFDFE1DC),
    outline = Color(0xFF7B8484), outlineVariant = Color(0xFFD9DDD9),
    error = Color(0xFFBA1A1A), onError = Color.White
)

private val ApricotDawnColors = lightColorScheme(
    primary = Color(0xFFA64E38), onPrimary = Color.White,
    primaryContainer = Color(0xFFF9DED1), onPrimaryContainer = Color(0xFF733321),
    secondary = Color(0xFF815C48), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFAE8D4), onSecondaryContainer = Color(0xFF5C3D2F),
    tertiary = Color(0xFF6D688E), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFECE8FC), onTertiaryContainer = Color(0xFF484363),
    background = Color(0xFFFFF8F1), onBackground = Color(0xFF3B302A),
    surface = Color(0xFFFFFDFC), onSurface = Color(0xFF3B302A),
    surfaceVariant = Color(0xFFF6EAE2), onSurfaceVariant = Color(0xFF6F5F55),
    surfaceTint = Color(0xFFA64E38), surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFAF5), surfaceContainer = Color(0xFFF9F0E8),
    surfaceContainerHigh = Color(0xFFF4E8DF), surfaceContainerHighest = Color(0xFFEFE0D4),
    outline = Color(0xFF968171), outlineVariant = Color(0xFFE9D9CD),
    error = Color(0xFFBA1A1A), onError = Color.White
)

private val DeepSeaColors = darkColorScheme(
    primary = Color(0xFF8DE3DB), onPrimary = Color(0xFF073538),
    primaryContainer = Color(0xFF16464B), onPrimaryContainer = Color(0xFFB7F0EB),
    secondary = Color(0xFFB0C6FC), onSecondary = Color(0xFF263B67),
    secondaryContainer = Color(0xFF304768), onSecondaryContainer = Color(0xFFD9E5FF),
    tertiary = Color(0xFFDABDDF), onTertiary = Color(0xFF472A4E),
    tertiaryContainer = Color(0xFF503956), onTertiaryContainer = Color(0xFFF0D9F3),
    background = Color(0xFF101B27), onBackground = Color(0xFFE2EDF4),
    surface = Color(0xFF182838), onSurface = Color(0xFFE2EDF4),
    surfaceVariant = Color(0xFF223747), onSurfaceVariant = Color(0xFFB9CBD6),
    surfaceTint = Color(0xFF8DE3DB), surfaceContainerLowest = Color(0xFF0E1822),
    surfaceContainerLow = Color(0xFF152332), surfaceContainer = Color(0xFF203347),
    surfaceContainerHigh = Color(0xFF283D52), surfaceContainerHighest = Color(0xFF314A60),
    outline = Color(0xFF8297A6), outlineVariant = Color(0xFF384F62),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val CeladonMistColors = lightColorScheme(
    primary = Color(0xFF34634F), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEDE0), onPrimaryContainer = Color(0xFF294D3C),
    secondary = Color(0xFF63794B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8EDDA), onSecondaryContainer = Color(0xFF3A4B2D),
    tertiary = Color(0xFF93613F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF5E5D6), onTertiaryContainer = Color(0xFF603A26),
    background = Color(0xFFF3F7F2), onBackground = Color(0xFF263C31),
    surface = Color(0xFFFEFFFC), onSurface = Color(0xFF263C31),
    surfaceVariant = Color(0xFFE6EEE3), onSurfaceVariant = Color(0xFF4D6254),
    surfaceTint = Color(0xFF34634F), surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F9F3), surfaceContainer = Color(0xFFE9F2E8),
    surfaceContainerHigh = Color(0xFFDFEBDE), surfaceContainerHighest = Color(0xFFD8E7D8),
    outline = Color(0xFF718379), outlineVariant = Color(0xFFD2E1D4),
    error = Color(0xFFBA1A1A), onError = Color.White
)

private val VioletDuskColors = darkColorScheme(
    primary = Color(0xFFD1C0FF), onPrimary = Color(0xFF302353),
    primaryContainer = Color(0xFF453567), onPrimaryContainer = Color(0xFFE9DEFF),
    secondary = Color(0xFFFFCB9F), onSecondary = Color(0xFF4B2D17),
    secondaryContainer = Color(0xFF594130), onSecondaryContainer = Color(0xFFFFE3CC),
    tertiary = Color(0xFFABD9CF), onTertiary = Color(0xFF163D36),
    tertiaryContainer = Color(0xFF27504A), onTertiaryContainer = Color(0xFFC9F5E9),
    background = Color(0xFF191622), onBackground = Color(0xFFEEE9F8),
    surface = Color(0xFF252030), onSurface = Color(0xFFEEE9F8),
    surfaceVariant = Color(0xFF393145), onSurfaceVariant = Color(0xFFCEC4E0),
    surfaceTint = Color(0xFFD1C0FF), surfaceContainerLowest = Color(0xFF15121D),
    surfaceContainerLow = Color(0xFF201B2B), surfaceContainer = Color(0xFF2D263A),
    surfaceContainerHigh = Color(0xFF3B314D), surfaceContainerHighest = Color(0xFF493D5B),
    outline = Color(0xFF9F93B2), outlineVariant = Color(0xFF514660),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

internal enum class TaskCardStyle { STANDARD, COMPACT, SOFT, NIGHT }

internal data class TraceLayout(
    val pagePadding: Dp = 16.dp,
    val taskGap: Dp = 10.dp,
    val sectionGap: Dp = 16.dp,
    val cardRadius: Dp = 18.dp,
    val actionRadius: Dp = 16.dp,
    val fabRadius: Dp = 16.dp,
    val sectionPadding: Dp = 16.dp,
    val cardStyle: TaskCardStyle = TaskCardStyle.STANDARD,
    val surfaceBorder: Boolean = false,
    val overviewTint: Boolean = false
)

internal fun traceLayout(mode: ThemeMode): TraceLayout = when (mode) {
    ThemeMode.INK_MINIMAL -> TraceLayout(pagePadding = 14.dp, taskGap = 6.dp, sectionGap = 12.dp,
        cardRadius = 10.dp, actionRadius = 8.dp, fabRadius = 10.dp, sectionPadding = 14.dp,
        cardStyle = TaskCardStyle.COMPACT, surfaceBorder = true)
    ThemeMode.APRICOT_DAWN -> TraceLayout(pagePadding = 18.dp, taskGap = 12.dp, sectionGap = 18.dp,
        cardRadius = 26.dp, actionRadius = 24.dp, fabRadius = 28.dp, sectionPadding = 18.dp,
        cardStyle = TaskCardStyle.SOFT)
    ThemeMode.DEEP_SEA -> TraceLayout(cardRadius = 14.dp, actionRadius = 12.dp, fabRadius = 12.dp,
        sectionGap = 14.dp, cardStyle = TaskCardStyle.NIGHT, surfaceBorder = true, overviewTint = true)
    ThemeMode.CELADON_MIST -> TraceLayout(pagePadding = 16.dp, taskGap = 8.dp, sectionGap = 12.dp,
        cardRadius = 20.dp, actionRadius = 20.dp, fabRadius = 20.dp, sectionPadding = 14.dp,
        cardStyle = TaskCardStyle.SOFT)
    ThemeMode.VIOLET_DUSK -> TraceLayout(pagePadding = 16.dp, sectionGap = 12.dp,
        cardRadius = 16.dp, actionRadius = 22.dp, fabRadius = 28.dp, sectionPadding = 16.dp,
        cardStyle = TaskCardStyle.NIGHT, overviewTint = true)
    else -> TraceLayout()
}

internal val LocalTraceLayout = staticCompositionLocalOf { TraceLayout() }
internal val LocalThemeMode = staticCompositionLocalOf { ThemeMode.SYSTEM }

internal val SoftBlueHeader = Color(0xFFD0E6F3)
internal val SoftBlueBackdrop = Brush.verticalGradient(
    0f to SoftBlueHeader, .32f to Color(0xFFF4F8FC), .67f to SoftBlueColors.background, 1f to SoftBlueColors.background
)
internal val LocalWarmJournal = staticCompositionLocalOf { false }
internal val LocalSoftBlue = staticCompositionLocalOf { false }

private val FocusTypography = Typography(
    displaySmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 40.sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)
)
internal fun themeColors(mode: ThemeMode, systemDark: Boolean): ColorScheme = when (mode) {
    ThemeMode.SYSTEM -> if (systemDark) DarkColors else LightColors
    ThemeMode.LIGHT -> LightColors
    ThemeMode.DARK -> DarkColors
    ThemeMode.WARM_JOURNAL -> WarmJournalColors
    ThemeMode.SOFT_BLUE -> SoftBlueColors
    ThemeMode.INK_MINIMAL -> InkMinimalColors
    ThemeMode.APRICOT_DAWN -> ApricotDawnColors
    ThemeMode.DEEP_SEA -> DeepSeaColors
    ThemeMode.CELADON_MIST -> CeladonMistColors
    ThemeMode.VIOLET_DUSK -> VioletDuskColors
}

@Composable
fun FocusTraceTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val colors = themeColors(mode, isSystemInDarkTheme())
    val layout = traceLayout(mode)
    val shapes = when (layout.cardStyle) {
        TaskCardStyle.COMPACT -> Shapes(small = RoundedCornerShape(6.dp), medium = RoundedCornerShape(10.dp),
            large = RoundedCornerShape(12.dp), extraLarge = RoundedCornerShape(16.dp))
        TaskCardStyle.SOFT -> Shapes(small = RoundedCornerShape(16.dp), medium = RoundedCornerShape(22.dp),
            large = RoundedCornerShape(26.dp), extraLarge = RoundedCornerShape(32.dp))
        TaskCardStyle.NIGHT -> Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp),
            large = RoundedCornerShape(14.dp), extraLarge = RoundedCornerShape(20.dp))
        TaskCardStyle.STANDARD -> Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp))
    }
    // Preserve base typography and system font scaling. The compact style varies spacing, not readability.
    CompositionLocalProvider(LocalWarmJournal provides (mode == ThemeMode.WARM_JOURNAL),
        LocalSoftBlue provides (mode == ThemeMode.SOFT_BLUE), LocalTraceLayout provides layout,
        LocalThemeMode provides mode) {
        MaterialTheme(colorScheme = colors, typography = FocusTypography, shapes = shapes, content = content)
    }
}
