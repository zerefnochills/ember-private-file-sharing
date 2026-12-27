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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// Colours of an Indian matchbox label. The same values are in web-receiver/style.css.
internal val Indigo = Color(0xFF1C1D4A)
internal val Marigold = Color(0xFFFFC02E)
internal val MatchRed = Color(0xFFC62424)
internal val MatchStick = Color(0xFFFFF4D9)
internal val Ash = Color(0xFFD5D7E2)

internal val EmberLightColors = lightColorScheme(
    primary = Color(0xFF2F36B5),
    onPrimary = Color.White,
    primaryContainer = Marigold,
    onPrimaryContainer = Indigo,
    secondaryContainer = Color(0xFFDDDFF0),
    onSecondaryContainer = Indigo,
    background = Color(0xFFF2F3F8),
    onBackground = Indigo,
    surface = Color(0xFFF2F3F8),
    onSurface = Indigo,
    onSurfaceVariant = Color(0xFF575A80),
    surfaceVariant = Color(0xFFDDDFF0),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFDDDFF0),
    outline = Color(0xFF7F82A5),
    outlineVariant = Color(0xFFC9CBDD),
    error = Color(0xFFB3201F),
    onError = Color.White,
)

internal val EmberDarkColors = darkColorScheme(
    primary = Marigold,
    onPrimary = Indigo,
    primaryContainer = Marigold,
    onPrimaryContainer = Indigo,
    secondaryContainer = Color(0xFF34377A),
    onSecondaryContainer = Color(0xFFF1F1FA),
    background = Color(0xFF15163A),
    onBackground = Color(0xFFF1F1FA),
    surface = Color(0xFF15163A),
    onSurface = Color(0xFFF1F1FA),
    onSurfaceVariant = Color(0xFFB9BBDD),
    surfaceVariant = Color(0xFF34377A),
    surfaceContainerLowest = Color(0xFF22245A),
    surfaceContainerLow = Color(0xFF22245A),
    surfaceContainer = Color(0xFF22245A),
    surfaceContainerHigh = Color(0xFF22245A),
    surfaceContainerHighest = Color(0xFF34377A),
    outline = Color(0xFF8B8EC4),
    outlineVariant = Color(0xFF3E4185),
    error = Color(0xFFFF9C90),
    onError = Color(0xFF15163A),
)

// Anek Latin by Ek Type, SIL Open Font License 1.1 (assets/anek-font-license.txt).
private val Anek = FontFamily(
    Font(R.font.anek_regular, FontWeight.Normal),
    Font(R.font.anek_semibold, FontWeight.SemiBold),
)
private val AnekDisplay = FontFamily(Font(R.font.anek_display, FontWeight.ExtraBold))

private fun display(size: Int, line: Int) = TextStyle(
    fontFamily = AnekDisplay,
    fontWeight = FontWeight.ExtraBold,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = (-0.01).em,
    lineBreak = LineBreak.Heading,
)

private fun text(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = Anek,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
)

private val EmberTypography = Typography(
    headlineLarge = display(36, 38),
    headlineMedium = display(28, 32),
    headlineSmall = display(24, 28),
    titleLarge = display(22, 26),
    titleMedium = text(18, 24, FontWeight.SemiBold),
    titleSmall = text(16, 22, FontWeight.SemiBold),
    bodyLarge = text(18, 26),
    bodyMedium = text(16, 23),
    bodySmall = text(15, 21),
    labelLarge = text(18, 24, FontWeight.SemiBold),
    labelMedium = text(15, 20, FontWeight.SemiBold),
    labelSmall = text(14, 18, FontWeight.SemiBold),
)

private val EmberShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(6.dp),
    extraLarge = RoundedCornerShape(10.dp),
)

@Composable
fun EmberTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) EmberDarkColors else EmberLightColors,
        typography = EmberTypography,
        shapes = EmberShapes,
        content = content,
    )
}
