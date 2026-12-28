package com.ember.mobile.ui

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ember.mobile.R

/** Side margin of every screen. */
val MARGIN = 24.dp

/** The line above the main action: progress, a result, or what went wrong. */
/** [fraction] is how far a transfer is, from 0 to 1, when that is known. */
data class Notice(val text: String, val kind: Kind = Kind.Info, val fraction: Float? = null) {
    enum class Kind { Info, Busy, Error }
}

enum class Tab(@StringRes val label: Int, val icon: ImageVector) {
    Send(R.string.tab_send, EmberIcons.Send),
    Receive(R.string.tab_receive, EmberIcons.Receive),
    Activity(R.string.tab_activity, EmberIcons.Activity),
}

/**
 * Height of the screen, measured in ordinary text: 780 dp with doubled text has the room of 390.
 * Screens where people compare something use it to keep that in view.
 */
@Composable
fun roomForText(): Float = LocalConfiguration.current.screenHeightDp / LocalDensity.current.fontScale

/**
 * One screen: a bar on top, scrolling content, and actions that stay in reach at the bottom.
 * With [actionsFollow] the actions come after the content instead of taking room from it.
 */
@Composable
fun Page(
    modifier: Modifier = Modifier,
    bar: @Composable () -> Unit = {},
    notice: Notice? = null,
    signal: Boolean = false,
    scrolls: Boolean = true,
    actionsFollow: Boolean = false,
    tabs: (@Composable () -> Unit)? = null,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = EmberTheme.colors
    val below = @Composable { modifier: Modifier ->
        if (actions != null || notice != null) {
            Column(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                notice?.let { NoticeLine(it, signal) }
                actions?.invoke(this)
            }
        }
    }
    val background = if (signal) colors.signal else colors.paper
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides if (signal) colors.onSignal else colors.ink,
    ) {
        Column(modifier.fillMaxSize().background(background).safeDrawingPadding()) {
            bar()
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(horizontal = MARGIN).padding(bottom = 28.dp),
            ) {
                content()
                if (actionsFollow) below(Modifier.padding(top = 28.dp))
            }
            if (!actionsFollow) below(Modifier.padding(horizontal = MARGIN).padding(top = 12.dp, bottom = 18.dp))
            tabs?.invoke()
        }
    }
}

@Composable
private fun NoticeLine(notice: Notice, signal: Boolean) {
    val colors = EmberTheme.colors
    val tint = if (notice.kind == Notice.Kind.Error && !signal) colors.accentText else androidx.compose.material3.LocalContentColor.current
    Row(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        when (notice.kind) {
            Notice.Kind.Error -> EmberIcon(EmberIcons.Alert, null, Modifier.padding(top = 1.dp), 20.dp, tint)
            Notice.Kind.Busy -> if (notice.fraction == null) Working(Modifier.padding(top = 6.dp).size(19.dp, 10.dp), tint)
            Notice.Kind.Info -> Unit
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(notice.text, color = tint, style = EmberType.note)
            notice.fraction?.let { Progress(it, tint) }
        }
    }
}

/** The expiry ruler's ticks, as a measure of how much has arrived. */
@Composable
fun Progress(fraction: Float, color: Color) {
    val filled = EmberTheme.colors.vermilion
    val shown by animateFloatAsState(fraction, tween(240), label = "measure")
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val ticks = 48
        for (index in 0..ticks) {
            val x = size.width * index / ticks
            val done = index <= shown * ticks && shown > 0f
            drawLine(if (done) filled else color.copy(alpha = 0.35f), Offset(x, if (index % 12 == 0) 0f else 4.dp.toPx()), Offset(x, size.height), 1.4.dp.toPx())
        }
    }
}

/** Ruler ticks that fill from left to right while work is going on. */
@Composable
private fun Working(modifier: Modifier, color: Color) {
    val clock = rememberInfiniteTransition(label = "working")
    val at by clock.animateFloat(0f, 5f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "tick")
    Canvas(modifier) {
        repeat(5) { index ->
            val x = size.width * (index + 0.5f) / 5
            drawLine(color.copy(alpha = if (index <= at) 1f else 0.3f), Offset(x, 0f), Offset(x, size.height), 1.6.dp.toPx())
        }
    }
}

@Composable
fun HomeBar(onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = MARGIN, end = 10.dp, top = 6.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        FoldingMark()
        Text(stringResource(R.string.wordmark), Modifier.padding(start = 10.dp).weight(1f), style = EmberType.wordmark)
        IconAction(EmberIcons.Settings, stringResource(R.string.settings), onSettings)
    }
}

