package dev.dsprobe.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Tabular monospace for live readouts, counters, and hex bytes so values never jitter. */
val NumberStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 13.sp,
    fontFeatureSettings = "tnum",
)

/** Compact monospace for hardware offsets, bit labels, and API tags. */
val CodeChipStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 11.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
)

/** Semantic bench colours outside standard M3 roles (verified >= 4.5:1 on dark bench cards). */
object BenchColors {
    val Success = Color(0xFF4ADE80)
    val OnSuccess = Color(0xFF042913)
    val SuccessContainer = Color(0xFF0C3B22)
    val OnSuccessContainer = Color(0xFFBBF7D0)
    val BitOff = Color(0xFF151C28)
    val BitMasked = Color(0xFF0E121A)
}

private val DARK_SCHEME = darkColorScheme(
    primary = Color(0xFF4CE0FF),
    onPrimary = Color(0xFF002630),
    primaryContainer = Color(0xFF004657),
    onPrimaryContainer = Color(0xFFC7F4FF),
    secondary = Color(0xFF94A8C0),
    onSecondary = Color(0xFF0B1C2A),
    secondaryContainer = Color(0xFF243042),
    onSecondaryContainer = Color(0xFFDCE7F5),
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF331F00),
    tertiaryContainer = Color(0xFF473000),
    onTertiaryContainer = Color(0xFFFDE68A),
    error = Color(0xFFFB7185),
    onError = Color(0xFF3D000D),
    errorContainer = Color(0xFF581322),
    onErrorContainer = Color(0xFFFFE4E6),
    background = Color(0xFF0B0E14),
    onBackground = Color(0xFFEDF2F7),
    surface = Color(0xFF0B0E14),
    onSurface = Color(0xFFEDF2F7),
    surfaceVariant = Color(0xFF1A2230),
    onSurfaceVariant = Color(0xFFA0AEC0),
    outline = Color(0xFF6E8099),
    outlineVariant = Color(0xFF2B3648),
    surfaceContainerLowest = Color(0xFF080A0F),
    surfaceContainerLow = Color(0xFF10151E),
    surfaceContainer = Color(0xFF131822),
    surfaceContainerHigh = Color(0xFF1A2230),
    surfaceContainerHighest = Color(0xFF242E40),
)

private val BENCH_SHAPES = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

private val BENCH_TYPOGRAPHY = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    ),
)

@Composable
fun DsProbeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DARK_SCHEME,
        shapes = BENCH_SHAPES,
        typography = BENCH_TYPOGRAPHY,
        content = content,
    )
}
