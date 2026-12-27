package com.ember.mobile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** A drop lives for 12 hours at most, so one match stands for each hour. */
const val MAX_DROP_HOURS = 12

fun hoursLeft(expiresAtSeconds: Long, nowSeconds: Long): Int =
    ((expiresAtSeconds - nowSeconds).coerceAtLeast(0) + 3_599)
        .div(3_600).coerceAtMost(MAX_DROP_HOURS.toLong()).toInt()

/**
 * Shows [hours] whole matches out of 12; the others are burnt. With [onSelect],
 * tapping or dragging along the row chooses how many hours a drop lasts.
 */
@Composable
fun Matches(hours: Int, modifier: Modifier = Modifier, onSelect: ((Int) -> Unit)? = null) {
    val resources = LocalResources.current
    val label = resources.getString(if (onSelect != null) R.string.matches_choose else R.string.matches_left)
    val state = resources.getQuantityString(R.plurals.hours, hours, hours)
    val select by rememberUpdatedState(onSelect)
    val whole by animateFloatAsState(hours.toFloat(), tween(durationMillis = 350), label = "matches")

    val gestures = if (onSelect == null) Modifier else Modifier.pointerInput(Unit) {
        fun hourAt(x: Float) = (x / size.width * MAX_DROP_HOURS).toInt().plus(1).coerceIn(1, MAX_DROP_HOURS)
        awaitEachGesture {
            val down = awaitFirstDown()
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            if (start == null) {
                // A lifted finger is a tap; a consumed pointer means the page is scrolling.
                val last = currentEvent.changes.firstOrNull { it.id == down.id }
                if (last != null && !last.pressed && !last.isConsumed) select?.invoke(hourAt(last.position.x))
            } else {
                select?.invoke(hourAt(start.position.x))
                horizontalDrag(start.id) { change ->
                    change.consume()
                    select?.invoke(hourAt(change.position.x))
                }
            }
        }
    }

    Canvas(
        modifier
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .height(72.dp)
            .then(gestures)
            .clearAndSetSemantics {
                contentDescription = label
                stateDescription = state
                if (onSelect != null) {
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        hours.toFloat(), 1f..MAX_DROP_HOURS.toFloat(), MAX_DROP_HOURS - 2,
                    )
                    setProgress { value ->
                        onSelect(value.roundToInt().coerceIn(1, MAX_DROP_HOURS))
                        true
                    }
                }
            },
    ) {
        val slot = size.width / MAX_DROP_HOURS
        repeat(MAX_DROP_HOURS) { index ->
            val centre = slot * (index + 0.5f)
            val visible = (whole - index).coerceIn(0f, 1f)
            drawBurntMatch(centre, 0.42f * (1f - visible))
            drawWholeMatch(centre, visible)
        }
    }
}

private fun DrawScope.drawWholeMatch(centre: Float, alpha: Float) {
    if (alpha == 0f) return
    val stick = 3.5.dp.toPx()
    val head = Size(9.dp.toPx(), 15.dp.toPx())
    drawRoundRect(
        MatchStick,
        Offset(centre - stick / 2, head.height * 0.7f),
        Size(stick, size.height - head.height * 0.7f),
        CornerRadius(0.5.dp.toPx()),
        alpha = alpha,
    )
    drawOval(MatchRed, Offset(centre - head.width / 2, 0f), head, alpha = alpha)
}

private fun DrawScope.drawBurntMatch(centre: Float, alpha: Float) {
    if (alpha == 0f) return
    val bend = 3.dp.toPx()
    val path = Path().apply {
        moveTo(centre, size.height - 1.dp.toPx())
        lineTo(centre, size.height * 0.55f)
        cubicTo(centre, size.height * 0.4f, centre + bend * 1.4f, size.height * 0.4f, centre + bend, size.height * 0.28f)
    }
    drawPath(path, Indigo, alpha = alpha, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
}