private var markHasFolded = false

/**
 * The mark's two bars close together the first time the app is drawn. It runs beside
 * everything else: no screen waits for it, and every control works from the first frame.
 */
@Composable
private fun FoldingMark() {
    val tint = androidx.compose.material3.LocalContentColor.current
    val fold = remember { Animatable(if (markHasFolded) 1f else 0f) }
    LaunchedEffect(Unit) {
        markHasFolded = true
        fold.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 170f))
    }
    val bars = remember { EmberIcons.MARK_BARS.map { addPathNodes(it).toPath() } }
    Canvas(Modifier.size(21.dp, 28.dp)) {
        val unit = size.height / 224f
        val open = 1f - fold.value
        scale(unit, unit, Offset.Zero) {
            // Along the slope of the bars, from opposite sides.
            translate(open * 74f, open * -28f) { drawPath(bars[0], tint, alpha = 1f - open * 0.85f) }
            translate(open * -74f, open * 28f) { drawPath(bars[1], tint, alpha = 1f - open * 0.85f) }
        }
    }
}

@Composable
fun BackBar(title: String, onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(EmberIcons.Back, stringResource(R.string.action_back), onBack)
        Text(title, Modifier.padding(start = 10.dp).weight(1f), style = EmberType.title, maxLines = 3, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

@Composable
fun CloseBar(onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = 10.dp, top = 6.dp).height(52.dp), Arrangement.End, Alignment.CenterVertically) {
        IconAction(EmberIcons.Close, stringResource(R.string.action_close), onClose)
    }
}

@Composable
fun IconAction(icon: ImageVector, label: String, onClick: () -> Unit, size: Dp = 23.dp, enabled: Boolean = true, modifier: Modifier = Modifier) {
    Box(modifier.size(48.dp).alpha(if (enabled) 1f else 0.35f).clickable(enabled, role = Role.Button, onClick = onClick), Alignment.Center) { EmberIcon(icon, label, size = size) }
}

@Composable
fun TabBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val colors = EmberTheme.colors
    Column(Modifier.fillMaxWidth().background(if (colors.isDark) colors.surface else colors.paper)) {
        Rule(if (colors.isDark) colors.edge else colors.rule, if (colors.isDark) Modifier else Modifier.padding(horizontal = MARGIN))
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Tab.entries.forEach { tab ->
                val tint = if (tab == selected) colors.accentText else colors.ink
                Column(
                    Modifier.weight(1f).selectable(tab == selected, role = Role.Tab) { onSelect(tab) }.heightIn(min = 66.dp).padding(vertical = 9.dp),
                    Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
                    Alignment.CenterHorizontally,
                ) {
                    EmberIcon(tab.icon, null, size = 24.dp, tint = tint)
                    // Three labels share a fixed width, so they stop growing before they collide.
                    val density = LocalDensity.current
                    val size = with(density) { (13 * fontScale.coerceAtMost(1.25f)).dp.toSp() }
                    Text(stringResource(tab.label), color = tint, style = EmberType.tab.copy(fontSize = size), maxLines = 1)
                }
            }
        }
    }
}

/** The one large line of a screen. */
@Composable
fun Display(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = EmberType.display)
}

