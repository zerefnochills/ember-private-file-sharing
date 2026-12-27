package com.ember.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.ExifInterface
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.qrcode.QRCodeMultiReader
import java.io.ByteArrayOutputStream
import java.io.File

/** A covered area, as fractions of the picture. */
data class Cover(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom

    companion object {
        fun between(x1: Float, y1: Float, x2: Float, y2: Float) = Cover(
            minOf(x1, x2).coerceIn(0f, 1f), minOf(y1, y2).coerceIn(0f, 1f), maxOf(x1, x2).coerceIn(0f, 1f), maxOf(y1, y2).coerceIn(0f, 1f),
        )
    }
}

/** A purpose stamp, centred at [x], [y] as fractions of the picture. */
data class Stamp(val purpose: String, val date: String, val x: Float, val y: Float)

/**
 * Makes the copy that is sent. The result is a new picture painted from the visible pixels;
 * no byte of the original file is reused, and covers are solid. Nothing is written to disk.
 *
 * A stamp discourages reuse. It does not prevent editing and does not certify a document.
 */
object ImagePreparer {
    /** Large enough to read a document, small enough for phones with little memory. */
    const val MAX_SIDE = 2_400

    /** Reads a picture upright, at most [side] pixels long, or null when it is not a picture. */
    fun decodeFile(file: File, side: Int = MAX_SIDE): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        var sample = 1
        while (longest / (sample * 2) >= side) sample *= 2
        val picture = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val turn = upright(runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) ?: return picture
        return Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, turn, true)
    }

    /** Cameras store the picture as the sensor saw it and note how to turn it. */
    private fun upright(orientation: Int): Matrix? = when (orientation) {
        2 -> Matrix().apply { setScale(-1f, 1f) }
        3 -> Matrix().apply { setRotate(180f) }
        4 -> Matrix().apply { setScale(1f, -1f) }
        5 -> Matrix().apply { setRotate(90f); postScale(-1f, 1f) }
        6 -> Matrix().apply { setRotate(90f) }
        7 -> Matrix().apply { setRotate(-90f); postScale(-1f, 1f) }
        8 -> Matrix().apply { setRotate(-90f) }
        else -> null
    }

    fun render(source: Bitmap, covers: List<Cover>, stamp: Stamp?): Bitmap {
        val scale = minOf(1f, MAX_SIDE / maxOf(source.width, source.height).toFloat())
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(0xFFFFFFFF.toInt())
        canvas.drawBitmap(source, Matrix().apply { setScale(width / source.width.toFloat(), height / source.height.toFloat()) }, Paint(Paint.FILTER_BITMAP_FLAG))
        // Opaque, without smoothing, and one pixel larger on each side: scaling a picture down
        // mixes neighbouring pixels, so the pixel beside a cover could hold a trace of it.
        val block = Paint().apply { color = 0xFF000000.toInt() }
        for (cover in covers) {
            canvas.drawRect(
                kotlin.math.floor(cover.left * width) - 1f, kotlin.math.floor(cover.top * height) - 1f,
                kotlin.math.ceil(cover.right * width) + 1f, kotlin.math.ceil(cover.bottom * height) + 1f, block,
            )
        }
        stamp?.let { drawStamp(canvas, it, width, height) }
        return out
    }

    private fun drawStamp(canvas: Canvas, stamp: Stamp, width: Int, height: Int) {
        val unit = minOf(width, height) / 20f
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xEBD63300.toInt()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = unit * 1.25f
        }
        val small = Paint(text).apply {
            typeface = Typeface.MONOSPACE
            textSize = unit * 0.9f
        }
        // Long purposes shrink to stay on the picture.
        val room = width * 0.82f
        val widest = maxOf(text.measureText(stamp.purpose), small.measureText(stamp.date))
        if (widest > room) {
            text.textSize *= room / widest
            small.textSize *= room / widest
        }
        val half = maxOf(text.measureText(stamp.purpose), small.measureText(stamp.date)) / 2 + unit * 0.7f
        val up = text.textSize * 1.15f
        val down = small.textSize * 1.5f
        val line = Paint(text).apply {
            style = Paint.Style.STROKE
            strokeWidth = unit * 0.16f
        }
        canvas.save()
        // Room for the turned box, so no corner leaves the picture.
        val sin = 0.122f
        val tall = maxOf(up, down)
        val reachX = half + tall * sin + line.strokeWidth
        val reachY = tall + half * sin + line.strokeWidth
        canvas.translate(
            (stamp.x * width).coerceIn(minOf(reachX, width / 2f), maxOf(width - reachX, width / 2f)),
            (stamp.y * height).coerceIn(minOf(reachY, height / 2f), maxOf(height - reachY, height / 2f)),
        )
        canvas.rotate(-7f)
        canvas.drawRect(RectF(-half, -up, half, down), line)
        line.strokeWidth = unit * 0.06f
        val inset = unit * 0.24f
        canvas.drawRect(RectF(-half + inset, -up + inset, half - inset, down - inset), line)
        canvas.drawText(stamp.purpose, 0f, 0f, text)
        canvas.drawText(stamp.date, 0f, small.textSize * 1.05f, small)
        canvas.restore()
    }

    fun toJpeg(picture: Bitmap): ByteArray =
        ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()

    /**
     * Finds QR codes that are not covered yet. On an identity card the code often repeats
     * the printed details. It can miss codes, so the wording must never promise otherwise.
     */
    fun uncoveredCodes(source: Bitmap, covers: List<Cover>): List<Cover> {
        val scale = minOf(1f, 1_400f / maxOf(source.width, source.height))
        val small = Bitmap.createScaledBitmap(source, (source.width * scale).toInt().coerceAtLeast(1), (source.height * scale).toInt().coerceAtLeast(1), true)
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(small.width, small.height, pixels)))
        val found = runCatching { QRCodeMultiReader().decodeMultiple(image, mapOf(DecodeHintType.TRY_HARDER to true)) }.getOrNull().orEmpty()
        return found.mapNotNull { result ->
            val xs = result.resultPoints.filterNotNull().map { it.x }
            val ys = result.resultPoints.filterNotNull().map { it.y }
            if (xs.size < 3) return@mapNotNull null
            // The points are finder centres, so reach past them to the edge of the code.
            val reach = maxOf(xs.max() - xs.min(), ys.max() - ys.min()) * 0.30f
            Cover.between(
                (xs.min() - reach) / small.width, (ys.min() - reach) / small.height,
                (xs.max() + reach) / small.width, (ys.max() + reach) / small.height,
            )
        }.filter { code -> covers.none { it.contains(code.left, code.top) && it.contains(code.right, code.bottom) } }
    }
}
