package com.ember.mobile

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.util.lerp

/**
 * Ember's mascot. Its flame is the time a drop has left: tall at 12 hours, low at
 * one, and a sleeping coal when the drop is gone. It is decoration for screen
 * readers, because the time is always written next to it.
 */
@Composable
fun EmberBuddy(hours: Int, modifier: Modifier = Modifier) {
    val life by animateFloatAsState(
        hours.toFloat() / MAX_DROP_HOURS,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "flame",
    )
    val limbs = if (isDark()) Color(0xFFD98B62) else Cocoa
    Canvas(modifier.aspectRatio(100f / 130f)) {
        // Drawn on a 100 by 130 grid.
        scale(size.width / 100f, size.height / 130f, Offset.Zero) {
            if (hours > 0) drawFlame(life.coerceIn(0f, 1.15f), limbs) else drawCoal(limbs)
        }
    }
}

private fun DrawScope.limb(color: Color, x1: Float, y1: Float, bx: Float, by: Float, x2: Float, y2: Float) =
    drawPath(
        Path().apply {
            moveTo(x1, y1)
            quadraticTo(bx, by, x2, y2)
        },
        color,
        style = Stroke(4.5f, cap = StrokeCap.Round),
    )

private fun DrawScope.drawFlame(life: Float, limbs: Color) {
    val tip = lerp(46f, 4f, life)
    val lick = lerp(62f, 36f, life)
    drawCircle(
        Brush.radialGradient(listOf(Glow.copy(alpha = 0.55f), Glow.copy(alpha = 0f)), Offset(50f, 78f), 62f),
        62f, Offset(50f, 78f),
    )
    // Legs mid-step, one arm waving.
    limb(limbs, 40f, 112f, 38f, 120f, 33f, 125f)
    limb(limbs, 60f, 112f, 63f, 118f, 69f, 121f)
    limb(limbs, 17f, 86f, 7f, 88f, 5f, 78f)
    limb(limbs, 83f, 88f, 93f, 92f, 95f, 100f)
    val body = Path().apply {
        moveTo(54f, tip)
        cubicTo(58f, lerp(56f, 30f, life), 86f, 56f, 86f, 82f)
        cubicTo(86f, 103f, 70f, 116f, 50f, 116f)
        cubicTo(30f, 116f, 14f, 103f, 14f, 82f)
        cubicTo(14f, 66f, 24f, lerp(68f, 60f, life), 29f, lick)
        cubicTo(33f, lick + 10f, 39f, lick + 8f, 42f, lick)
        cubicTo(46f, lerp(58f, 26f, life), 46f, lerp(54f, 16f, life), 54f, tip)
        close()
    }
    drawPath(body, Brush.verticalGradient(listOf(Color(0xFFFF5A36), Flame, Color(0xFFFF9A4A)), tip, 116f))
    drawOval(Glow, Offset(24f, 64f), Size(52f, 48f))
    face(asleep = false)
}

private fun DrawScope.drawCoal(limbs: Color) {
    limb(limbs, 40f, 114f, 39f, 120f, 34f, 123f)
    limb(limbs, 60f, 114f, 61f, 120f, 66f, 123f)
    // A last wisp of smoke.
    drawPath(
        Path().apply {
            moveTo(54f, 52f)
            cubicTo(44f, 42f, 64f, 36f, 54f, 24f)
        },
        Coal.copy(alpha = 0.6f),
        style = Stroke(4f, cap = StrokeCap.Round),
    )
    val rock = Path().apply {
        moveTo(30f, 66f)
        cubicTo(38f, 56f, 62f, 56f, 71f, 65f)
        cubicTo(82f, 74f, 88f, 84f, 85f, 97f)
        cubicTo(82f, 112f, 68f, 116f, 50f, 116f)
        cubicTo(32f, 116f, 18f, 112f, 15f, 98f)
        cubicTo(12f, 85f, 21f, 76f, 30f, 66f)
        close()
    }
    drawPath(rock, Coal)
    drawOval(Color(0xFF8E7F81), Offset(26f, 68f), Size(48f, 42f))
    face(asleep = true)
}

private fun DrawScope.face(asleep: Boolean) {
    val line = Stroke(3.2f, cap = StrokeCap.Round)
    if (asleep) {
        for (x in listOf(34f, 57f)) drawArc(Cocoa, 20f, 140f, false, Offset(x, 80f), Size(9f, 7f), style = line)
        drawLine(Cocoa, Offset(47f, 99f), Offset(53f, 99f), 3.2f, StrokeCap.Round)
        return
    }
    for (x in listOf(35f, 58f)) {
        drawOval(Cocoa, Offset(x, 76f), Size(7f, 12f))
        drawCircle(Color.White, 1.5f, Offset(x + 4.6f, 79f))
    }
    for (x in listOf(27f, 65f)) drawOval(Color(0xFFFF8F6B), Offset(x, 90f), Size(8f, 5f))
    drawArc(Cocoa, 15f, 150f, false, Offset(43f, 88f), Size(14f, 11f), style = line)
}