@Composable
fun Rule(color: Color = EmberTheme.colors.hairline, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

/** An explanation in plain words. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier, color: Color = EmberTheme.colors.inkSoft) {
    Text(text, modifier, color = color, style = EmberType.note)
}

/** Technical data: a size, a time, a count. Sentences use [Note]. */
@Composable
fun Fact(text: String, modifier: Modifier = Modifier, color: Color = EmberTheme.colors.inkSoft) {
    Text(text, modifier, color = color, style = EmberType.fact)
}

enum class ButtonStyle { Ink, Vermilion, Outline, SignalInk, SignalOutline }

/** A square-cut button. It sinks slightly when pressed, like a key. */
@Composable
fun BlockButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ButtonStyle = ButtonStyle.Ink,
    icon: ImageVector? = null,
    iconAfter: Boolean = false,
    enabled: Boolean = true,
    /** For the one action a screen is about. */
    large: Boolean = false,
) {
    val colors = EmberTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val (fill, content) = when (style) {
        ButtonStyle.Ink -> colors.inkBlock to colors.onInkBlock
        ButtonStyle.Vermilion -> colors.vermilion to colors.onVermilion
        ButtonStyle.Outline -> Color.Transparent to colors.ink
        ButtonStyle.SignalInk -> Color(0xFF0D0D0D) to Color(0xFFF7F6F2)
        ButtonStyle.SignalOutline -> Color.Transparent to colors.onSignal
    }
    val outlined = style == ButtonStyle.Outline || style == ButtonStyle.SignalOutline
    // Disabled buttons keep readable text: they lose their fill, not their contrast.
    val shownFill = if (enabled) fill else Color.Transparent
    val shownContent = if (enabled) content else colors.inkSoft
    val sink by animateDpAsState(if (pressed) 2.dp else 0.dp, tween(60), label = "press")
    Row(
        modifier.fillMaxWidth().offset(y = sink)
            .background(shownFill)
            .then(if (outlined || !enabled) Modifier.border(1.2.dp, if (enabled) content else colors.hairline) else Modifier)
            .then(if (focused) Modifier.border(3.dp, colors.accentText) else Modifier)
            .clickable(source, null, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = if (large) 68.dp else 56.dp).padding(horizontal = 18.dp, vertical = 14.dp),
        Arrangement.Center,
        Alignment.CenterVertically,
    ) {
        if (icon != null && !iconAfter) EmberIcon(icon, null, Modifier.padding(end = 12.dp), 21.dp, shownContent)
        Text(text, color = shownContent, style = if (large) EmberType.title.copy(fontSize = 22.sp, lineHeight = 28.sp) else EmberType.button)
        if (icon != null && iconAfter) EmberIcon(icon, null, Modifier.padding(start = 10.dp), 17.dp, shownContent)
    }
}

/** A plain action with an icon, for the second row of choices. */
@Composable
fun QuietAction(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = EmberTheme.colors.ink) {
    Row(
        modifier.clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(vertical = 8.dp),
        Arrangement.Center,
        Alignment.CenterVertically,
    ) {
        EmberIcon(icon, null, Modifier.padding(end = 10.dp), 21.dp, color)
        Text(text, color = color, style = EmberType.body, softWrap = LocalDensity.current.fontScale > 1.3f)
    }
}

/** A small square picture of a file, or a drawn sheet. */
@Composable
fun Thumb(name: String, preview: ImageBitmap?, modifier: Modifier = Modifier, size: Dp = 58.dp) {
    val image = remember(preview, name) { preview ?: document(name).asImageBitmap() }
    Image(
        image, null, modifier.size(size).border(1.dp, EmberTheme.colors.hairline),
        contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
    )
}

/** Name, facts and one thing on the right. Used for files, transfers and settings. */
@Composable
fun ItemRow(
    title: String,
    facts: String?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    warning: String? = null,
    /** A line in plain words, where [facts] would be data. */
    note: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 64.dp).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.let { Box(Modifier.padding(end = 15.dp)) { it() } }
        // With large system text there is no room beside the name, so the rest goes below it.
        val roomy = LocalDensity.current.fontScale <= 1.3f
        Column(Modifier.weight(1f).padding(end = if (roomy) 4.dp else 0.dp)) {
            Text(title, style = EmberType.item, maxLines = 2, overflow = TextOverflow.Ellipsis)
            facts?.let { Fact(it, Modifier.padding(top = 3.dp)) }
            note?.let { Note(it, Modifier.padding(top = 3.dp)) }
            warning?.let { Note(it, Modifier.padding(top = 4.dp), EmberTheme.colors.accentText) }
            if (!roomy) Row(verticalAlignment = Alignment.CenterVertically) { trailing() }
        }
        if (roomy) trailing()
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, note: String? = null, enabled: Boolean = true) {
    val colors = EmberTheme.colors
    val track by animateColorAsState(if (checked) colors.vermilion else colors.switchOff, tween(140), label = "track")
    val knob by animateDpAsState(if (checked) 22.dp else 2.dp, tween(140), label = "knob")
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 68.dp).padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(title, style = EmberType.item.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
            note?.let { Note(it, Modifier.padding(top = 2.dp)) }
        }
        Box(Modifier.size(48.dp, 28.dp).background(track, CircleShape).border(1.dp, if (checked) colors.vermilion else colors.rule, CircleShape)) {
            Box(Modifier.offset(knob, 2.dp).size(24.dp).background(Color.White, CircleShape))
        }
    }
}

