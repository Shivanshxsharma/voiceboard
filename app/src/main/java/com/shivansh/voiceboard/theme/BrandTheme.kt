// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import helium314.keyboard.latin.R

/** VoiceBoard brand: Graphite and lime. */
object Brand {
    val Lime = Color(0xFFC6F432)
    val Olive = Color(0xFF3F5A00) // lime's readable partner on light surfaces
    val Black = Color(0xFF000000)
    val Graphite1 = Color(0xFF111113)
    val Graphite2 = Color(0xFF1C1C1E)
    val Graphite3 = Color(0xFF2C2C2E)
    val Graphite4 = Color(0xFF3A3A3C)
    val Ink = Color(0xFF0B0B0B)
    val Snow = Color(0xFFF5F5F5)
    val Mist = Color(0xFF9A9AA0)
    val Cloud = Color(0xFFF2F2F7)
    val Slate = Color(0xFF6E6E73)

    /** Space Grotesk (SIL OFL 1.1), variable weight. Headings only; body text stays the system font. */
    @OptIn(ExperimentalTextApi::class)
    val Display = FontFamily(
        Font(R.font.vb_space_grotesk, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.vb_space_grotesk, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
        Font(R.font.vb_space_grotesk, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    )
}

private val DarkScheme = darkColorScheme(
    primary = Brand.Lime, onPrimary = Brand.Ink,
    primaryContainer = Color(0xFF26330A), onPrimaryContainer = Brand.Lime,
    secondary = Brand.Lime, onSecondary = Brand.Ink,
    secondaryContainer = Brand.Graphite3, onSecondaryContainer = Brand.Snow,
    tertiary = Brand.Lime, onTertiary = Brand.Ink,
    background = Brand.Black, onBackground = Brand.Snow,
    surface = Brand.Black, onSurface = Brand.Snow,
    surfaceVariant = Brand.Graphite2, onSurfaceVariant = Brand.Mist,
    surfaceContainerLowest = Brand.Black, surfaceContainerLow = Brand.Graphite1,
    surfaceContainer = Brand.Graphite1, surfaceContainerHigh = Brand.Graphite2, surfaceContainerHighest = Brand.Graphite3,
    surfaceBright = Brand.Graphite3, surfaceDim = Brand.Black,
    outline = Brand.Graphite4, outlineVariant = Brand.Graphite3,
    inverseSurface = Brand.Snow, inverseOnSurface = Brand.Ink, inversePrimary = Brand.Olive,
    error = Color(0xFFFF6B6B), onError = Brand.Ink,
)

private val LightScheme = lightColorScheme(
    primary = Brand.Olive, onPrimary = Color.White,
    primaryContainer = Brand.Lime, onPrimaryContainer = Brand.Ink,
    secondary = Brand.Olive, onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E5EA), onSecondaryContainer = Brand.Ink,
    tertiary = Brand.Olive, onTertiary = Color.White,
    background = Brand.Cloud, onBackground = Color(0xFF111111),
    surface = Brand.Cloud, onSurface = Color(0xFF111111),
    surfaceVariant = Color.White, onSurfaceVariant = Brand.Slate,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFF7F7FA), surfaceContainerHighest = Color(0xFFE5E5EA),
    surfaceBright = Color.White, surfaceDim = Color(0xFFE5E5EA),
    outline = Color(0xFFC7C7CC), outlineVariant = Color(0xFFE5E5EA),
    inverseSurface = Color(0xFF111111), inverseOnSurface = Brand.Snow, inversePrimary = Brand.Lime,
    error = Color(0xFFD92D20), onError = Color.White,
)

private fun brandTypography(): Typography {
    val base = Typography()
    fun display(style: androidx.compose.ui.text.TextStyle, weight: FontWeight) =
        style.copy(fontFamily = Brand.Display, fontWeight = weight, letterSpacing = (-0.2).sp)
    return base.copy(
        displaySmall = display(base.displaySmall, FontWeight.SemiBold),
        headlineLarge = display(base.headlineLarge, FontWeight.SemiBold),
        headlineMedium = display(base.headlineMedium, FontWeight.SemiBold),
        headlineSmall = display(base.headlineSmall, FontWeight.SemiBold),
        titleLarge = display(base.titleLarge, FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
    )
}

private val BrandShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** The settings app's theme: Graphite and lime in dark mode, cloud and olive in light mode. */
@Composable
fun VoiceBoardBrandTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = brandTypography(),
        shapes = BrandShapes,
        content = content,
    )
}
