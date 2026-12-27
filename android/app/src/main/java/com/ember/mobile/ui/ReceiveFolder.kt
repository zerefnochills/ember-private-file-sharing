package com.ember.mobile.ui

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

private const val WIDE = 443f
private const val TALL = 426f

/**
 * The same folder, held open: the front leans towards the viewer and a sheet is on its way in.
 * It stands for receiving in general, never for a file that has arrived, so the sheet carries
 * only the receive mark.
 */
@Composable
fun ReceiveFolder(description: String, modifier: Modifier = Modifier) {
    val dark = EmberTheme.colors.isDark
    val art = remember { SheetArt.of(incomingSheet()) }
    val arrive = remember { Animatable(0f) }
    val lean = remember { Animatable(0f) }
    LaunchedEffect(Unit) { arrive.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 120f, visibilityThreshold = 0.0005f)) }
    LaunchedEffect(Unit) {
        // The front gives way as the sheet comes in, then steadies.
        lean.animateTo(1f, tween(260))
        lean.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 150f))
    }
    Canvas(modifier.fillMaxWidth().aspectRatio(WIDE / TALL).semantics { contentDescription = description }) {
        val unit = size.width / WIDE
        val plastic = OpenPlastic.at(unit)
        scale(unit, unit, Offset.Zero) {
            withTransform({ translate(14f, 0f) }) {
                layer(plastic.shadow(dark))
                layer(plastic.inside)
                sheet(art, SLOT, arrive.value)
                withTransform({ scale(1f, 1f + lean.value * 0.03f, Offset(207f, 402f)) }) {
                    layer(plastic.front)
                    clipPath(plastic.frontClip) { frosted(art, SLOT, arrive.value) }
                    layer(plastic.gloss)
                }
            }
        }
    }
}

private val SLOT = Slot(196f, 208f, 232f, 308f, -5f)

/** White paper with one heavy arrow, like a poster. */
private fun incomingSheet(): Bitmap {
    val out = Bitmap.createBitmap(452, 600, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    canvas.drawColor(0xFFF8F7F4.toInt())
    canvas.drawPath(Plastic.path("M181 58 H271 V250 L330 191 L392 253 L226 419 L60 253 L122 191 L181 250 Z"), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111110.toInt() })
    canvas.drawRect(60f, 466f, 392f, 540f, Paint().apply { color = 0xFF111110.toInt() })
    return out
}

private class OpenPlastic(scale: Float) : Plastic(scale) {
    val inside = render(-10f, 90f, 425f, 402f) {
        // Folded sides between back and front.
        for (side in SIDES) {
            fill(side, 0xFFB92C06.toInt())
            drawPath(side, stroke(1f, 0x59FF9A78))
        }
        fill(PANEL, 0xFFE03E10.toInt())
        drawPath(PANEL, paint { shader = LinearGradient(0f, 100f, 0f, 250f, 0x1FFF8A5C, 0x736A1800, Shader.TileMode.CLAMP) })
        bevel(PANEL, light = 0x8CFFB294.toInt(), dark = 0x40701800)
        save()
        clipPath(PANEL)
        drawPath(PANEL, stroke(13f, 0x26FF7A4C))
        drawPath(INNER_SEAM, stroke(1f, 0x80FF9470.toInt()))
        grain(0f, 90f, 415f, 300f)
        restore()
    }

    val front = render(-12f, 206f, 427f, 404f) {
        fill(FRONT, 0xFFF2450F.toInt())
        drawPath(FRONT, paint { shader = LinearGradient(0f, 256f, 60f, 400f, 0x40FF7746, 0x40B02803, Shader.TileMode.CLAMP) })
    }

