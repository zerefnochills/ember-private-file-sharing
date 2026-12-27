package com.ember.mobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val StampRed = Color(0xFFD63300)

/** The stamp as it lands on a picture. The exported copy is drawn separately by ImagePreparer. */
@Composable
fun PurposeStamp(purpose: String, date: String, modifier: Modifier = Modifier, size: TextUnit = 17.sp, onLanded: () -> Unit = {}) {
    val haptics = LocalHapticFeedback.current
    val press = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        press.animateTo(1f, tween(150, easing = FastOutLinearInEasing))
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        // The rubber gives, then the hand lifts.
        press.animateTo(1.04f, tween(50))
        press.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 900f))
        onLanded()
    }
    val value = press.value
    Column(
        modifier.graphicsLayer {
            rotationZ = -7f
            val scale = if (value <= 1f) 1.7f - 0.7f * value else 2f - value
            scaleX = scale
            scaleY = scale
            alpha = (value * 1.3f).coerceIn(0f, 0.92f)
        }.drawBehind {
            val height = (1f - value).coerceAtLeast(0f)
            if (height > 0f) for (i in 1..4) {
                val spread = height * i * 5.dp.toPx()
                drawRect(Color.Black.copy(alpha = 0.05f), Offset(-spread + spread * 0.6f, spread * 1.4f), Size(this.size.width + spread, this.size.height + spread * 0.4f))
            }
        }.border(2.5.dp, StampRed).padding(4.dp).border(1.dp, StampRed).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(purpose, color = StampRed, style = EmberType.item.copy(fontSize = size, lineHeight = size * 1.2f))
        Text(date, color = StampRed, style = EmberType.fact.merge(TextStyle(fontSize = size * 0.72f, lineHeight = size)))
    }
}
