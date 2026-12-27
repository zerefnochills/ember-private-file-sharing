package com.ember.mobile

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Flame = Color(0xFFFF7A3D)
internal val Glow = Color(0xFFFFC94D)
internal val Cocoa = Color(0xFF3A1D20)
internal val Cream = Color(0xFFFFFAE8)
internal val Sky = Color(0xFFA8D0F2)
internal val Coal = Color(0xFF75676A)

internal val NavBar = Color(0xFF241A1D)

internal val EmberLightColors = lightColorScheme(
    primary = Color(0xFF3F6385),
    onPrimary = Color.White,
    primaryContainer = Flame,
    onPrimaryContainer = Cocoa,
    secondaryContainer = Color(0xFFFFE3B0),
    onSecondaryContainer = Cocoa,
    tertiaryContainer = Sky,
    onTertiaryContainer = Cocoa,
    background = Cream,
    onBackground = Cocoa,
    surface = Cream,
    onSurface = Cocoa,
    onSurfaceVariant = Color(0xFF765A59),
    surfaceVariant = Color(0xFFF3EAD3),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFF3EAD3),
    outline = Color(0xFF9C8480),
    outlineVariant = Color(0xFFE6D9C0),
    error = Color(0xFFB3261E),
    onError = Color.White,
)

internal val EmberDarkColors = darkColorScheme(
    primary = Sky,
    onPrimary = Color(0xFF17293A),
    primaryContainer = Flame,
    onPrimaryContainer = Cocoa,
    secondaryContainer = Color(0xFF4A3320),
    onSecondaryContainer = Color(0xFFFFE3B0),
    tertiaryContainer = Color(0xFF263B50),
    onTertiaryContainer = Color(0xFFFFF4DF),
    background = Color(0xFF151113),
    onBackground = Color(0xFFFFF4DF),
    surface = Color(0xFF151113),
    onSurface = Color(0xFFFFF4DF),
    onSurfaceVariant = Color(0xFFCDBAB1),
    surfaceVariant = Color(0xFF3A3033),
    surfaceContainerLowest = Color(0xFF261E21),
    surfaceContainerLow = Color(0xFF261E21),
    surfaceContainer = Color(0xFF261E21),
    surfaceContainerHigh = Color(0xFF261E21),
    surfaceContainerHighest = Color(0xFF3A3033),
    outline = Color(0xFF8F7D7B),
    outlineVariant = Color(0xFF43373A),
    error = Color(0xFFFFB4A8),
    onError = Color(0xFF3A0B07),
)

// Baloo 2 and Anek Latin by Ek Type, SIL Open Font License 1.1 (assets/font-licenses.txt).
private val Baloo = FontFamily(
    Font(R.font.baloo_bold, FontWeight.Bold),
    Font(R.font.baloo_extrabold, FontWeight.ExtraBold),
)
private val Anek = FontFamily(
    Font(R.font.anek_regular, FontWeight.Normal),
    Font(R.font.anek_semibold, FontWeight.SemiBold),
)

private fun rounded(size: Int, line: Int, weight: FontWeight = FontWeight.ExtraBold) = TextStyle(
    fontFamily = Baloo,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    lineBreak = LineBreak.Heading,
)

private fun text(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = Anek,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
)

private val EmberTypography = Typography(
    headlineLarge = rounded(32, 34),
    headlineMedium = rounded(28, 30),
    headlineSmall = rounded(23, 27),
    titleLarge = rounded(22, 28, FontWeight.Bold),
    titleMedium = rounded(19, 24, FontWeight.Bold),
    titleSmall = text(16, 22, FontWeight.SemiBold),
    bodyLarge = text(18, 26),
    bodyMedium = text(16, 23),
    bodySmall = text(15, 21),
    labelLarge = rounded(18, 24, FontWeight.Bold),
    labelMedium = text(15, 20, FontWeight.SemiBold),
    labelSmall = text(13, 16, FontWeight.SemiBold),
)

private val EmberShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
internal fun isDark(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

@Composable
fun EmberTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) EmberDarkColors else EmberLightColors,
        typography = EmberTypography,
        shapes = EmberShapes,
        content = content,
    )
}