    val gloss = render(-12f, 206f, 427f, 404f) {
        save()
        clipPath(FRONT)
        drawPath(FRONT, stroke(24f, 0x30C22E04))
        drawPath(FRONT, stroke(15f, 0x52FF6B3D).apply { maskFilter = android.graphics.BlurMaskFilter(3f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
        drawPath(FRONT, stroke(5f, 0x73D03208).apply { maskFilter = android.graphics.BlurMaskFilter(1.6f, android.graphics.BlurMaskFilter.Blur.NORMAL) })
        drawPath(SEAM, stroke(1.1f, 0x73A82603))
        translate(0.9f, 1f)
        drawPath(SEAM, stroke(1f, 0xB3FF9470.toInt()))
        translate(-0.9f, -1f)
        // Leaning back, the front catches more light along the top.
        drawRect(-12f, 206f, 427f, 300f, paint { shader = LinearGradient(0f, 214f, 0f, 300f, 0x1FFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP) })
        drawRect(-12f, 330f, 427f, 404f, paint { shader = LinearGradient(0f, 340f, 0f, 402f, 0x00000000, 0x387A1A00, Shader.TileMode.CLAMP) })
        // The pressed spine, as on the closed folder.
        var y = 262f
        while (y < 392f) {
            val x = -5f + (y - 250f) * 0.075f
            drawLine(x, y, x + 9f, y, stroke(0.8f, 0x4DFF9A78))
            drawLine(x, y + 1f, x + 9f, y + 1f, stroke(0.7f, 0x337A1A00))
            y += 2.7f
        }
        grain(-12f, 206f, 427f, 404f)
        restore()
        drawPath(LIP, stroke(2.4f, 0xE6FFAA8C.toInt()))
        drawPath(FRONT, stroke(0.9f, 0x80FF8F69.toInt()))
        drawPath(EDGE, stroke(1.8f, 0xB3A82603.toInt()))
    }

    val frontClip = FRONT.asComposePath()

    private val shadows = arrayOfNulls<Layer>(2)

    fun shadow(dark: Boolean): Layer = shadows[if (dark) 1 else 0] ?: render(-14f, 230f, 429f, 426f) {
        if (dark) {
            drawRoundRect(18f, 378f, 400f, 407f, 14f, 14f, soft(0x2EFF5A20, 9f))
            drawRoundRect(14f, 393f, 403f, 405f, 8f, 8f, soft(0xF2000000.toInt(), 4f))
        } else {
            drawRoundRect(4f, 262f, 414f, 406f, 18f, 18f, soft(0x33A33A14, 8f))
            drawRoundRect(20f, 384f, 399f, 411f, 14f, 14f, soft(0x4D4A1D0C, 6f))
            drawRoundRect(18f, 394f, 399f, 404.5f, 7f, 7f, soft(0x99300E02.toInt(), 2f))
        }
    }.also { shadows[if (dark) 1 else 0] = it }

    companion object {
        private var last: OpenPlastic? = null

        fun at(unit: Float): OpenPlastic {
            val scale = scaleFor(unit)
            return last?.takeIf { it.sized(scale) } ?: OpenPlastic(scale).also { last = it }
        }

        // A folder held open a little, not a box: narrow sides, and a front with the same cut
        // corner as the closed one.
        val PANEL = path("M8 390 L4 134 Q4 122 16 122 L196 122 C222 122 218 98 244 98 L397 98 Q411 98 411 112 L407 390 Z")
        val INNER_SEAM = path("M17 390 L13 132 L198 132 C228 132 224 108 248 108 L402 108 L398 390")
        val SIDES = listOf(path("M5 168 L-7 246 L10 390 L22 390 L22 180 Z"), path("M410 150 L422 212 L405 390 L393 390 L393 160 Z"))
        val FRONT = path("M-8 254 Q-8 243 3 243 L296 246 C328 247 320 211 350 211 L409 211 Q423 211 422.4 225 L410 388 Q409 402 395 402 L20 402 Q6 402 5 388 Z")
        val SEAM = path("M6 258 L297 260 C338 261 332 227 358 227 L408 227 L396 382 Q395.6 388 389 388 L25 388 Q19 388 18.4 382 Z")
        val LIP = path("M-6 248 Q-4 244 3 244 L296 247 C328 248 320 212 350 212 L409 212 Q416 212 419 216")
        val EDGE = path("M421.4 238 L409.4 388 Q408.4 401.2 395 401.2 L20 401.2 Q10 401.2 6.4 393")
    }
}
