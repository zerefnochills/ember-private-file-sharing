package com.ember.mobile.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.toPath
import com.google.zxing.BarcodeFormat
import com.google.zxing.oned.Code128Writer
import kotlin.math.ceil
import kotlin.random.Random

/** Renders parts of an object once with the platform canvas, which can blur on every Android version. */
internal abstract class Plastic(private val scale: Float) {
    class Layer(val image: ImageBitmap, val area: Rect)

    protected fun sized(scale: Float) = this.scale == scale

    protected fun render(left: Float, top: Float, right: Float, bottom: Float, draw: Canvas.() -> Unit): Layer {
        val bitmap = Bitmap.createBitmap(ceil((right - left) * scale).toInt(), ceil((bottom - top) * scale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        canvas.translate(-left, -top)
        canvas.draw()
        return Layer(bitmap.asImageBitmap(), Rect(left, top, left + bitmap.width / scale, top + bitmap.height / scale))
    }

    companion object {
        val INK = 0xFF1A0A05.toInt()

        /** [unit] is pixels per grid step. Above 2.6 the eye gains nothing and memory loses. */
        fun scaleFor(unit: Float) = (unit * 10).toInt().coerceIn(5, 26) / 10f

        fun path(data: String): Path = addPathNodes(data).toPath().asAndroidPath()

        fun paint(block: Paint.() -> Unit) = Paint(Paint.ANTI_ALIAS_FLAG).apply(block)

        fun stroke(width: Float, tint: Int) = paint {
            style = Paint.Style.STROKE
            strokeWidth = width
            color = tint
        }

        fun soft(tint: Int, radius: Float) = paint {
            color = tint
            maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
        }

        fun Canvas.fill(path: Path, tint: Int) = drawPath(path, paint { color = tint })

        /** A lit upper edge and a dark lower one, inside [path]. */
        fun Canvas.bevel(path: Path, light: Int, dark: Int) {
            save()
            clipPath(path)
            translate(-0.8f, -1f)
            drawPath(path, stroke(2.4f, dark))
            translate(1.6f, 2f)
            drawPath(path, stroke(2.4f, light))
            restore()
        }

        // The grain of pressed plastic. Barely visible, and it hides banding in the gradients.
        private val speckle: Bitmap by lazy {
            val random = Random(7)
            val side = 96
            Bitmap.createBitmap(
                IntArray(side * side) {
                    val v = random.nextFloat() * 2 - 1
                    val alpha = (v * v * 17).toInt() shl 24
                    if (v > 0) alpha or 0xFFFFFF else alpha
                },
                side, side, Bitmap.Config.ARGB_8888,
            )
        }

        fun Canvas.grain(left: Float, top: Float, right: Float, bottom: Float) {
            val shader = android.graphics.BitmapShader(speckle, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            shader.setLocalMatrix(android.graphics.Matrix().apply { setScale(0.7f, 0.7f) })
            drawRect(left, top, right, bottom, Paint().apply { this.shader = shader })
        }
    }
}

/**
 * The folder's material: welded edges, seam, grain, light and shadow. Everything here is
 * rendered once per size with the platform canvas, which can blur on every Android version,
 * and then only copied. All coordinates are on the 415 by 406 grid of the approved design.
 */
internal class FolderPlastic private constructor(scale: Float) : Plastic(scale) {
    /** The back of the closed folder. */
    val back = render(0f, 140f, WIDTH, HEIGHT) {
        fill(BACK, 0xFFD6380D.toInt())
        drawPath(BACK, paint { shader = LinearGradient(0f, 153f, 0f, 250f, 0x00000000, 0x3A5A1200, Shader.TileMode.CLAMP) })
        bevel(BACK, light = 0x59FFB294, dark = 0x40701800)
    }

    /** The front without its reflections. Sheets are drawn on it, then [gloss] goes over them. */
    val front = render(0f, 160f, WIDTH, HEIGHT) {
        // A thin dark line where the lip touches what is behind it.
        drawPath(POCKET, paint { color = 0xFFF0430F.toInt() })
        drawPath(POCKET, paint { shader = LinearGradient(0f, 170f, 415f, 406f, 0x2EFF6A3A, 0x33B52A04, Shader.TileMode.CLAMP) })
    }

    val gloss = render(-2f, 160f, WIDTH + 2f, HEIGHT + 2f) {
        save()
        clipPath(POCKET)
        // Welded rim: a rounded, thicker band all round, lit from the upper left.
        drawPath(POCKET, stroke(24f, 0x30C22E04))
        drawPath(POCKET, stroke(15f, 0x52FF6B3D).apply { maskFilter = BlurMaskFilter(3f, BlurMaskFilter.Blur.NORMAL) })
        drawPath(POCKET, stroke(5f, 0x73D03208).apply { maskFilter = BlurMaskFilter(1.6f, BlurMaskFilter.Blur.NORMAL) })
        // The pressed spine.
        drawRect(0f, 190f, 12.5f, 406f, paint { color = 0x4DB92A03 })
        var y = 203f
        while (y < 396f) {
            drawLine(2.5f, y, 11f, y, stroke(0.8f, 0x4DFF9A78))
            drawLine(2.5f, y + 1f, 11f, y + 1f, stroke(0.7f, 0x337A1A00))
            y += 2.7f
        }
        // The seam is a groove: a dark line with a lit edge below it.
        drawPath(SEAM, stroke(1.1f, 0x73A82603))
        save()
        translate(0.9f, 1f)
        drawPath(SEAM, stroke(1f, 0xB3FF9470.toInt()))
        restore()
        // One broad, faint reflection. Plastic, not glass.
        val sheen = Path().apply {
            moveTo(60f, 190f)
            lineTo(168f, 190f)
            lineTo(78f, 410f)
            lineTo(-30f, 410f)
            close()
        }
        drawPath(sheen, paint { color = 0x14FFFFFF; maskFilter = BlurMaskFilter(16f, BlurMaskFilter.Blur.NORMAL) })
        // The lower edge turns away from the light.
        drawRect(0f, 330f, WIDTH, HEIGHT, paint { shader = LinearGradient(0f, 340f, 0f, 406f, 0x00000000, 0x2E7A1A00, Shader.TileMode.CLAMP) })
        grain(0f, 160f, WIDTH, HEIGHT)
        restore()
        drawPath(LIP, stroke(1.7f, 0xD9FF9E7E.toInt()))
        drawPath(POCKET, stroke(0.9f, 0x80FF8F69.toInt()))
        drawPath(EDGE, stroke(1.8f, 0xB3A82603.toInt()))
    }

    private val shadows = arrayOfNulls<Layer>(2)

    fun shadow(dark: Boolean): Layer = shadows[if (dark) 1 else 0] ?: castShadow(dark).also { shadows[if (dark) 1 else 0] = it }

    /** Two shadows: a wide one with a little orange light in it, and a tight one where the folder touches. */
    private fun castShadow(dark: Boolean) = render(-16f, 176f, WIDTH + 16f, HEIGHT + 26f) {
        if (dark) {
            drawRoundRect(10f, 380f, 405f, 411f, 14f, 14f, soft(0x2EFF5A20, 9f))
            drawRoundRect(4f, 396f, 411f, 409f, 8f, 8f, soft(0xF2000000.toInt(), 4f))
        } else {
            drawRoundRect(0f, 214f, 417f, 410f, 18f, 18f, soft(0x33A33A14, 9f))
            drawRoundRect(12f, 386f, 407f, 414f, 14f, 14f, soft(0x4D4A1D0C, 7f))
            drawRoundRect(8f, 398f, 407f, 408.5f, 7f, 7f, soft(0x99300E02.toInt(), 2f))
        }
    }

    private var labelled: Pair<Int, Layer>? = null

    /** Barcode and count. The barcode is a real one and reads "EMB-03" for three files. */
    fun label(count: Int): Layer {
        labelled?.let { if (it.first == count) return it.second }
        val number = "%02d".format(count.coerceAtMost(99))
        val layer = render(26f, 350f, 170f, 388f) {
            val bars = Code128Writer().encode("EMB-$number", BarcodeFormat.CODE_128, 0, 1)
            val width = 54f / bars.width
            val ink = Paint().apply { color = INK }
            for (i in 0 until bars.width) if (bars[i, 0]) drawRect(30f + i * width, 356f, 30f + (i + 1) * width + 0.05f, 380f, ink)
            drawText("EMB\u2014$number", 95f, 380f, paint { color = INK; textSize = 15f; typeface = mono })
        }
        labelled = count to layer
        return layer
    }

    private val pocketClip = POCKET.asComposePath()

    fun inPocket(scope: DrawScope, block: DrawScope.() -> Unit) = scope.clipPath(pocketClip) { block() }

    companion object {
        const val WIDTH = 415f
        const val HEIGHT = 406f
        /** Set by the theme, so that the label uses the bundled font. */
        var mono: android.graphics.Typeface = android.graphics.Typeface.MONOSPACE

        private var last: FolderPlastic? = null

        fun at(unit: Float): FolderPlastic {
            val scale = scaleFor(unit)
            return last?.takeIf { it.sized(scale) } ?: FolderPlastic(scale).also { last = it }
        }

        val POCKET = path("M0 205 Q0 195 10 195 L300 203 C330 204 322 170 350 170 L401 170 Q415 170 415 184 L415 392 Q415 406 401 406 L14 406 Q0 406 0 392 Z")
        private val SEAM = path("M14 210 L300 217 C338 218 334 186 358 186 L401 186 L401 386 Q401 392 395 392 L20 392 Q14 392 14 386 Z")
        private val LIP = path("M3 199 Q6 196 10 196 L300 204 C330 205 322 171 350 171 L401 171 Q408 171 411 175")
        private val EDGE = path("M414.2 190 L414.2 392 Q414.2 405.2 401 405.2 L14 405.2 Q3 405.2 1 395")
        private val BACK = path("M0 392 L0 160 Q0 153 7 153 L16 153 Q22 153 23 160 L27 182 L396 182 L410 392 Z")
    }
}
