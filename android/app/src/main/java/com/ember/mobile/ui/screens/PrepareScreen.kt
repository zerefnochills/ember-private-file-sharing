package com.ember.mobile.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ember.mobile.CodeFinder
import com.ember.mobile.ConfirmDialog
import com.ember.mobile.Cover
import com.ember.mobile.ImagePreparer
import com.ember.mobile.Picture
import com.ember.mobile.R
import com.ember.mobile.Stamp
import com.ember.mobile.ui.BackBar
import com.ember.mobile.ui.BlockButton
import com.ember.mobile.ui.ButtonStyle
import com.ember.mobile.ui.EmberIcon
import com.ember.mobile.ui.EmberIcons
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.EmberType
import com.ember.mobile.ui.IconAction
import com.ember.mobile.ui.LineField
import com.ember.mobile.ui.Note
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Page
import com.ember.mobile.ui.PurposeStamp
import com.ember.mobile.ui.QuietAction
import com.ember.mobile.ui.Rule
import com.ember.mobile.ui.TextAction
import com.ember.mobile.ui.TickSlider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class Tool { Cover, Stamp }

/**
 * Cover and Stamp. Drag over the picture to cover, tap a cover to change it, use two fingers to
 * look closer. "What they get" shows the exported copy itself, not an imitation of it.
 */
@Composable
fun PrepareScreen(
    picture: Picture,
    editor: PrepareEditor,
    today: String,
    notice: Notice?,
    onBack: () -> Unit,
    onUse: (Preparation) -> Unit,
) {
    val colors = EmberTheme.colors
    val work = editor.work
    val window = LocalConfiguration.current
    val pinned = window.screenHeightDp >= 640 && LocalDensity.current.fontScale <= 1.3f
    var tool by remember { mutableStateOf(Tool.Cover) }
    var showOriginal by remember { mutableStateOf(false) }
    var stampRound by remember { mutableIntStateOf(0) }
    var leaving by remember { mutableStateOf(false) }
    var warning by remember { mutableStateOf(false) }
    // Going back sends the picture as it was. Nobody should find that out afterwards.
    val leave = { if (editor.changed) leaving = true else onBack() }
    BackHandler { leave() }
    if (leaving) {
        ConfirmDialog(
            stringResource(R.string.ask_covers_title), stringResource(R.string.ask_covers_note), stringResource(R.string.action_discard),
            stringResource(R.string.action_keep_editing), onConfirm = onBack, onDismiss = { leaving = false },
        )
    }
    if (warning) {
        ConfirmDialog(
            stringResource(R.string.ask_code_title), stringResource(R.string.ask_code_note), stringResource(R.string.action_use_anyway),
            stringResource(R.string.action_keep_editing), onConfirm = { warning = false; onUse(work) }, onDismiss = { warning = false },
        )
    }
    // Null while the picture is being searched.
    val codes by produceState<List<Cover>?>(null, picture) {
        value = withContext(Dispatchers.Default) { runCatching { CodeFinder.find(picture) }.getOrDefault(emptyList()) }
    }
    val visible = remember(codes, work.covers) { CodeFinder.visible(codes.orEmpty(), picture, work.covers) }

    Page(
        bar = {
            BackBar(stringResource(R.string.prepare_title), leave) {
                IconAction(EmberIcons.TakeBack, stringResource(R.string.action_undo), editor::undo, enabled = editor.canUndo)
                IconAction(EmberIcons.Redo, stringResource(R.string.action_redo), editor::redo, enabled = editor.canRedo)
            }
        },
        notice = notice,
        actions = {
            BlockButton(
                stringResource(R.string.action_use_copy), { if (visible.isEmpty()) onUse(work) else warning = true },
                style = ButtonStyle.Vermilion, enabled = !work.isEmpty && codes != null,
            )
        },
        scrolls = !pinned,
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).border(1.2.dp, colors.ink)) {
            Choice(stringResource(R.string.prepare_after), !showOriginal, Modifier.weight(1f)) { showOriginal = false }
            Choice(stringResource(R.string.prepare_before), showOriginal, Modifier.weight(1f)) { showOriginal = true }
        }
        Board(picture, editor, tool, showOriginal, stampRound, if (pinned) (window.screenHeightDp * 0.34f).dp else Dp.Infinity, Modifier.padding(top = 14.dp))
        // The picture stays in sight while the tools below it are used.
        Column(if (pinned) Modifier.weight(1f).verticalScroll(rememberScrollState()) else Modifier) {
            if (visible.isNotEmpty() && !showOriginal) {
                CodeWarning(visible.size) { editor.change(work.copy(covers = work.covers + visible)) }
            } else if (codes == null) {
                Note(stringResource(R.string.prepare_searching), Modifier.padding(top = 14.dp))
            }
            Rule(colors.rule, Modifier.padding(top = 12.dp))
            Row {
                ToolTab(EmberIcons.Cover, stringResource(R.string.tool_cover), tool == Tool.Cover, Modifier.weight(1f)) { tool = Tool.Cover }
                ToolTab(EmberIcons.Stamp, stringResource(R.string.tool_stamp), tool == Tool.Stamp, Modifier.weight(1f)) { tool = Tool.Stamp }
            }
            Rule()
            if (tool == Tool.Cover) CoverTools(editor) else StampTools(editor, today) { stampRound++ }
        }
    }
}

