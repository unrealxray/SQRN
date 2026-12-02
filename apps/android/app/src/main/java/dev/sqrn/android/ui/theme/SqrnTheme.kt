package dev.sqrn.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sqrn.android.data.model.AppUsageRow
import dev.sqrn.android.data.model.CategoryModel
import dev.sqrn.android.data.model.DonutSlice
import dev.sqrn.android.data.model.ThemePreference

@Immutable
data class SqrnPalette(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val surface3: Color,
    val line: Color,
    val lineStrong: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val brand: Color,
    val ok: Color,
    val warn: Color,
    val danger: Color,
    val isDark: Boolean,
)

/** Smoked Obsidian Jewel Dark palette. */
val DarkSqrnPalette = SqrnPalette(
    bg = Color(0xFF0C0D11),
    surface = Color(0xFF13151B),
    surface2 = Color(0xFF1A1C24),
    surface3 = Color(0xFF222530),
    line = Color(0x14FFFFFF),
    lineStrong = Color(0x28FFFFFF),
    ink = Color(0xFFF1F2F6),
    ink2 = Color(0xFFA0A5B5),
    ink3 = Color(0xFF6C7285),
    brand = Color(0xFF8B85FF),
    ok = Color(0xFF34D399),
    warn = Color(0xFFF5B041),
    danger = Color(0xFFF46A85),
    isDark = true,
)

/** Calibrated Light WCAG AA+ palette. */
val LightSqrnPalette = SqrnPalette(
    bg = Color(0xFFF5F5F7),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFF1F2F5),
    surface3 = Color(0xFFE6E8EE),
    line = Color(0x1414161D),
    lineStrong = Color(0x2814161D),
    ink = Color(0xFF14161D),
    ink2 = Color(0xFF52586A),
    ink3 = Color(0xFF687086),
    brand = Color(0xFF5B54E8),
    ok = Color(0xFF059669),
    warn = Color(0xFFD97706),
    danger = Color(0xFFE11D48),
    isDark = false,
)

val LocalSqrnColors = staticCompositionLocalOf { DarkSqrnPalette }

private val SqrnDarkColorScheme = darkColorScheme(
    primary = DarkSqrnPalette.brand,
    onPrimary = Color(0xFF0C0D11),
    primaryContainer = Color(0xFF282648),
    onPrimaryContainer = Color(0xFFE7E5FF),
    secondary = DarkSqrnPalette.ok,
    onSecondary = Color(0xFF062117),
    secondaryContainer = Color(0xFF1A2A27),
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = DarkSqrnPalette.warn,
    onTertiary = Color(0xFF241604),
    background = DarkSqrnPalette.bg,
    onBackground = DarkSqrnPalette.ink,
    surface = DarkSqrnPalette.surface,
    onSurface = DarkSqrnPalette.ink,
    surfaceVariant = DarkSqrnPalette.surface2,
    onSurfaceVariant = DarkSqrnPalette.ink2,
    surfaceContainerLowest = DarkSqrnPalette.bg,
    surfaceContainerLow = DarkSqrnPalette.surface,
    surfaceContainer = DarkSqrnPalette.surface2,
    surfaceContainerHigh = DarkSqrnPalette.surface3,
    surfaceContainerHighest = Color(0xFF2A2E3C),
    outline = DarkSqrnPalette.lineStrong,
    outlineVariant = DarkSqrnPalette.line,
    error = DarkSqrnPalette.danger,
    onError = Color(0xFF25060D),
    errorContainer = Color(0xFF3A1620),
    onErrorContainer = Color(0xFFFFD9E1),
)

private val SqrnLightColorScheme = lightColorScheme(
    primary = LightSqrnPalette.brand,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE7E6FF),
    onPrimaryContainer = Color(0xFF231D7A),
    secondary = LightSqrnPalette.ok,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD1FAE5),
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = LightSqrnPalette.warn,
    onTertiary = Color(0xFFFFFFFF),
    background = LightSqrnPalette.bg,
    onBackground = LightSqrnPalette.ink,
    surface = LightSqrnPalette.surface,
    onSurface = LightSqrnPalette.ink,
    surfaceVariant = LightSqrnPalette.surface2,
    onSurfaceVariant = LightSqrnPalette.ink2,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = LightSqrnPalette.surface,
    surfaceContainer = LightSqrnPalette.surface2,
    surfaceContainerHigh = LightSqrnPalette.surface3,
    surfaceContainerHighest = Color(0xFFDCE0E8),
    outline = LightSqrnPalette.lineStrong,
    outlineVariant = LightSqrnPalette.line,
    error = LightSqrnPalette.danger,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE4EA),
    onErrorContainer = Color(0xFF881337),
)

private val SqrnTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

private val SqrnShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun SqrnTheme(
    themePreference: ThemePreference,
    content: @Composable () -> Unit,
) {
    val useDark = when (themePreference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }
    val palette = if (useDark) DarkSqrnPalette else LightSqrnPalette
    val colorScheme = if (useDark) SqrnDarkColorScheme else SqrnLightColorScheme

    CompositionLocalProvider(LocalSqrnColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SqrnTypography,
            shapes = SqrnShapes,
            content = content,
        )
    }
}

/**
 * Parses a hex color string (#RRGGBB, #AARRGGBB, or #RGB) without throwing.
 */
fun parseHexColor(hex: String, fallback: Color = Color(0xFF5E8BFF)): Color {
    val cleaned = hex.trim().removePrefix("#")
    if (cleaned.isEmpty()) return fallback
    val normalized = when (cleaned.length) {
        3 -> buildString(8) {
            append("FF")
            for (ch in cleaned) {
                append(ch)
                append(ch)
            }
        }
        6 -> "FF$cleaned"
        8 -> cleaned
        else -> return fallback
    }
    val argb = normalized.toLongOrNull(16) ?: return fallback
    return Color(argb)
}

fun DonutSlice.resolveColor(isDark: Boolean): Color =
    parseHexColor(if (isDark) colorDark else colorLight)

fun CategoryModel.resolveColor(isDark: Boolean): Color =
    parseHexColor(if (isDark) colorDark else colorLight)

fun AppUsageRow.resolveColor(isDark: Boolean): Color {
    val custom = customColor?.takeIf { it.isNotBlank() }
    return parseHexColor(custom ?: if (isDark) colorDark else colorLight)
}
