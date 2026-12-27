package com.ember.mobile.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.ember.mobile.MAX_DROP_MINUTES
import com.ember.mobile.R
import kotlin.math.roundToInt

const val RULER_STEP_MINUTES = 30
private const val FIRST = 60
private const val STEPS = (MAX_DROP_MINUTES - FIRST) / RULER_STEP_MINUTES

/** Words for a length of time, such as "6 hours" or "2 h 30 min". */
@Composable
fun durationText(minutes: Int): String {
    val resources = LocalResources.current
    val hours = minutes / 60
    return if (minutes % 60 == 0) {
        resources.getQuantityString(R.plurals.hours, hours, hours)
    } else {
        resources.getString(R.string.hours_minutes, hours, minutes % 60)
    }
}

/**
 * Chooses how long a transfer lasts, from 1 to 12 hours in half-hour steps. Each step ticks
 * under the finger, and full hours tick harder.
 */
@Composable
fun ExpiryRuler(label: String, minutes: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = EmberTheme.colors
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(minutes)
    val change by rememberUpdatedState(onChange)
    val words = durationText(minutes)
    val step = (minutes - FIRST) / RULER_STEP_MINUTES.toFloat()
    // Stiff and critically damped: an instrument, not a toy.
    val needle by animateFloatAsState(step, spring(dampingRatio = 1f, stiffness = 1_400f), label = "needle")
    var held by remember { mutableStateOf(false) }
    val grip by animateFloatAsState(if (held) 1f else 0f, tween(120), label = "grip")
    val measurer = rememberTextMeasurer()

    fun select(target: Int) {
        val next = target.coerceIn(FIRST, MAX_DROP_MINUTES)
        if (next == current) return
        haptics.performHapticFeedback(if (next % 60 == 0) HapticFeedbackType.SegmentTick else HapticFeedbackType.SegmentFrequentTick)
        change(next)
    }

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = EmberType.title)
            Text(words, color = colors.vermilion, style = EmberType.title)
        }
        Canvas(
            Modifier.fillMaxWidth().padding(top = 12.dp).height(80.dp)
                .then(
                    if (!enabled) Modifier else Modifier.pointerInput(Unit) {
                        fun at(x: Float): Int {
                            val inset = INSET.toPx()
                            val index = ((x - inset) / (size.width - inset * 2) * STEPS).roundToInt()
                            return FIRST + index * RULER_STEP_MINUTES
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            held = true
                            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { touch, _ -> touch.consume() }
                            if (start == null) {
                                // A lifted finger is a tap; a consumed pointer means the page is scrolling.
                                val last = currentEvent.changes.firstOrNull { it.id == down.id }
                                // A slow phone can report a swipe as only a start and an end. That is not a tap.
                                val still = last != null && (last.position - down.position).getDistance() < viewConfiguration.touchSlop
                                if (still && !last.pressed && !last.isConsumed) select(at(last.position.x))
                            } else {
                                select(at(start.position.x))
                                horizontalDrag(start.id) { touch ->
                                    touch.consume()
                                    select(at(touch.position.x))
                                }
                            }
                            held = false
                        }
                    },
                )
                .clearAndSetSemantics {
                    contentDescription = label
                    stateDescription = words
                    if (enabled) {
                        progressBarRangeInfo = ProgressBarRangeInfo(step, 0f..STEPS.toFloat(), STEPS - 1)
                        setProgress { value ->
                            select(FIRST + value.roundToInt() * RULER_STEP_MINUTES)
                            true
                        }
                    }
                },
        ) {
            val inset = INSET.toPx()
            val gap = (size.width - inset * 2) / STEPS
            val top = 18.dp.toPx()
            val short = 11.dp.toPx()
            val long = 23.dp.toPx()
            val thin = 1.2.dp.toPx()
            for (index in -1..STEPS) {
                val x = inset + gap * index
                if (x < 0f) continue
                val marked = index == 0 || index == STEPS || index == 10
                // Under a finger, the ticks beside the needle rise a little, like a lens over a scale.
                val near = (1f - kotlin.math.abs(index - needle) / 3f).coerceAtLeast(0f)
                val lift = grip * near * near * 7.dp.toPx()
                drawLine(
                    if (index <= needle) colors.vermilion else colors.ink,
                    Offset(x, top - lift), Offset(x, top + if (marked) long else short), thin,
                )
            }
            val x = inset + gap * needle
            drawLine(colors.vermilion, Offset(x, (2f - 2f * grip).dp.toPx()), Offset(x, top + long), (2.4f + grip).dp.toPx())

            val style = EmberType.fact.copy(color = colors.ink)
            listOf(0 to "1h", 10 to "6h", STEPS to "12h").forEach { (index, text) ->
                val layout = measurer.measure(text, style)
                val left = (inset + gap * index - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
                drawText(layout, topLeft = Offset(left, top + long + 8.dp.toPx()))
            }
        }
    }
}

private val INSET = 14.dp
