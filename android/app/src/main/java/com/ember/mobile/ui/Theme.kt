package com.ember.mobile.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.ember.mobile.R

/**
 * Paper, ink and one vermilion. The same values are in web-receiver/style.css.
 *
 * [vermilion] carries black text and large type. White or small text on it is too faint to
 * read, so small orange text uses [accentText].
 */
@Immutable
data class EmberColors(
    val paper: Color,
    val raised: Color,
    /** Slightly apart from the page: the tab bar, fields, and slips in a list. */
    val surface: Color,
    /** The lit upper edge of a surface. Only dark surfaces need one. */
    val edge: Color,
    val ink: Color,
    val inkSoft: Color,
    val rule: Color,
    val hairline: Color,
    val vermilion: Color,
    val onVermilion: Color,
    val accentText: Color,
    val inkBlock: Color,
    val onInkBlock: Color,
    val switchOff: Color,
    /** Background of the ticket screens. */
    val signal: Color,
    val onSignal: Color,
    /** A ticket is a physical object: it stays paper in both themes. */
    val ticket: Color,
    val ticketInk: Color,
    val isDark: Boolean,
)

val LightColors = EmberColors(
    paper = Color(0xFFF7F6F2),
    raised = Color(0xFFFFFFFF),
    surface = Color(0xFFFDFCFA),
    edge = Color(0xFFDCDAD4),
    ink = Color(0xFF0D0D0D),
    inkSoft = Color(0xFF55534E),
    rule = Color(0xFF8E8C87),
    hairline = Color(0xFFD3D1CB),
    vermilion = Color(0xFFFD470E),
    onVermilion = Color(0xFF0D0D0D),
    accentText = Color(0xFFC43300),
    inkBlock = Color(0xFF0D0D0D),
    onInkBlock = Color(0xFFF7F6F2),
    switchOff = Color(0xFFD2CECB),
    signal = Color(0xFFFD470E),
    onSignal = Color(0xFF0D0D0D),
    ticket = Color(0xFFF7F6F2),
    ticketInk = Color(0xFF0D0D0D),
    isDark = false,
)

val DarkColors = EmberColors(
    paper = Color(0xFF121211),
    raised = Color(0xFF242421),
    surface = Color(0xFF1B1B19),
    edge = Color(0xFF33322E),
    ink = Color(0xFFF2F0EA),
    inkSoft = Color(0xFFB9B6AD),
    rule = Color(0xFF6B6963),
    hairline = Color(0xFF353431),
    vermilion = Color(0xFFFD5420),
    onVermilion = Color(0xFF0D0D0D),
    accentText = Color(0xFFFF6E40),
    inkBlock = Color(0xFFF2F0EA),
    onInkBlock = Color(0xFF0D0D0D),
    switchOff = Color(0xFF4A4945),
    signal = Color(0xFFE2430F),
    onSignal = Color(0xFF0D0D0D),
    ticket = Color(0xFFEDEBE4),
    ticketInk = Color(0xFF0D0D0D),
    isDark = true,
)

private val LocalEmberColors = staticCompositionLocalOf { LightColors }

// Inter Tight and JetBrains Mono, SIL Open Font License 1.1 (assets/font-licenses.txt).
private val Grotesk = FontFamily(
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_display, FontWeight.Bold),
)
private val Mono = FontFamily(Font(R.font.mono_regular, FontWeight.Normal))

private val centred = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

private fun grotesk(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
    fontFamily = Grotesk, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp,
    letterSpacing = tracking.em, lineHeightStyle = centred,
)

private fun mono(size: Int, line: Int) = TextStyle(
    fontFamily = Mono, fontWeight = FontWeight.Normal, fontSize = size.sp, lineHeight = line.sp, lineHeightStyle = centred,
)

object EmberType {
    /** One per screen. */
    val display = grotesk(38, 41, FontWeight.Bold, -0.024).copy(lineBreak = LineBreak.Heading)
    val wordmark = grotesk(27, 30, FontWeight.Bold, -0.028)
    val title = grotesk(20, 25, FontWeight.Bold, -0.008)
    val item = grotesk(18, 23, FontWeight.SemiBold, -0.004)
    val button = grotesk(19, 24, FontWeight.Medium, -0.002)
    val body = grotesk(17, 25, FontWeight.Medium, 0.0)

    /** Explanations and labels. */
    val note = grotesk(15, 22, FontWeight.Medium, 0.002)
    val label = grotesk(14, 19, FontWeight.Medium, 0.004)
    val tab = grotesk(13, 17, FontWeight.Medium, 0.004)

    /** Technical data only: sizes, times, counts, links and codes. */
    val fact = mono(14, 20).copy(letterSpacing = (-0.025).em)
    val code = mono(52, 58)
}

object EmberTheme {
    val colors: EmberColors
        @Composable get() = LocalEmberColors.current
}

@Composable
fun EmberTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) DarkColors else LightColors
    val base = if (dark) darkColorScheme() else lightColorScheme()
    // Dialogs and text selection come from Material and take their colours from here.
    MaterialTheme(
        colorScheme = base.copy(
            primary = colors.ink, onPrimary = colors.paper,
            background = colors.paper, onBackground = colors.ink,
            surface = colors.paper, onSurface = colors.ink, onSurfaceVariant = colors.inkSoft,
            surfaceContainerLowest = colors.raised, surfaceContainerLow = colors.raised,
            surfaceContainer = colors.raised, surfaceContainerHigh = colors.raised, surfaceContainerHighest = colors.raised,
            outline = colors.rule, outlineVariant = colors.hairline,
            error = colors.accentText, onError = colors.paper,
        ),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(0.dp), small = RoundedCornerShape(0.dp), medium = RoundedCornerShape(0.dp),
            large = RoundedCornerShape(0.dp), extraLarge = RoundedCornerShape(2.dp),
        ),
        typography = Typography(
            headlineSmall = EmberType.title, titleLarge = EmberType.title, titleMedium = EmberType.item,
            bodyLarge = EmberType.body, bodyMedium = EmberType.body, bodySmall = EmberType.note,
            labelLarge = EmberType.item, labelMedium = EmberType.label, labelSmall = EmberType.tab,
        ),
    ) {
        CompositionLocalProvider(
            LocalEmberColors provides colors,
            LocalContentColor provides colors.ink,
            LocalTextStyle provides EmberType.body,
            content = content,
        )
    }
}
