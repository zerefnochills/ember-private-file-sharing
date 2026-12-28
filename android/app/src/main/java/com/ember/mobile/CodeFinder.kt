package com.ember.mobile

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ResultPoint
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.GenericMultipleBarcodeReader
import com.google.zxing.multi.qrcode.QRCodeMultiReader
import com.google.zxing.multi.qrcode.detector.MultiDetector
import kotlin.math.abs

/**
 * Finds QR codes and barcodes in a picture. On an identity card the code often repeats the
 * printed details. Nothing that is read is kept or shown, only where the code is.
 *
 * It can miss codes, Data Matrix above all, so the wording must never promise that there are none. Takes up to a few
 * seconds on a slow phone: call it on a worker thread.
 */
object CodeFinder {
    private const val SEARCH = 1_000
    private val QR = mapOf(DecodeHintType.TRY_HARDER to true)
    private val OTHERS = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.POSSIBLE_FORMATS to BarcodeFormat.entries - BarcodeFormat.QR_CODE - BarcodeFormat.MAXICODE,
    )

    fun find(picture: Picture): List<Cover> {
        // A dense code needs the full size, and a blurred one is found more easily when small.
        val found = listOf(SEARCH, 1_600, ImagePreparer.MAX_SIDE).map { picture.fitted(it).bitmap }.distinctBy { it.width }.flatMap(::findAt)
        return found.fold(emptyList()) { kept, code -> if (kept.any { it.overlaps(code) }) kept.map { if (it.overlaps(code)) it.with(code) else it } else kept + code }
    }

    /** Codes that can still be seen, at least in part. */
    fun visible(codes: List<Cover>, picture: Picture, covers: List<Cover>): List<Cover> {
        val painted = covers.map(picture::grown)
        return codes.filter { code ->
            val steps = 0..8
            steps.any { i -> steps.any { j ->
                val x = code.left + (code.right - code.left) * i / 8f
                val y = code.top + (code.bottom - code.top) * j / 8f
                painted.none { it.contains(x, y) }
            } }
        }
    }

    private fun findAt(bitmap: Bitmap): List<Cover> {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(width, height, pixels)))
        fun area(points: Array<ResultPoint?>?, reach: Float): Cover? {
            val known = points.orEmpty().filterNotNull()
            if (known.size < 2) return null
            val across = known.maxOf { it.x } - known.minOf { it.x }
            val down = known.maxOf { it.y } - known.minOf { it.y }
            val more = maxOf(across, down) * reach
            return Cover.between(
                (known.minOf { it.x } - more) / width, (known.minOf { it.y } - more) / height,
                (known.maxOf { it.x } + more) / width, (known.maxOf { it.y } + more) / height,
            )
        }
        val codes = mutableListOf<Cover?>()
        // The points are the middles of the corner marks, so reach past them to the edge.
        runCatching { QRCodeMultiReader().decodeMultiple(image, QR) }.getOrNull()?.mapTo(codes) { area(it.resultPoints, 0.30f) }
        // A code that is too blurred or too dense to read still has its corner marks, and a
        // better camera might read it.
        runCatching { MultiDetector(image.blackMatrix).detectMulti(QR) }.getOrNull()?.mapTo(codes) { area(it.points, 0.30f) }
        val reader = MultiFormatReader().apply { setHints(OTHERS) }
        runCatching { GenericMultipleBarcodeReader(reader).decodeMultiple(image, OTHERS) }.getOrNull()?.mapTo(codes) { result ->
            when (result.barcodeFormat) {
                BarcodeFormat.PDF_417, BarcodeFormat.AZTEC, BarcodeFormat.DATA_MATRIX -> area(result.resultPoints, 0.08f)
                else -> bars(image, result.resultPoints)
            }
        }
        // These two are only found where the search begins, so it begins in many places. Once is
        // enough: they are large when they matter, and this takes time.
        if (width > SEARCH || height > SEARCH) return codes.filterNotNull()
        val square = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.AZTEC, BarcodeFormat.DATA_MATRIX))) }
        for (column in 0..8) for (row in 0..8) {
            val left = column * (width - width / 3) / 8
            val top = row * (height - height / 3) / 8
            runCatching { square.decodeWithState(image.crop(left, top, width / 3, height / 3)) }.getOrNull()?.let { result ->
                codes += area(result.resultPoints.map { ResultPoint(it.x + left, it.y + top) }.toTypedArray(), 0.10f)
            }
        }
        return codes.filterNotNull()
    }

    /** A barcode is found along one line. Follow its bars in both directions to see how tall it is. */
    private fun bars(image: BinaryBitmap, points: Array<ResultPoint?>?): Cover? {
        val (from, to) = points.orEmpty().filterNotNull().takeIf { it.size >= 2 }?.let { it.first() to it.last() } ?: return null
        val black = image.blackMatrix
        val lying = abs(to.x - from.x) >= abs(to.y - from.y)
        val length = if (lying) black.width else black.height
        val depth = if (lying) black.height else black.width
        val start = (if (lying) minOf(from.x, to.x) else minOf(from.y, to.y)).toInt().coerceIn(0, length - 1)
        val end = (if (lying) maxOf(from.x, to.x) else maxOf(from.y, to.y)).toInt().coerceIn(0, length - 1)
        val middle = ((if (lying) from.y + to.y else from.x + to.x) / 2).toInt().coerceIn(0, depth - 1)
        fun dark(along: Int, across: Int) = if (lying) black.get(along, across) else black.get(across, along)
        fun alike(line: Int) = (start..end).count { dark(it, line) == dark(it, middle) } > (end - start) * 0.72f
        var first = middle
        var last = middle
        // Three lines may differ, for a scratch or a printed number.
        while (first > 0 && (1..3).any { first - it >= 0 && alike(first - it) }) first--
        while (last < depth - 1 && (1..3).any { last + it < depth && alike(last + it) }) last++
        val side = (end - start) * 0.12f
        val edge = (last - first) * 0.06f + 2f
        return if (lying) {
            Cover.between((start - side) / length, (first - edge) / depth, (end + side) / length, (last + edge) / depth)
        } else {
            Cover.between((first - edge) / depth, (start - side) / length, (last + edge) / depth, (end + side) / length)
        }
    }

    private fun Cover.overlaps(other: Cover) = left < other.right && other.left < right && top < other.bottom && other.top < bottom

    private fun Cover.with(other: Cover) = Cover(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))
}