@Composable
private fun CodeWarning(count: Int, onCover: () -> Unit) {
    val colors = EmberTheme.colors
    val words = pluralStringResource(R.plurals.prepare_code_warning, count, count)
    val said = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    if (LocalDensity.current.fontScale > 1.3f) {
        Note(words, said.padding(top = 14.dp), colors.ink)
        QuietAction(stringResource(R.string.action_cover_code), EmberIcons.Cover, onCover)
        return
    }
    Row(said.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        EmberIcon(EmberIcons.Alert, null, Modifier.padding(end = 10.dp), 20.dp, colors.accentText)
        Note(words, Modifier.weight(1f), colors.ink)
        QuietAction(stringResource(R.string.action_cover_code), EmberIcons.Cover, onCover, Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun CoverTools(editor: PrepareEditor) {
    val colors = EmberTheme.colors
    val work = editor.work
    val selected = editor.selected
    var resizing by remember { mutableStateOf(false) }
    if (selected == null) {
        Note(
            if (work.covers.isEmpty()) stringResource(R.string.cover_hint) else pluralStringResource(R.plurals.cover_count, work.covers.size, work.covers.size),
            Modifier.padding(top = 18.dp), colors.ink,
        )
        Note(stringResource(R.string.cover_note), Modifier.padding(top = 8.dp))
        QuietAction(stringResource(R.string.action_add_cover), EmberIcons.Plus, { editor.addCover(Cover(0.25f, 0.46f, 0.75f, 0.54f)) }, Modifier.padding(top = 6.dp))
        return
    }
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.cover_selected, selected + 1, work.covers.size), Modifier.weight(1f), style = EmberType.item)
        QuietAction(stringResource(R.string.action_remove_cover), EmberIcons.Close, editor::removeSelected)
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).border(1.2.dp, colors.ink)) {
        Choice(stringResource(R.string.cover_move), !resizing, Modifier.weight(1f)) { resizing = false }
        Choice(stringResource(R.string.cover_size), resizing, Modifier.weight(1f)) { resizing = true }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) {
        Arrow(0f, if (resizing) R.string.cover_narrower else R.string.cover_left) { editor.nudge(-1, 0, resizing) }
        Arrow(90f, if (resizing) R.string.cover_shorter else R.string.cover_up) { editor.nudge(0, -1, resizing) }
        Arrow(-90f, if (resizing) R.string.cover_taller else R.string.cover_down) { editor.nudge(0, 1, resizing) }
        Arrow(180f, if (resizing) R.string.cover_wider else R.string.cover_right) { editor.nudge(1, 0, resizing) }
    }
    Note(stringResource(R.string.cover_adjust_note), Modifier.padding(top = 8.dp))
}

@Composable
private fun Arrow(turn: Float, label: Int, onClick: () -> Unit) =
    IconAction(EmberIcons.Back, stringResource(label), onClick, modifier = Modifier.graphicsLayer { rotationZ = turn })

