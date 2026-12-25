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
@Composable
fun FocusTraceTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val colors = when (mode) {
        ThemeMode.SYSTEM -> if (isSystemInDarkTheme()) DarkColors else LightColors
        ThemeMode.LIGHT -> LightColors
        ThemeMode.DARK -> DarkColors
        ThemeMode.WARM_JOURNAL -> WarmJournalColors
        ThemeMode.SOFT_BLUE -> SoftBlueColors
    }
    CompositionLocalProvider(LocalWarmJournal provides (mode == ThemeMode.WARM_JOURNAL),
        LocalSoftBlue provides (mode == ThemeMode.SOFT_BLUE)) {
        MaterialTheme(colorScheme = colors, typography = FocusTypography,
            shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp)),
            content = content)
    }
}
