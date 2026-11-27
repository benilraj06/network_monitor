package com.netsentinel.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netsentinel.app.data.ThemeMode

/** Semantic colors that Material's scheme doesn't cover. */
@Immutable
data class NsColors(
    val download: Color,
    val upload: Color,
    val allowed: Color,
    val blocked: Color,
    val warning: Color,
    val wifi: Color,
    val mobile: Color,
    val chartGrid: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val heroOffStart: Color,
    val heroOffEnd: Color,
)

private val DarkNs = NsColors(
    download = Color(0xFF2DD4BF), upload = Color(0xFFA78BFA), allowed = Color(0xFF34D399), blocked = Color(0xFFF87171),
    warning = Color(0xFFFBBF24), wifi = Color(0xFF38BDF8), mobile = Color(0xFFF472B6), chartGrid = Color(0x1FFFFFFF),
    heroStart = Color(0xFF0F766E), heroEnd = Color(0xFF4338CA), heroOffStart = Color(0xFF334155), heroOffEnd = Color(0xFF1E293B),
)

private val LightNs = NsColors(
    download = Color(0xFF0D9488), upload = Color(0xFF7C3AED), allowed = Color(0xFF059669), blocked = Color(0xFFDC2626),
    warning = Color(0xFFD97706), wifi = Color(0xFF0284C7), mobile = Color(0xFFDB2777), chartGrid = Color(0x14000000),
    heroStart = Color(0xFF14B8A6), heroEnd = Color(0xFF6366F1), heroOffStart = Color(0xFF94A3B8), heroOffEnd = Color(0xFF64748B),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF2DD4BF), onPrimary = Color(0xFF04201C), primaryContainer = Color(0xFF0F3D3A), onPrimaryContainer = Color(0xFF99F6E4),
    secondary = Color(0xFFA78BFA), onSecondary = Color(0xFF1E1240), secondaryContainer = Color(0xFF2E2557), onSecondaryContainer = Color(0xFFDDD6FE),
    tertiary = Color(0xFFFBBF24), onTertiary = Color(0xFF2B1D00),
    error = Color(0xFFF87171), onError = Color(0xFF3B0A0A), errorContainer = Color(0xFF4C1D1D), onErrorContainer = Color(0xFFFECACA),
    background = Color(0xFF0B1220), onBackground = Color(0xFFE6EDF7),
    surface = Color(0xFF0B1220), onSurface = Color(0xFFE6EDF7), surfaceVariant = Color(0xFF1A2438), onSurfaceVariant = Color(0xFF8A97AD),
    surfaceContainerLowest = Color(0xFF080E19), surfaceContainerLow = Color(0xFF0F1726), surfaceContainer = Color(0xFF131C2E),
    surfaceContainerHigh = Color(0xFF1A2438), surfaceContainerHighest = Color(0xFF222D44),
    outline = Color(0xFF34405A), outlineVariant = Color(0xFF222D44), inverseSurface = Color(0xFFE6EDF7), inverseOnSurface = Color(0xFF0B1220),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF0D9488), onPrimary = Color.White, primaryContainer = Color(0xFFCCFBF1), onPrimaryContainer = Color(0xFF053B36),
    secondary = Color(0xFF7C3AED), onSecondary = Color.White, secondaryContainer = Color(0xFFEDE9FE), onSecondaryContainer = Color(0xFF2E1065),
    tertiary = Color(0xFFD97706), onTertiary = Color.White,
    error = Color(0xFFDC2626), onError = Color.White, errorContainer = Color(0xFFFEE2E2), onErrorContainer = Color(0xFF7F1D1D),
    background = Color(0xFFF4F7FB), onBackground = Color(0xFF0B1220),
    surface = Color(0xFFF4F7FB), onSurface = Color(0xFF0B1220), surfaceVariant = Color(0xFFE8EDF5), onSurfaceVariant = Color(0xFF5B667A),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF9FBFD), surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFEEF2F8), surfaceContainerHighest = Color(0xFFE5EAF2),
    outline = Color(0xFFC5CEDC), outlineVariant = Color(0xFFE2E8F0),
)

val LocalNs = staticCompositionLocalOf { DarkNs }

private val AppTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

val NumberStyle = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp, letterSpacing = (-0.5).sp)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun NetSentinelTheme(mode: ThemeMode, dynamic: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val ctx = LocalContext.current
    val scheme: ColorScheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkScheme
        else -> LightScheme
    }
    val ns = if (dark) DarkNs else LightNs
    val nsAdjusted = if (dynamic && Build.VERSION.SDK_INT >= 31) ns.copy(download = scheme.primary, upload = scheme.secondary) else ns
    CompositionLocalProvider(LocalNs provides nsAdjusted) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
    }
}
