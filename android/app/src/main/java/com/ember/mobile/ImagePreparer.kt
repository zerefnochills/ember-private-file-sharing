package com.ember.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/** A covered area, as fractions of the picture. */
data class Cover(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom

    companion object {
        fun between(x1: Float, y1: Float, x2: Float, y2: Float) = Cover(
            minOf(x1, x2).coerceIn(0f, 1f), minOf(y1, y2).coerceIn(0f, 1f), maxOf(x1, x2).coerceIn(0f, 1f), maxOf(y1, y2).coerceIn(0f, 1f),
        )
    }
}

/**
 * A purpose stamp, centred at [x], [y] as fractions of the picture. An empty [date] is left out.
 * [repeated] writes the text across the whole picture, which is harder to cut away.
 */
data class Stamp(
    val purpose: String,
    val date: String,
    val x: Float,
    val y: Float,
    /** 1 is the usual size. */
    val size: Float = 1f,
    /** In degrees, clockwise. */
    val angle: Float = -7f,
    /** How much of the picture the ink hides, from 0 to 1. */
    val strength: Float = 0.92f,
    val repeated: Boolean = false,
) {
    companion object {
        val SIZES = 0.6f..2f
        val ANGLES = -45f..45f
        val STRENGTHS = 0.3f..1f
    }
}

/**
 * A picture to prepare. [grain] is the size of the blocks its file was compressed in, measured
 * in pixels of [bitmap].
 */
class Picture(val bitmap: Bitmap, val grain: Float = BLOCK) {
    val width: Int get() = bitmap.width
    val height: Int get() = bitmap.height

    /** A smaller version for the screen. */
    fun fitted(side: Int): Picture {
        val scale = minOf(1f, side / maxOf(width, height).toFloat())
        if (scale == 1f) return this
        return Picture(
            Bitmap.createScaledBitmap(bitmap, (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), true), grain * scale,
        )
    }

    /**
     * A cover as it has to be painted. Photos are compressed in blocks, and each block mixes its
     * pixels: letters leave faint traces up to the edge of theirs. So a cover grows to whole
     * blocks, and a little more, because colours are smoothed across the edge.
     */
    fun grown(cover: Cover): Cover {
        fun before(edge: Float, length: Int): Float {
            // The blocks count from the edge where the file starts. After turning a photo upright
            // that can be either side, so both are respected.
            val fromStart = floor(edge / grain) * grain
            val fromEnd = length - ceil((length - edge) / grain) * grain
            return minOf(fromStart, fromEnd) - grain / 8f - 2f
        }
        val left = before(cover.left * width, width)
        val top = before(cover.top * height, height)
        val right = width - before(width - cover.right * width, width)
        val bottom = height - before(height - cover.bottom * height, height)
        return Cover.between(left / width, top / height, right / width, bottom / height)
    }

    companion object {
        /** JPEG stores colour in blocks of up to 16 pixels. */
        const val BLOCK = 16f
    }
}

/**
 * Makes the copy that is sent. The result is a new picture painted from the visible pixels;
 * no byte of the original file is reused, and covers are solid. Nothing is written to disk.
 *
 * A stamp discourages reuse. It does not prevent editing and does not certify a document.
 */
object ImagePreparer {
    /** Large enough to read a document, small enough for phones with little memory. */
    const val MAX_SIDE = 2_400

    /** Reads a picture upright, at most twice [side] pixels long, or null when it is not a picture. */
    fun decodeFile(file: File, side: Int = MAX_SIDE): Bitmap? = open(file, side)?.bitmap