/** A text field on a rule, like a form. */
@Composable
fun LineField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    hint: String = "",
    problem: String? = null,
    password: Boolean = false,
    lines: Int = 1,
    enabled: Boolean = true,
    mono: Boolean = false,
) {
    val colors = EmberTheme.colors
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val style = (if (mono) EmberType.fact else EmberType.body.copy(fontSize = EmberType.item.fontSize)).copy(color = colors.ink)
    val line = if (problem != null) colors.accentText else if (focused) colors.ink else colors.rule
    BasicTextField(
        value, onChange, modifier.fillMaxWidth(), enabled = enabled, textStyle = style,
        keyboardOptions = if (password) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
        singleLine = lines == 1, minLines = lines,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        interactionSource = source, cursorBrush = SolidColor(colors.vermilion),
        decorationBox = { field ->
            Column {
                Text(label, color = if (focused) colors.ink else colors.inkSoft, style = EmberType.label)
                Box(
                    Modifier.fillMaxWidth().padding(top = 2.dp).drawBehind {
                        val thick = if (focused || problem != null) 2.dp.toPx() else 1.dp.toPx()
                        drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), thick)
                    }.heightIn(min = 46.dp).padding(vertical = 10.dp),
                ) {
                    if (value.isEmpty() && hint.isNotEmpty()) Text(hint, color = colors.inkSoft, style = style.copy(color = colors.inkSoft))
                    field()
                }
                problem?.let { Note(it, Modifier.padding(top = 7.dp), colors.accentText) }
            }
        },
    )
}

/** Share of the time limit that is left, as an open ring. */
@Composable
fun TimeRing(fraction: Float, modifier: Modifier = Modifier) {
    val colors = EmberTheme.colors
    Canvas(modifier.size(21.dp)) {
        val stroke = 2.dp.toPx()
        val box = Size(size.width - stroke, size.height - stroke)
        val at = Offset(stroke / 2, stroke / 2)
        drawArc(colors.hairline, 0f, 360f, false, at, box, style = Stroke(stroke))
        drawArc(colors.vermilion, -90f, 360f * fraction.coerceIn(0.02f, 1f), false, at, box, style = Stroke(stroke))
    }
}

/** Always visible in demo mode, on every screen, also above the keyboard. [action] is for the demo alone. */
@Composable
fun DemoStrip(action: String? = null, onAction: () -> Unit = {}, content: @Composable BoxScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Color(0xFF0D0D0D)).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))) {
        Box(Modifier.weight(1f), content = content)
        Row(Modifier.fillMaxWidth().background(Color(0xFF0D0D0D)), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.demo_strip), Modifier.weight(1f).padding(start = MARGIN, end = 8.dp, top = 7.dp, bottom = 7.dp), color = Color(0xFFF7F6F2), style = EmberType.tab)
            if (action != null) {
                Box(Modifier.clickable(role = Role.Button, onClick = onAction).heightIn(min = 44.dp).padding(horizontal = MARGIN), Alignment.Center) {
                    Text(action, color = Color(0xFFFF6E40), style = EmberType.tab)
                }
            }
        }
    }
}

/** On short screens the folder gives up some width, so that the main action stays in view. */
@Composable
fun folderInset(): Dp {
    val height = LocalConfiguration.current.screenHeightDp
    return if (height < 600) 76.dp else if (height < 700) 48.dp else 0.dp
}

/** A small underlined action beside a heading. */
@Composable
fun TextAction(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    val colors = EmberTheme.colors
    Box(Modifier.clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 48.dp), Alignment.Center) {
        Column(Modifier.width(IntrinsicSize.Max)) {
            Text(text, color = if (enabled) colors.ink else colors.inkSoft, style = EmberType.note)
            Rule(colors.rule)
        }
    }
}

/** A label and what is known about it. With large text the label stands above, or it would break inside a word. */
@Composable
fun FactRow(label: String, value: String, labelShare: Float, modifier: Modifier = Modifier, labelColor: Color = Color.Unspecified) {
    if (LocalDensity.current.fontScale > 1.3f) {
        Column(modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(2.dp)) {
            Text(label, color = labelColor, style = EmberType.label)
            Text(value, style = EmberType.body)
        }
        return
    }
    Row(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, Modifier.weight(labelShare).padding(top = 2.dp), color = labelColor, style = EmberType.label)
        Text(value, Modifier.weight(1f - labelShare), style = EmberType.body)
    }
}

/** Two quiet actions side by side, or below each other when large text leaves no room. */
@Composable
fun QuietPair(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit, modifier: Modifier = Modifier) {
    if (LocalDensity.current.fontScale > 1.3f) {
        Column(modifier) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
        return
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        first(Modifier.weight(1f).padding(end = 6.dp))
        Box(Modifier.size(1.dp, 20.dp).background(EmberTheme.colors.rule))
        second(Modifier.weight(1f).padding(start = 6.dp))
    }
}
