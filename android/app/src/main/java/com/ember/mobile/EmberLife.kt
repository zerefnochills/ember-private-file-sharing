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
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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

/** A drop lives for 12 hours at most. */
const val MAX_DROP_HOURS = 12

fun hoursLeft(expiresAtSeconds: Long, nowSeconds: Long): Int =
    ((expiresAtSeconds - nowSeconds).coerceAtLeast(0) + 3_599)
        .div(3_600).coerceAtMost(MAX_DROP_HOURS.toLong()).toInt()

/**
 * Twelve pills, one for each hour a drop can last; [hours] of them are lit. With
 * [onSelect], tapping or dragging along the row chooses how long a drop lasts.
 */
@Composable
fun HourStrip(hours: Int, modifier: Modifier = Modifier, onSelect: ((Int) -> Unit)? = null) {
    val resources = LocalResources.current
    val label = resources.getString(if (onSelect != null) R.string.hours_choose else R.string.hours_left)
    val state = resources.getQuantityString(R.plurals.hours, hours, hours)
    val select by rememberUpdatedState(onSelect)
    val lit by animateFloatAsState(hours.toFloat(), tween(durationMillis = 350), label = "hours")

    val unlit = LocalContentColor.current
    val choosing = onSelect != null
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
            .height(if (onSelect != null) 48.dp else 14.dp)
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
        val gap = 5.dp.toPx()
        val height = if (choosing) 34.dp.toPx() else size.height
        val pill = Size(slot - gap, height)
        val corner = CornerRadius(pill.width / 2)
        repeat(MAX_DROP_HOURS) { index ->
            val topLeft = Offset(slot * index + gap / 2, (size.height - height) / 2)
            drawRoundRect(unlit, topLeft, pill, corner, alpha = 0.22f)
            drawRoundRect(Flame, topLeft, pill, corner, alpha = (lit - index).coerceIn(0f, 1f))
        }
    }
}
