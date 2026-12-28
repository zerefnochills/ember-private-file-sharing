package com.ember.mobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val NOTCH = 7.dp

/** Upper part of a ticket: half a notch at each lower corner, or a torn edge. */
private class StubShape(val torn: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Generic(
        Path().apply {
            val r = with(density) { NOTCH.toPx() }
            lineTo(size.width, 0f)
            lineTo(size.width, size.height - r)
            quadraticTo(size.width - r, size.height - r, size.width - r, size.height)
            if (torn) ragged(size.width - r, r, size.height, with(density) { 2.2.dp.toPx() }) else lineTo(r, size.height)
            quadraticTo(r, size.height - r, 0f, size.height - r)
            close()
        },
    )
}

/** Lower part: matching notches above, cut teeth below. */
private class BodyShape(val torn: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Generic(
        Path().apply {
            val r = with(density) { NOTCH.toPx() }
            val tooth = with(density) { 11.dp.toPx() }
            val depth = with(density) { 6.dp.toPx() }
            moveTo(0f, r)
            quadraticTo(r, r, r, 0f)
            if (torn) ragged(r, size.width - r, 0f, with(density) { 2.2.dp.toPx() }) else lineTo(size.width - r, 0f)
            quadraticTo(size.width - r, r, size.width, r)
            lineTo(size.width, size.height - depth)
            val count = (size.width / tooth).roundToInt()
            val step = size.width / count
            for (i in 0 until count) {
                lineTo(size.width - step * (i + 0.5f), size.height)
                lineTo(size.width - step * (i + 1), size.height - depth)
            }
            close()
        },
    )
}

/** A paper tear: uneven, and the same every time so both halves match. */
private fun Path.ragged(from: Float, to: Float, y: Float, amount: Float) {
    val steps = 64
    for (i in 1 until steps) {
        val wave = kotlin.math.sin(i * 12.9898) * 43_758.5
        val noise = ((wave - kotlin.math.floor(wave)) * 2 - 1).toFloat()
        lineTo(from + (to - from) * i / steps, y + noise * amount)
    }
    lineTo(to, y)
}

/**
 * A transfer ticket. [torn] must be true only when the recipient's app has confirmed the
 * opening. The two halves then come apart along the perforation. Set [onPaper] when the
 * ticket lies on a paper-coloured screen, where it needs an edge to be seen.
 */
@Composable
fun Ticket(torn: Boolean, modifier: Modifier = Modifier, onPaper: Boolean = false, stub: @Composable () -> Unit, body: @Composable () -> Unit) {
    val colors = EmberTheme.colors
    val haptics = LocalHapticFeedback.current
    // Paper tears from one side: the stub first turns about its far corner, then comes free.
    val turn = remember { Animatable(if (torn) 1f else 0f) }
    val free = remember { Animatable(if (torn) 1f else 0f) }
    LaunchedEffect(torn) {
        if (torn && turn.value == 0f) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            launch {
                turn.animateTo(0.16f, tween(170, easing = LinearOutSlowInEasing))
                turn.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
            }
            delay(400)
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            free.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 210f))
        } else if (!torn) {
            turn.snapTo(0f)
            free.snapTo(0f)
        }
    }
    val swing = turn.value
    val away = free.value
    val fill = if (onPaper && !colors.isDark) colors.raised else colors.ticket
    val edge = if (onPaper && !colors.isDark) colors.rule.copy(alpha = 0.75f) else null
    CompositionLocalProvider(LocalContentColor provides colors.ticketInk) {
        Column(modifier) {
            Box(
                Modifier.fillMaxWidth()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.97f, 1f)
                        rotationZ = swing * 3.4f
                        translationY = -away * 11.dp.toPx()
                        translationX = away * 5.dp.toPx()
                    }
                    .paper(StubShape(swing > 0f), fill, edge, swing == 0f)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) { stub() }
            Box(
                Modifier.fillMaxWidth()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        rotationZ = -away * 0.8f
                        translationY = away * 8.dp.toPx()
                    }
                    .paper(BodyShape(swing > 0f), fill, edge, false)
                    .drawBehind {
                        if (swing > 0f) return@drawBehind
                        // Both halves end here. Paper over the seam, or a hairline shows through.
                        val notch = NOTCH.toPx()
                        drawLine(fill, Offset(notch, 0f), Offset(size.width - notch, 0f), 3.dp.toPx())
                        val inset = 12.dp.toPx()
                        drawLine(
                            colors.ticketInk.copy(alpha = 0.55f), Offset(inset, 0f), Offset(size.width - inset, 0f), 1.2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
                        )
                    }
                    .padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 24.dp),
            ) { body() }
        }
    }
}

/** Paper with a soft contact shadow, drawn so that it works on every Android version. */
private fun Modifier.paper(shape: Shape, color: Color, edge: Color?, joined: Boolean) = drawBehind {
    val outline = (shape.createOutline(size, layoutDirection, this) as Outline.Generic).path
    // The upper half casts no shadow on the lower one until they part.
    if (!joined) for (i in 1..5) translate(0f, i * 1.6.dp.toPx()) { drawPath(outline, Color.Black.copy(alpha = 0.045f)) }
    edge?.let { drawPath(outline, it, style = Stroke(1.4.dp.toPx())) }
    drawPath(outline, color)
}

/**
 * Feeds [content] out of a slot, in the short pushes of a receipt printer. Shown once per
 * ticket: pass [alreadyPrinted] when the user returns to it.
 */
@Composable
fun Printer(alreadyPrinted: Boolean, onPrinted: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val fed = remember { Animatable(if (alreadyPrinted) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (alreadyPrinted) return@LaunchedEffect
        // Line by line, quicker as it runs, then the last push clears the slot.
        for ((stop, time) in listOf(0.16f to 150, 0.33f to 130, 0.50f to 115, 0.66f to 105, 0.81f to 100)) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            fed.animateTo(stop, tween(time, delayMillis = 26, easing = LinearOutSlowInEasing))
        }
        fed.animateTo(1f, tween(300, delayMillis = 40, easing = LinearOutSlowInEasing))
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        onPrinted()
    }
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(6.dp).background(EmberTheme.colors.onSignal))
        Box(
            Modifier.fillMaxWidth().then(if (fed.value < 1f) Modifier.clipToBounds() else Modifier)
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) {
                        placeable.place(0, (-(1f - fed.value) * placeable.height).roundToInt())
                    }
                },
        ) { content() }
    }
}