@Composable
private fun StampTools(editor: PrepareEditor, today: String, onStamped: () -> Unit) {
    val colors = EmberTheme.colors
    val stamp = editor.work.stamp
    var purpose by remember { mutableStateOf(stamp?.purpose.orEmpty()) }
    var date by remember { mutableStateOf(stamp?.date ?: today) }
    // Undo changes the stamp from outside.
    LaunchedEffect(stamp) {
        if (stamp != null && stamp.purpose != purpose.trim()) purpose = stamp.purpose
        if (stamp != null && stamp.date != date.trim()) date = stamp.date
    }
    fun change(kind: String, next: Stamp.() -> Stamp) {
        editor.work.stamp?.let { editor.change(editor.work.copy(stamp = it.next()), kind) }
    }
    LineField(purpose, { text ->
        purpose = text.take(40)
        if (purpose.isNotBlank()) change("purpose") { copy(purpose = purpose.trim()) }
    }, stringResource(R.string.field_purpose), Modifier.padding(top = 18.dp), hint = stringResource(R.string.field_purpose_hint))
    LineField(date, { text ->
        date = text.take(20)
        change("date") { copy(date = date.trim()) }
    }, stringResource(R.string.field_stamp_date), Modifier.padding(top = 14.dp), hint = stringResource(R.string.field_stamp_date_hint))
    if (stamp == null) {
        QuietAction(stringResource(R.string.action_stamp), EmberIcons.Stamp, {
            editor.change(editor.work.copy(stamp = Stamp(purpose.trim(), date.trim(), 0.5f, 0.5f)))
            onStamped()
        }, Modifier.padding(top = 10.dp), purpose.isNotBlank(), if (purpose.isBlank()) colors.inkSoft else colors.accentText)
    } else {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp).height(IntrinsicSize.Min).border(1.2.dp, colors.ink)) {
            Choice(stringResource(R.string.stamp_single), !stamp.repeated, Modifier.weight(1f)) { change("repeat") { copy(repeated = false) } }
            Choice(stringResource(R.string.stamp_repeated), stamp.repeated, Modifier.weight(1f)) { change("repeat") { copy(repeated = true) } }
        }
        val percent = { value: Float -> "${(value * 100).roundToInt()}%" }
        TickSlider(stringResource(R.string.stamp_size), stamp.size, Stamp.SIZES, 0.1f, percent, { change("size") { copy(size = it) } }, editor::seal, Modifier.padding(top = 18.dp))
        TickSlider(stringResource(R.string.stamp_angle), stamp.angle, Stamp.ANGLES, 1f, { "${it.roundToInt()}\u00B0" }, { change("angle") { copy(angle = it) } }, editor::seal, Modifier.padding(top = 10.dp))
        TickSlider(stringResource(R.string.stamp_strength), stamp.strength, Stamp.STRENGTHS, 0.05f, percent, { change("strength") { copy(strength = it) } }, editor::seal, Modifier.padding(top = 10.dp))
        QuietAction(stringResource(R.string.action_remove_stamp), EmberIcons.Close, { editor.change(editor.work.copy(stamp = null)) }, Modifier.padding(top = 4.dp))
    }
    Note(stringResource(R.string.stamp_note), Modifier.padding(top = 14.dp))
}

@Composable
private fun Choice(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = EmberTheme.colors
    Box(
        modifier.fillMaxHeight().background(if (selected) colors.inkBlock else Color.Transparent).selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 8.dp),
        Alignment.Center,
    ) { Text(text, textAlign = TextAlign.Center, color = if (selected) colors.onInkBlock else colors.ink, style = EmberType.note) }
}

@Composable
private fun ToolTab(icon: ImageVector, text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = EmberTheme.colors
    val tint = if (selected) colors.accentText else colors.ink
    Row(
        modifier.selectable(selected, role = Role.Tab, onClick = onClick).heightIn(min = 52.dp),
        Arrangement.Center, Alignment.CenterVertically,
    ) {
        EmberIcon(icon, null, Modifier.padding(end = 11.dp), 21.dp, tint)
        Text(text, color = tint, style = EmberType.item)
    }
}

