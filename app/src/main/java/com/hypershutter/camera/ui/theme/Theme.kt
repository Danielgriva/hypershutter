package com.hypershutter.camera.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object HyperColors {
    val Obsidian = Color(0xFF06070A)
    val SurfaceDark = Color(0xFF10131A)
    val SurfaceElevated = Color(0xFF181D28)
    val GlassPanel = Color(0xD90E1118)
    val BorderHairline = Color(0xFF283042)
    val Amber = Color(0xFFFF9F1C)
    val AmberSoft = Color(0x33FF9F1C)
    val Crimson = Color(0xFFE63946)
    val CrimsonGlow = Color(0x44E63946)
    val Cyan = Color(0xFF38BDF8)
    val CyanSoft = Color(0x2838BDF8)
    val Emerald = Color(0xFF22C55E)
    val TextPrimary = Color(0xFFF3F6FC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
    val NightVisionRed = Color(0xFFCC2222)
}

private val HyperDarkColorScheme = darkColorScheme(
    primary = HyperColors.Amber,
    onPrimary = HyperColors.Obsidian,
    secondary = HyperColors.Cyan,
    onSecondary = HyperColors.Obsidian,
    tertiary = HyperColors.Crimson,
    background = HyperColors.Obsidian,
    onBackground = HyperColors.TextPrimary,
    surface = HyperColors.SurfaceDark,
    onSurface = HyperColors.TextPrimary,
    surfaceVariant = HyperColors.SurfaceElevated,
    onSurfaceVariant = HyperColors.TextSecondary,
    outline = HyperColors.BorderHairline,
    error = HyperColors.Crimson
)

val MonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum"
)

private val HyperTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        letterSpacing = (-0.2).sp,
        color = HyperColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = 0.2.sp,
        color = HyperColors.TextPrimary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.6.sp,
        color = HyperColors.TextSecondary
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = HyperColors.TextSecondary
    )
)

@Composable
fun HyperShutterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = HyperDarkColorScheme,
        typography = HyperTypography,
        content = content
    )
}
