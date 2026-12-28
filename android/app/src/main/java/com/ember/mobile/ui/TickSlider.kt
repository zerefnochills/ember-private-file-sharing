package com.ember.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** A value on a short scale, in the manner of the expiry ruler. [onDone] is called when the finger lifts. */
@Composable
fun TickSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    text: (Float) -> String,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EmberTheme.colors
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val steps = ((range.endInclusive - range.start) / step).roundToInt()

    fun select(index: Int) {
        val next = (range.start + index.coerceIn(0, steps) * step).coerceIn(range)
        if (next != current) change(next)
    }

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = EmberType.body)
            Fact(text(value), color = colors.accentText)
        }
        Canvas(
            Modifier.fillMaxWidth().height(48.dp).pointerInput(range, steps) {
                fun at(x: Float) = (x / size.width * steps).roundToInt()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { touch, _ -> touch.consume() }
                    if (start == null) {
                        val last = currentEvent.changes.firstOrNull { it.id == down.id }
                        val still = last != null && (last.position - down.position).getDistance() < viewConfiguration.touchSlop
                        if (still && !last.pressed && !last.isConsumed) select(at(last.position.x))
                    } else {
                        select(at(start.position.x))
                        horizontalDrag(start.id) { touch ->
                            touch.consume()
                            select(at(touch.position.x))
                        }
                    }
                    done()
                }
            }.clearAndSetSemantics {
                contentDescription = label
                stateDescription = text(value)
                progressBarRangeInfo = ProgressBarRangeInfo(value, range, steps - 1)
                setProgress { wanted ->
                    select(((wanted - range.start) / step).roundToInt())
                    done()
                    true
                }
            },
        ) {
            val share = (value - range.start) / (range.endInclusive - range.start)
            val middle = size.height / 2
            val ticks = 30
            for (tick in 0..ticks) {
                val x = size.width * tick / ticks
                val half = if (tick % 15 == 0) 9.dp.toPx() else 5.dp.toPx()
                drawLine(if (tick <= share * ticks) colors.vermilion else colors.ink, Offset(x, middle - half), Offset(x, middle + half), 1.2.dp.toPx())
            }
            drawLine(colors.vermilion, Offset(size.width * share, middle - 15.dp.toPx()), Offset(size.width * share, middle + 15.dp.toPx()), 2.6.dp.toPx())
        }
    }
}
