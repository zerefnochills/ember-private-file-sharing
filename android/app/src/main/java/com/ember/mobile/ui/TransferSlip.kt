package com.ember.mobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ember.mobile.DropState
import com.ember.mobile.R
import com.ember.mobile.ui.screens.UiTransfer
import com.ember.mobile.ui.screens.shortState

private val STUB = 72.dp

/**
 * One transfer as a small receipt. Its form follows what is known:
 * - running: whole, with the time that is left
 * - opening confirmed: torn along the perforation, and only then
 * - expired: faded, like old thermal paper
 * - cancelled: stamped
 * - opening never confirmed, or gone without a reason: whole, with a broken outline
 */
@Composable
fun TransferSlip(transfer: UiTransfer, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = EmberTheme.colors
    val state = transfer.state
    val torn = state == DropState.Opened
    val faded = state == DropState.Expired
    val unsure = state == DropState.OpeningLapsed || state == DropState.GoneUnexplained
    val apart = remember { Animatable(if (torn) 1f else 0f) }
    LaunchedEffect(torn) { apart.animateTo(if (torn) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 170f)) }
    val pull = apart.value
    val look = SlipLook(
        fill = if (faded) colors.surface.copy(alpha = 0.45f) else colors.surface,
        edge = if (faded) colors.hairline.copy(alpha = 0.7f) else if (unsure) colors.rule else if (colors.isDark) colors.edge else colors.rule.copy(alpha = 0.55f),
        dashed = unsure,
        shadow = !colors.isDark && !faded,
    )
    val roomy = LocalDensity.current.fontScale <= 1.3f
    Row(modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).height(IntrinsicSize.Min).heightIn(min = 84.dp)) {
        Box(
            Modifier.width(STUB).fillMaxHeight().graphicsLayer {
                translationX = -pull * 3.dp.toPx()
                rotationZ = -pull * 2.6f
            }.slip(look, stub = true, torn = pull > 0f),
            Alignment.Center,
        ) { Thumb(transfer.name, transfer.picture, Modifier.alpha(if (faded) 0.42f else 1f), 48.dp) }
        Row(
            Modifier.weight(1f).fillMaxHeight().graphicsLayer {
                translationX = pull * 5.dp.toPx()
                rotationZ = pull * 0.5f
            }.slip(look, stub = false, torn = pull > 0f).padding(start = 14.dp, end = 16.dp, top = 15.dp, bottom = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val stamped = state == DropState.Revoked
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        transfer.name, Modifier.weight(1f), if (faded) colors.inkSoft else colors.ink,
                        style = EmberType.item, maxLines = if (roomy) 1 else 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (roomy && !stamped) SlipState(transfer)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state == DropState.Opening) {
                        Text(stringResource(shortState(state)), Modifier.weight(1f), colors.ink, style = EmberType.label)
                    } else {
                        Fact(transfer.facts, Modifier.weight(1f))
                    }
                    if (roomy && state.isOver && !stamped) transfer.endedAt?.let { Fact(it) }
                }
                if (!roomy && !stamped) Row(verticalAlignment = Alignment.CenterVertically) { SlipState(transfer) }
                if (!roomy && stamped) Cancelled()
            }
            if (roomy && stamped) Cancelled()
        }
    }
}

@Composable
private fun Cancelled() {
    val colors = EmberTheme.colors
    Box(Modifier.padding(start = 4.dp).graphicsLayer { rotationZ = -6f }.border(1.8.dp, colors.accentText).padding(2.5.dp).border(0.8.dp, colors.accentText).padding(horizontal = 5.dp, vertical = 3.dp)) {
        Text(stringResource(R.string.stamp_taken_back), color = colors.accentText, style = EmberType.label.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold))
    }
}

/** The state in words. Colour and shape only repeat it. */
@Composable
private fun SlipState(transfer: UiTransfer) {
    val colors = EmberTheme.colors
    if (transfer.state.isOver) {
        Text(stringResource(shortState(transfer.state)), Modifier.padding(start = 8.dp), if (transfer.state == DropState.Opened) colors.ink else colors.inkSoft, style = EmberType.label)
        return
    }
    transfer.left?.let {
        TimeRing(transfer.fractionLeft, Modifier.padding(start = 6.dp, end = 7.dp))
        Fact(it, color = colors.accentText)
    }
}

private class SlipLook(val fill: Color, val edge: Color, val dashed: Boolean, val shadow: Boolean)

private fun Modifier.slip(look: SlipLook, stub: Boolean, torn: Boolean) = drawBehind {
    val path = if (stub) stubPath(size, 5.dp.toPx(), if (torn) 1.8.dp.toPx() else 0f) else bodyPath(size, 5.dp.toPx(), if (torn) 1.8.dp.toPx() else 0f)
    if (look.shadow) for (i in 1..3) translate(0f, i * 1.1.dp.toPx()) { drawPath(path, Color.Black.copy(alpha = 0.03f)) }
    drawPath(path, look.fill)
    drawPath(path, look.edge, style = Stroke(1.dp.toPx(), pathEffect = if (look.dashed) dash(4.dp, 3.dp) else null))
    if (!stub && !torn) {
        // Both halves draw their edge here; paper over it, then perforate.
        drawLine(look.fill.copy(alpha = 1f), Offset(0f, 6.dp.toPx()), Offset(0f, size.height - 6.dp.toPx()), 2.4.dp.toPx())
        drawLine(look.edge.copy(alpha = 1f), Offset(0f, 9.dp.toPx()), Offset(0f, size.height - 8.dp.toPx()), 1.1.dp.toPx(), pathEffect = dash(4.dp, 4.dp))
    }
}

private fun DrawScope.dash(on: Dp, off: Dp) = PathEffect.dashPathEffect(floatArrayOf(on.toPx(), off.toPx()))

private fun stubPath(size: Size, notch: Float, rag: Float) = Path().apply {
    lineTo(size.width - notch, 0f)
    quadraticTo(size.width - notch, notch, size.width, notch)
    edge(size.width, notch, size.height - notch, rag)
    quadraticTo(size.width - notch, size.height - notch, size.width - notch, size.height)
    lineTo(0f, size.height)
    close()
}

private fun bodyPath(size: Size, notch: Float, rag: Float) = Path().apply {
    moveTo(0f, notch)
    quadraticTo(notch, notch, notch, 0f)
    val depth = notch * 0.8f
    lineTo(size.width - depth, 0f)
    // Cut teeth on the outer edge, as on the full receipt.
    val teeth = (size.height / (notch * 1.7f)).toInt().coerceAtLeast(4)
    val step = size.height / teeth
    for (i in 0 until teeth) {
        lineTo(size.width, step * (i + 0.5f))
        lineTo(size.width - depth, step * (i + 1))
    }
    lineTo(notch, size.height)
    quadraticTo(notch, size.height - notch, 0f, size.height - notch)
    edge(0f, size.height - notch, notch, rag)
    close()
}

/** Straight when whole, uneven when torn. Both halves use the same unevenness. */
private fun Path.edge(x: Float, from: Float, to: Float, rag: Float) {
    if (rag > 0f) {
        val steps = 18
        val down = to > from
        for (i in 1 until steps) {
            val wave = kotlin.math.sin((if (down) i else steps - i) * 12.9898) * 43_758.5
            lineTo(x + ((wave - kotlin.math.floor(wave)) * 2 - 1).toFloat() * rag, from + (to - from) * i / steps)
        }
    }
    lineTo(x, to)
}