/** What a finger that went down on the picture is doing. */
private sealed interface Hold {
    data class Draw(val x: Float, val y: Float) : Hold
    data class Resize(val index: Int, val from: Cover, val grip: Grip) : Hold
    data class Move(val index: Int, val from: Cover, val x: Float, val y: Float) : Hold
    data object Stamp : Hold
}

@Composable
private fun Board(picture: Picture, editor: PrepareEditor, tool: Tool, showOriginal: Boolean, stampRound: Int, tallest: Dp, modifier: Modifier) {
    val colors = EmberTheme.colors
    val work = editor.work
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var frame by remember { mutableStateOf(IntSize.Zero) }
    var drawn by remember { mutableStateOf<Cover?>(null) }
    // The falling stamp is an animation. Once it has landed, the picture is the real export.
    var landed by remember(stampRound) { mutableStateOf(stampRound == 0) }
    val small = remember(picture) { picture.fitted(1_400) }
    val shown = remember(small, work, showOriginal, landed) {
        (if (showOriginal) small.bitmap else ImagePreparer.render(small, work.covers, work.stamp.takeIf { landed || it?.repeated == true })).asImageBitmap()
    }
    val label = stringResource(if (showOriginal) R.string.picture_original else R.string.picture_copy)
    val ratio = picture.width / picture.height.toFloat()
    BoxWithConstraints(modifier.fillMaxWidth().background(colors.raised), Alignment.Center) {
        val high = minOf(maxWidth / ratio, tallest, maxWidth / 0.72f)
        Box(
            Modifier.size(high * ratio, high).clipToBounds().onSizeChanged { frame = it }.semantics { contentDescription = label }
                .pointerInput(tool, showOriginal) {
                    fun x(at: Offset) = ((at.x - pan.x) / zoom / size.width).coerceIn(0f, 1f)
                    fun y(at: Offset) = ((at.y - pan.y) / zoom / size.height).coerceIn(0f, 1f)
                    fun held(at: Offset): Hold {
                        if (tool == Tool.Stamp) return Hold.Stamp
                        val index = editor.selected
                        val cover = index?.let { editor.work.covers.getOrNull(it) } ?: return Hold.Draw(x(at), y(at))
                        val reach = 22.dp.toPx() / zoom
                        gripAt(cover, x(at), y(at), reach / size.width, reach / size.height)?.let { return Hold.Resize(index, cover, it) }
                        return if (cover.contains(x(at), y(at))) Hold.Move(index, cover, x(at), y(at)) else Hold.Draw(x(at), y(at))
                    }
                    fun follow(hold: Hold, at: Offset) = when (hold) {
                        is Hold.Draw -> drawn = Cover.between(hold.x, hold.y, x(at), y(at))
                        is Hold.Resize -> editor.move(editor.work.with(hold.index, hold.grip.drag(hold.from, x(at), y(at))))
                        is Hold.Move -> editor.move(editor.work.with(hold.index, hold.from.movedBy(x(at) - hold.x, y(at) - hold.y)))
                        Hold.Stamp -> editor.move(editor.work.copy(stamp = editor.work.stamp?.copy(x = x(at), y = y(at))))
                    }
                    fun finish(hold: Hold) {
                        val cover = drawn
                        drawn = null
                        if (hold !is Hold.Draw) return editor.change(editor.work)
                        val large = cover != null && (cover.right - cover.left) * size.width * zoom > 6.dp.toPx() && (cover.bottom - cover.top) * size.height * zoom > 3.dp.toPx()
                        if (large) editor.addCover(cover) else editor.selected = null
                    }
                    fun tap(at: Offset) {
                        if (tool == Tool.Stamp) {
                            editor.work.stamp?.let { editor.change(editor.work.copy(stamp = it.copy(x = x(at), y = y(at)))) }
                        } else {
                            editor.selected = editor.work.covers.indexOfLast { it.contains(x(at), y(at)) }.takeIf { it >= 0 }
                        }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var hold: Hold? = null
                        var looking = false
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) {
                                // Two fingers look closer. Whatever the first one had begun is dropped.
                                looking = true
                                hold = null
                                drawn = null
                                editor.forgetMove()
                                val centre = event.calculateCentroid()
                                val next = (zoom * event.calculateZoom()).coerceIn(1f, 8f)
                                if (centre != Offset.Unspecified) pan = kept(centre - (centre - pan) * (next / zoom) + event.calculatePan(), next, size)
                                zoom = next
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            if (looking) {
                                event.changes.forEach { it.consume() }
                                if (event.changes.none { it.pressed }) break
                                continue
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (showOriginal || change.isConsumed) {
                                if (change.pressed) continue else break
                            }
                            // From where the finger went down, not from where Android recognised a drag:
                            // the difference is a few characters that would stay readable.
                            if (hold == null && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) hold = held(down.position)
                            hold?.let {
                                change.consume()
                                follow(it, change.position)
                            }
                            if (!change.pressed) {
                                hold?.let(::finish) ?: tap(down.position)
                                break
                            }
                        }
                        // A gesture that Android took away leaves nothing half done.
                        drawn = null
                        editor.forgetMove()
                    }
                },
        ) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = zoom
                    scaleY = zoom
                    translationX = pan.x
                    translationY = pan.y
                },
            ) {
                Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                val stamp = work.stamp
                if (stamp != null && !stamp.repeated && !showOriginal && !landed) {
                    key(stampRound) {
                        PurposeStamp(
                            stamp.purpose, stamp.date, onLanded = { landed = true },
                            modifier = Modifier.layout { measurable, constraints ->
                                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                                layout(constraints.maxWidth, constraints.maxHeight) {
                                    placeable.place(
                                        (stamp.x * constraints.maxWidth - placeable.width / 2f).toInt().coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0)),
                                        (stamp.y * constraints.maxHeight - placeable.height / 2f).toInt().coerceIn(0, (constraints.maxHeight - placeable.height).coerceAtLeast(0)),
                                    )
                                }
                            },
                        )
                    }
                }
            }
            val mark = editor.selected?.let { work.covers.getOrNull(it) }?.takeIf { tool == Tool.Cover && !showOriginal }
            Spacer(
                Modifier.fillMaxSize().drawBehind {
                    fun place(cover: Cover) = Rect(
                        pan.x + cover.left * size.width * zoom, pan.y + cover.top * size.height * zoom,
                        pan.x + cover.right * size.width * zoom, pan.y + cover.bottom * size.height * zoom,
                    )
                    drawn?.let { place(it) }?.let { drawRect(Color.Black, it.topLeft, it.size) }
                    mark?.let(::place)?.let { box ->
                        drawRect(colors.vermilion, box.topLeft, box.size, style = Stroke(2.dp.toPx()))
                        val knob = 9.dp.toPx()
                        for (corner in listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight)) {
                            drawRect(Color.White, corner - Offset(knob / 2, knob / 2), Size(knob, knob))
                            drawRect(colors.vermilion, corner - Offset(knob / 2, knob / 2), Size(knob, knob), style = Stroke(2.dp.toPx()))
                        }
                    }
                },
            )
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        // With large text there is only room for the button, which does the same.
        if (LocalDensity.current.fontScale <= 1.3f) Note(stringResource(R.string.prepare_zoom_note))
        val next = if (zoom < 1.9f) 2f else if (zoom < 3.9f) 4f else 1f
        TextAction(if (next == 1f) stringResource(R.string.action_show_all) else stringResource(R.string.action_zoom, next.toInt()), {
            val target = editor.selected?.let { work.covers.getOrNull(it) }
            val x = target?.let { (it.left + it.right) / 2 } ?: 0.5f
            val y = target?.let { (it.top + it.bottom) / 2 } ?: 0.5f
            pan = kept(Offset(frame.width * (0.5f - x * next), frame.height * (0.5f - y * next)), next, frame)
            zoom = next
        })
    }
}

/** The picture may not be pushed away from its frame. */
private fun kept(pan: Offset, zoom: Float, size: IntSize) =
    Offset(pan.x.coerceIn(size.width * (1 - zoom), 0f), pan.y.coerceIn(size.height * (1 - zoom), 0f))
