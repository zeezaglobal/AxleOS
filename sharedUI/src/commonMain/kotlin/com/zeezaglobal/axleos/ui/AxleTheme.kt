package com.zeezaglobal.axleos.ui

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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The AxleOS customer app's design language, in the Tesla app's register:
 * dark-first but fully dual-mode, near-black / white backgrounds, white /
 * near-black text, muted grey secondary text, hairline dividers, no heavy
 * shadows, and Tesla red used sparingly for primary actions and alerts only.
 *
 * Both modes share the same typography, shapes, spacing and components — only
 * the color tokens adapt, following the system dark-mode setting. Every color
 * in the app comes from this theme; no screen hardcodes its own colors.
 */

/** Tesla red — primary actions and alerts only, never as a background. */
private val TeslaRed = Color(0xFFE82127)

private val AxleDarkColorScheme = darkColorScheme(
    primary = TeslaRed,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3D0F12),
    onPrimaryContainer = Color(0xFFFFB4AB),
    background = Color(0xFF000000),
    onBackground = Color.White,
    surface = Color(0xFF171717),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1F1F1F),
    onSurfaceVariant = Color(0xFF8E8E93),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF171717),
    surfaceContainer = Color(0xFF1F1F1F),
    surfaceContainerHigh = Color(0xFF262626),
    surfaceContainerHighest = Color(0xFF2C2C2E),
    secondary = Color(0xFFAEAEB2),
    onSecondary = Color(0xFF000000),
    tertiary = Color(0xFF8E8E93),
    onTertiary = Color(0xFF000000),
    error = Color(0xFFFF453A),
    onError = Color.White,
    errorContainer = Color(0xFF3D0F12),
    onErrorContainer = Color(0xFFFFB4AB),
    outline = Color(0xFF262626),
    outlineVariant = Color(0xFF1F1F1F),
)

private val AxleLightColorScheme = lightColorScheme(
    primary = TeslaRed,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFDECEC),
    onPrimaryContainer = Color(0xFF9E1218),
    background = Color.White,
    onBackground = Color(0xFF171717),
    surface = Color.White,
    onSurface = Color(0xFF171717),
    surfaceVariant = Color(0xFFF2F2F7),
    onSurfaceVariant = Color(0xFF6E6E73),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F7F9),
    surfaceContainer = Color(0xFFF2F2F7),
    surfaceContainerHigh = Color(0xFFE9E9EE),
    surfaceContainerHighest = Color(0xFFE5E5EA),
    secondary = Color(0xFF6E6E73),
    onSecondary = Color.White,
    tertiary = Color(0xFF6E6E73),
    onTertiary = Color.White,
    error = Color(0xFFFF3B30),
    onError = Color.White,
    errorContainer = Color(0xFFFDECEC),
    onErrorContainer = Color(0xFFC81E1E),
    outline = Color(0xFFE5E5EA),
    outlineVariant = Color(0xFFF2F2F7),
)

/**
 * Tokens that don't fit [androidx.compose.material3.ColorScheme]: hairline
 * borders, filled text-field backgrounds, and the tinted status colors used
 * by status chips and confirmation text.
 */
@Immutable
data class AxleExtraColors(
    /** 1dp hairline for card borders and dividers. */
    val hairline: Color,
    /** Filled background for text fields. */
    val fieldBackground: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    /** Tinted red background for "in progress" chips and highlights. */
    val accentContainer: Color,
    val onAccentContainer: Color,
)

private val AxleDarkExtra = AxleExtraColors(
    hairline = Color(0xFF262626),
    fieldBackground = Color(0xFF1C1C1E),
    success = Color(0xFF30D158),
    successContainer = Color(0xFF122B1A),
    warning = Color(0xFFFF9F0A),
    warningContainer = Color(0xFF33270A),
    accentContainer = Color(0xFF3D0F12),
    onAccentContainer = Color(0xFFFF6961),
)

private val AxleLightExtra = AxleExtraColors(
    hairline = Color(0xFFE5E5EA),
    fieldBackground = Color(0xFFF2F2F7),
    success = Color(0xFF1F7A33),
    successContainer = Color(0xFFE5F4E9),
    warning = Color(0xFF9A6700),
    warningContainer = Color(0xFFFFF3D6),
    accentContainer = Color(0xFFFDECEC),
    onAccentContainer = Color(0xFFC81E1E),
)

val LocalAxleExtra = staticCompositionLocalOf { AxleLightExtra }

/** Extra theme tokens for the current mode. */
@Composable
fun axleExtra(): AxleExtraColors = LocalAxleExtra.current

private val AxleTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.5).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.25).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

private val AxleShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
)

/**
 * The customer app's theme. Follows the system dark-mode setting; the design
 * language (typography, shapes, spacing, red accent) is identical in both
 * modes — only the color tokens change.
 */
@Composable
fun AxleTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) AxleDarkColorScheme else AxleLightColorScheme
    val extra = if (darkTheme) AxleDarkExtra else AxleLightExtra
    CompositionLocalProvider(LocalAxleExtra provides extra) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AxleTypography,
            shapes = AxleShapes,
            content = content,
        )
    }
}
