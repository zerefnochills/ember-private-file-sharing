package com.ember.mobile.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ember.mobile.ConfirmDialog
import com.ember.mobile.Cover
import com.ember.mobile.ImagePreparer
import com.ember.mobile.R
import com.ember.mobile.Stamp
import com.ember.mobile.ui.BackBar
import com.ember.mobile.ui.BlockButton
import com.ember.mobile.ui.ButtonStyle
import com.ember.mobile.ui.EmberIcon
import com.ember.mobile.ui.EmberIcons
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.EmberType
import com.ember.mobile.ui.Fact
import com.ember.mobile.ui.IconAction
import com.ember.mobile.ui.LineField
import com.ember.mobile.ui.Note
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Page
import com.ember.mobile.ui.PurposeStamp
import com.ember.mobile.ui.QuietAction
import com.ember.mobile.ui.Rule

private enum class Tool { Cover, Stamp }

/** What the person did to one picture. */
data class Preparation(val covers: List<Cover> = emptyList(), val stamp: Stamp? = null) {
    val isEmpty: Boolean get() = covers.isEmpty() && stamp == null
}

/**
 * Cover and Stamp. Drag over the picture to cover, tap a cover to remove it. "What they get"
 * shows the exported copy itself, not an imitation of it.
 */
@Composable
fun PrepareScreen(
    picture: Bitmap,
    start: Preparation,
    today: String,
    notice: Notice?,
    onBack: () -> Unit,
    onUse: (Preparation) -> Unit,
) {
    val colors = EmberTheme.colors
    var tool by remember { mutableStateOf(Tool.Cover) }
    var work by remember { mutableStateOf(start) }
    var showOriginal by remember { mutableStateOf(false) }
    var purpose by remember { mutableStateOf(start.stamp?.purpose.orEmpty()) }
    var stampRound by remember { mutableStateOf(0) }
    var leaving by remember { mutableStateOf(false) }
    // Going back sends the picture as it was. Nobody should find that out afterwards.
    val leave = { if (work != start) leaving = true else onBack() }
    BackHandler { leave() }
    if (leaving) {
        ConfirmDialog(
            stringResource(R.string.ask_covers_title), stringResource(R.string.ask_covers_note), stringResource(R.string.action_discard),
            stringResource(R.string.action_keep_editing), onConfirm = onBack, onDismiss = { leaving = false },
        )
    }
    val codes = remember(picture, work.covers) { ImagePreparer.uncoveredCodes(picture, work.covers) }

    Page(
        bar = {
            BackBar(stringResource(R.string.prepare_title), leave) {
                if (!work.isEmpty) {
                    IconAction(EmberIcons.TakeBack, stringResource(R.string.action_undo), {
                        work = if (work.stamp != null && tool == Tool.Stamp) work.copy(stamp = null) else work.copy(covers = work.covers.dropLast(1))
                    })
                }
            }
        },
        notice = notice,
        actions = {
            BlockButton(stringResource(R.string.action_use_copy), { onUse(work) }, style = ButtonStyle.Vermilion, enabled = !work.isEmpty)
        },
    ) {
        Row(Modifier.fillMaxWidth().border(1.2.dp, colors.ink)) {
            Choice(stringResource(R.string.prepare_after), !showOriginal, Modifier.weight(1f)) { showOriginal = false }
            Choice(stringResource(R.string.prepare_before), showOriginal, Modifier.weight(1f)) { showOriginal = true }
        }
        Canvas(picture, work, tool, showOriginal, stampRound, { work = it }, Modifier.padding(top = 14.dp))
        if (codes.isNotEmpty() && !showOriginal) {
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                EmberIcon(EmberIcons.Alert, null, Modifier.padding(end = 10.dp), 20.dp, colors.accentText)
                Note(stringResource(R.string.prepare_code_warning), Modifier.weight(1f), colors.ink)
                QuietAction(stringResource(R.string.action_cover_code), EmberIcons.Cover, { work = work.copy(covers = work.covers + codes) }, Modifier.padding(start = 8.dp))
            }
        }
        Rule(colors.rule, Modifier.padding(top = 16.dp))
        Row {
            ToolTab(EmberIcons.Cover, stringResource(R.string.tool_cover), tool == Tool.Cover, Modifier.weight(1f)) { tool = Tool.Cover }
            ToolTab(EmberIcons.Stamp, stringResource(R.string.tool_stamp), tool == Tool.Stamp, Modifier.weight(1f)) { tool = Tool.Stamp }
        }
        Rule()
        if (tool == Tool.Cover) {
            Note(
                if (work.covers.isEmpty()) stringResource(R.string.cover_hint) else pluralStringResource(R.plurals.cover_count, work.covers.size, work.covers.size),
                Modifier.padding(top = 18.dp), colors.ink,
            )
            Note(stringResource(R.string.cover_note), Modifier.padding(top = 8.dp))
        } else {
            Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.Bottom) {
                LineField(purpose, { purpose = it.take(40) }, stringResource(R.string.field_purpose), Modifier.weight(1f), hint = stringResource(R.string.field_purpose_hint))
                QuietAction(stringResource(R.string.action_stamp), EmberIcons.Stamp, {
                    val at = work.stamp
                    work = work.copy(stamp = Stamp(purpose.trim(), today, at?.x ?: 0.5f, at?.y ?: 0.5f))
                    stampRound++
                }, Modifier.padding(start = 14.dp), purpose.isNotBlank(), if (purpose.isBlank()) colors.inkSoft else colors.accentText)
            }
            Note(stringResource(R.string.stamp_note), Modifier.padding(top = 14.dp))
        }
    }
}