    /** The same, with what [Picture.grown] needs to know. */
    fun open(file: File, side: Int = MAX_SIDE): Picture? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        var sample = 1
        while (longest / (sample * 2) >= side) sample *= 2
        val picture = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val grain = Picture.BLOCK / sample
        val turn = upright(runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) ?: return Picture(picture, grain)
        return Picture(Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, turn, true), grain)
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

    fun render(picture: Picture, covers: List<Cover>, stamp: Stamp?): Bitmap {
        val source = picture.bitmap
        val scale = minOf(1f, MAX_SIDE / maxOf(source.width, source.height).toFloat())
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(0xFFFFFFFF.toInt())
        canvas.drawBitmap(source, Matrix().apply { setScale(width / source.width.toFloat(), height / source.height.toFloat()) }, Paint(Paint.FILTER_BITMAP_FLAG))
        // Opaque, without smoothing, and one more pixel on each side: scaling a picture down mixes
        // neighbouring pixels too.
        val block = Paint().apply { color = 0xFF000000.toInt() }
        for (cover in covers.map(picture::grown)) {
            canvas.drawRect(
                floor(cover.left * width) - 1f, floor(cover.top * height) - 1f,
                ceil(cover.right * width) + 1f, ceil(cover.bottom * height) + 1f, block,
            )
        }
        stamp?.let { drawStamp(canvas, it, width, height) }
        return out
    }

    private fun drawStamp(canvas: Canvas, stamp: Stamp, width: Int, height: Int) {
        val unit = minOf(width, height) / 20f * stamp.size.coerceIn(Stamp.SIZES)
        val ink = 0xD63300 or ((stamp.strength.coerceIn(Stamp.STRENGTHS) * 255).toInt() shl 24)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = unit * 1.25f
        }
        val small = Paint(text).apply {
            typeface = Typeface.MONOSPACE
            textSize = unit * 0.9f
        }
        val dated = stamp.date.isNotBlank()
        val angle = stamp.angle.coerceIn(Stamp.ANGLES)
        if (stamp.repeated) {
            val line = if (dated) "${stamp.purpose}  ${stamp.date}" else stamp.purpose
            repeat(canvas, line, text.apply { textSize = unit * 0.95f }, angle, width, height)
            return
        }
        fun widest() = maxOf(text.measureText(stamp.purpose), if (dated) small.measureText(stamp.date) else 0f)
        // Long purposes shrink to stay on the picture.
        val room = width * 0.82f
        if (widest() > room) {
            val fit = room / widest()
            text.textSize *= fit
            small.textSize *= fit
        }
        val half = widest() / 2 + unit * 0.7f
        val up = text.textSize * 1.15f
        val down = if (dated) small.textSize * 1.5f else text.textSize * 0.45f
        val line = Paint(text).apply {
            style = Paint.Style.STROKE
            strokeWidth = unit * 0.16f
        }
        canvas.save()
        // Room for the turned box, so no corner leaves the picture.
        val turn = Math.toRadians(abs(angle).toDouble())
        val tall = maxOf(up, down)
        val edge = line.strokeWidth * 1.5f + 2f
        val reachX = half * cos(turn).toFloat() + tall * sin(turn).toFloat() + edge
        val reachY = tall * cos(turn).toFloat() + half * sin(turn).toFloat() + edge
        // A steep, long stamp can need more room than there is. Then all of it shrinks.
        val fit = minOf(1f, width / 2f / reachX, height / 2f / reachY)
        canvas.translate(
            (stamp.x * width).coerceIn(reachX * fit, maxOf(width - reachX * fit, reachX * fit)),
            (stamp.y * height).coerceIn(reachY * fit, maxOf(height - reachY * fit, reachY * fit)),
        )
        canvas.rotate(angle)
        canvas.scale(fit, fit)
        canvas.drawRect(RectF(-half, -up, half, down), line)
        line.strokeWidth = unit * 0.06f
        val inset = unit * 0.24f
        canvas.drawRect(RectF(-half + inset, -up + inset, half - inset, down - inset), line)
        canvas.drawText(stamp.purpose, 0f, 0f, text)
        if (dated) canvas.drawText(stamp.date, 0f, small.textSize * 1.05f, small)
        canvas.restore()
    }

    /** Rows of the same line, moved against each other, from edge to edge. */
    private fun repeat(canvas: Canvas, line: String, paint: Paint, angle: Float, width: Int, height: Int) {
        val across = paint.measureText(line) + paint.textSize * 2.2f
        val down = paint.textSize * 3.4f
        val reach = hypot(width.toFloat(), height.toFloat()) / 2
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.rotate(angle)
        val rows = ceil(reach / down).toInt()
        for (row in -rows..rows) {
            var x = -reach - across + if (row % 2 == 0) 0f else across / 2
            while (x < reach + across) {
                canvas.drawText(line, x, row * down, paint)
                x += across
            }
        }
        canvas.restore()
    }

    fun toJpeg(picture: Bitmap): ByteArray =
        onlyPicture(ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray())

    /**
     * Android adds a colour profile, and a phone's maker could add more. The copy is plain sRGB,
     * which every program assumes, so everything that is not the picture itself is left out.
     */
    private fun onlyPicture(jpeg: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(jpeg.size)
        out.write(jpeg, 0, 2)
        var at = 2
        while (at + 4 <= jpeg.size) {
            val marker = jpeg[at + 1].toInt() and 0xFF
            val end = at + 2 + ((jpeg[at + 2].toInt() and 0xFF) shl 8) + (jpeg[at + 3].toInt() and 0xFF)
            check(jpeg[at] == 0xFF.toByte() && end <= jpeg.size) { "The copy could not be checked" }
            if (marker == 0xDA) {
                out.write(jpeg, at, jpeg.size - at)
                return out.toByteArray()
            }
            // Application data and comments, except the plain JFIF header.
            if (marker !in 0xE1..0xEF && marker != 0xFE) out.write(jpeg, at, end - at)
            at = end
        }
        throw IllegalStateException("The copy could not be checked")
    }
}