@Composable
private fun Choice(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = EmberTheme.colors
    Box(
        modifier.background(if (selected) colors.inkBlock else Color.Transparent).selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp),
        Alignment.Center,
    ) { Text(text, color = if (selected) colors.onInkBlock else colors.ink, style = EmberType.note) }
}

@Composable
private fun ToolTab(icon: ImageVector, text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = EmberTheme.colors
    val tint = if (selected) colors.accentText else colors.ink
    Row(
        modifier.selectable(selected, role = Role.Tab, onClick = onClick).heightIn(min = 52.dp),
        androidx.compose.foundation.layout.Arrangement.Center, Alignment.CenterVertically,
    ) {
        EmberIcon(icon, null, Modifier.padding(end = 11.dp), 21.dp, tint)
        Text(text, color = tint, style = EmberType.item)
    }
}

@Composable
private fun Canvas(
    picture: Bitmap,
    work: Preparation,
    tool: Tool,
    showOriginal: Boolean,
    stampRound: Int,
    onWork: (Preparation) -> Unit,
    modifier: Modifier,
) {
    val current by rememberUpdatedState(work)
    val report by rememberUpdatedState(onWork)
    var from by remember { mutableStateOf<Offset?>(null) }
    var to by remember { mutableStateOf(Offset.Zero) }
    // The falling stamp is an animation. Once it has landed, the picture is the real export.
    var landed by remember(stampRound) { mutableStateOf(stampRound == 0) }
    val small = remember(picture) {
        val scale = minOf(1f, 1_000f / maxOf(picture.width, picture.height))
        Bitmap.createScaledBitmap(picture, (picture.width * scale).toInt().coerceAtLeast(1), (picture.height * scale).toInt().coerceAtLeast(1), true)
    }
    val shown = remember(small, work, showOriginal, landed) {
        (if (showOriginal) small else ImagePreparer.render(small, work.covers, work.stamp.takeIf { landed })).asImageBitmap()
    }
    val label = stringResource(if (showOriginal) R.string.picture_original else R.string.picture_copy)
    Box(
        modifier.fillMaxWidth().aspectRatio((picture.width / picture.height.toFloat()).coerceAtLeast(0.8f)).background(EmberTheme.colors.raised),
        Alignment.Center,
    ) {
        Box(
            Modifier.aspectRatio(picture.width / picture.height.toFloat()).semantics { contentDescription = label }
                .then(
                    if (showOriginal) Modifier else Modifier
                        .pointerInput(tool) {
                            detectTapGestures { at ->
                                val x = at.x / size.width
                                val y = at.y / size.height
                                report(
                                    if (tool == Tool.Cover) current.copy(covers = current.covers.filterNot { it.contains(x, y) }) else current.copy(stamp = current.stamp?.copy(x = x, y = y)),
                                )
                            }
                        }
                        .pointerInput(tool) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                val moved = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                                // From where the finger went down, not from where Android recognised a drag.
                                // The difference is a few characters that would stay readable.
                                val start = down.position
                                fun follow(change: PointerInputChange) {
                                    change.consume()
                                    to = change.position
                                    if (tool == Tool.Stamp) {
                                        report(current.copy(stamp = current.stamp?.copy(x = (to.x / size.width).coerceIn(0f, 1f), y = (to.y / size.height).coerceIn(0f, 1f))))
                                    }
                                }
                                follow(moved)
                                from = start
                                val finished = drag(moved.id, ::follow)
                                // Up to where the finger lifted, which a slow phone may not report as a move.
                                if (finished) currentEvent.changes.firstOrNull { !it.pressed }?.let(::follow)
                                from = null
                                if (finished && tool == Tool.Cover) {
                                    val cover = Cover.between(start.x / size.width, start.y / size.height, to.x / size.width, to.y / size.height)
                                    if (cover.right - cover.left > 0.015f && cover.bottom - cover.top > 0.01f) report(current.copy(covers = current.covers + cover))
                                }
                            }
                        },
                ),
        ) {
            Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            val start = from
            if (tool == Tool.Cover && start != null) {
                val density = androidx.compose.ui.platform.LocalDensity.current
                with(density) {
                    Box(
                        Modifier.offset(minOf(start.x, to.x).toDp(), minOf(start.y, to.y).toDp())
                            .size(kotlin.math.abs(to.x - start.x).toDp(), kotlin.math.abs(to.y - start.y).toDp()).background(Color.Black),
                    )
                }
            }
            val stamp = work.stamp
            if (stamp != null && !showOriginal && !landed) {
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
    }
}
