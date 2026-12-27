package com.ember.mobile.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.oned.Code128Writer

/** A file as the folder shows it. [preview] is a small local picture, or null for a plain sheet. */
data class FolderItem(val id: String, val name: String, val preview: ImageBitmap? = null)

// Everything is drawn on the 415 by 406 grid measured from the approved design.
private const val GRID_W = 415f
private const val GRID_H = 406f

/** Where a sheet rests: centre, width, height and angle. Later files sit further back. */
private class Slot(val x: Float, val y: Float, val w: Float, val h: Float, val angle: Float)

private val slots = listOf(
    Slot(138f, 206f, 216f, 290f, -8.5f),
    Slot(306f, 214f, 164f, 262f, 8f),
    Slot(284f, 152f, 216f, 290f, 5f),
)

private val pocket = Path().apply {
    moveTo(0f, 205f)
    quadraticTo(0f, 195f, 10f, 195f)
    lineTo(300f, 203f)
    cubicTo(330f, 204f, 322f, 170f, 350f, 170f)
    lineTo(401f, 170f)
    quadraticTo(415f, 170f, 415f, 184f)
    lineTo(415f, 392f)
    quadraticTo(415f, 406f, 401f, 406f)
    lineTo(14f, 406f)
    quadraticTo(0f, 406f, 0f, 392f)
    close()
}

private val back = Path().apply {
    moveTo(0f, 392f)
    lineTo(0f, 160f)
    quadraticTo(0f, 153f, 7f, 153f)
    lineTo(16f, 153f)
    quadraticTo(22f, 153f, 23f, 160f)
    lineTo(27f, 182f)
    lineTo(396f, 182f)
    lineTo(410f, 392f)
    close()
}

private val seam = Path().apply {
    moveTo(11f, 208f)
    lineTo(300f, 215f)
    cubicTo(338f, 216f, 332f, 192f, 356f, 192f)
    lineTo(404f, 192f)
    lineTo(404f, 388f)
    quadraticTo(404f, 395f, 397f, 395f)
    lineTo(18f, 395f)
    quadraticTo(11f, 395f, 11f, 388f)
    close()
}

/**
 * The translucent folder. Files slide in one after another and show through the front as
 * soft shapes. The code on the front is the number of files inside, as text and as a
 * real barcode.
 */
@Composable
fun TransferFolder(items: List<FolderItem>, description: String, modifier: Modifier = Modifier) {
    val visible = items.take(slots.size)
    val sheets = visible.mapIndexed { index, item ->
        key(item.id) {
            val drop = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                drop.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow, visibilityThreshold = 0.001f))
            }
            Sheet(remember(item.preview, item.name) { SheetArt.of(item) }, slots[index], drop.value)
        }
    }
    val label = "EMB\u2014%02d".format(items.size.coerceAtMost(99))
    val bars = remember(items.size) { barcode("EMB-%02d".format(items.size.coerceAtMost(99))) }
    val measurer = rememberTextMeasurer()
    val shadow = if (EmberTheme.colors.isDark) 0.5f else 0.16f
    // The front gives a little when something lands in it.
    val settle = remember { Animatable(0f) }
    LaunchedEffect(items.size) {
        if (items.isNotEmpty()) {
            settle.snapTo(1f)
            settle.animateTo(0f, tween(420))
        }
    }
    // With nothing inside, the folder closes up instead of leaving a hole above it.
    val open by animateFloatAsState(if (items.isEmpty()) 0f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "open")
    val top = 140f * (1f - open)

    Canvas(
        modifier.fillMaxWidth().aspectRatio(GRID_W / (GRID_H + 22f - top))
            .semantics { contentDescription = description },
    ) {
        val unit = size.width / GRID_W
        scale(unit, unit, Offset.Zero) {
            withTransform({ translate(0f, -top) }) {
                withTransform({ scale(1f, 0.085f, Offset(207f, 407f)) }) {
                    drawCircle(
                        Brush.radialGradient(0.55f to Color.Black.copy(alpha = shadow), 1f to Color.Transparent, center = Offset(207f, 407f), radius = 222f),
                        222f, Offset(207f, 407f),
                    )
                }
                drawPath(back, Color(0xFFD93A10))
                sheets.asReversed().forEach { drawSheet(it) }
                withTransform({ scale(1f, 1f + settle.value * 0.012f, Offset(207f, 406f)) }) {
                    drawPocket(sheets, bars)
                    val text = measurer.measure(label, EmberType.fact.copy(fontSize = (15f / density / fontScale).sp, lineHeight = (18f / density / fontScale).sp, letterSpacing = 0.sp, color = INK))
                    drawText(text, topLeft = Offset(94f, 364f))
                }
            }
        }
    }
}

private val INK = Color(0xFF1A0A05)

private class Sheet(val art: SheetArt, val slot: Slot, val progress: Float)

/** A sheet's picture and a very small, blurred copy. Scaling that copy up looks like frosted plastic. */
private class SheetArt(val sharp: ImageBitmap, val soft: ImageBitmap) {
    companion object {
        fun of(item: FolderItem): SheetArt {
            val sharp = item.preview?.let(::printed) ?: document(item.name)
            return SheetArt(sharp.asImageBitmap(), blurred(sharp).asImageBitmap())
        }
    }
}

private fun DrawScope.atSlot(sheet: Sheet, block: DrawScope.(Rect) -> Unit) {
    val slot = sheet.slot
    val away = 1f - sheet.progress
    withTransform({
        translate(slot.x, slot.y - away * 330f)
        rotate(slot.angle * (0.35f + 0.65f * sheet.progress), Offset.Zero)
    }) { block(Rect(-slot.w / 2, -slot.h / 2, slot.w / 2, slot.h / 2)) }
}

private fun DrawScope.drawSheet(sheet: Sheet) {
    if (sheet.progress <= 0f) return
    atSlot(sheet) { box ->
        for (i in 1..4) {
            drawRect(Color.Black.copy(alpha = 0.035f), Offset(box.left - i, box.top - i / 2f), Size(box.width + 2 * i, box.height + 2 * i))
        }
        picture(sheet.art.sharp, box, 1f, BlendMode.SrcOver, FilterQuality.High)
    }
}

private fun DrawScope.picture(image: ImageBitmap, box: Rect, alpha: Float, blend: BlendMode, quality: FilterQuality) {
    // Scaled as a transform, because whole-pixel sizes are too coarse on this grid.
    withTransform({
        translate(box.left, box.top)
        scale(box.width / image.width, box.height / image.height, Offset.Zero)
    }) {
        drawImage(
            image, IntOffset.Zero, IntSize(image.width, image.height), IntOffset.Zero, IntSize(image.width, image.height),
            alpha = alpha, blendMode = blend, filterQuality = quality,
        )
    }
}

private fun DrawScope.drawPocket(sheets: List<Sheet>, bars: BooleanArray) {
    drawPath(pocket, Color(0xFFF4471A))
    clipPath(pocket) {
        sheets.asReversed().forEach { sheet ->
            atSlot(sheet) { box ->
                // The part that touches the front reads as slightly lighter plastic with a dark image.
                drawRect(Color.White.copy(alpha = 0.10f), box.topLeft, box.size)
                picture(sheet.art.soft, box, 0.62f, BlendMode.Multiply, FilterQuality.High)
            }
        }
        // Light falls from the upper left; the lower edge is thicker and darker.
        drawRect(
            Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.10f), Color.Transparent, Color.Black.copy(alpha = 0.07f)),
                Offset(0f, 170f), Offset(415f, 406f),
            ),
            Offset(0f, 160f), Size(GRID_W, 250f),
        )
        // The welded spine.
        drawRect(Color(0xFFDB3C10).copy(alpha = 0.75f), Offset(0f, 195f), Size(11f, 211f))
        var y = 199f
        while (y < 402f) {
            drawLine(Color.White.copy(alpha = 0.16f), Offset(1.5f, y), Offset(9.5f, y), 0.7f)
            y += 2.6f
        }
        drawPath(seam, Color(0xFFFF9C7C).copy(alpha = 0.75f), style = Stroke(1.1f))
    }
    drawPath(pocket, Color(0xFFFF8A63).copy(alpha = 0.65f), style = Stroke(1.2f))
    drawLine(Color(0xFFB92E08).copy(alpha = 0.8f), Offset(12f, 405.4f), Offset(403f, 405.4f), 1.4f)

    val width = 54f / bars.size
    bars.forEachIndexed { index, on ->
        if (on) drawRect(INK, Offset(30f + index * width, 356f), Size(width + 0.05f, 24f))
    }
}

private fun barcode(text: String): BooleanArray {
    val matrix = Code128Writer().encode(text, BarcodeFormat.CODE_128, 0, 1)
    return BooleanArray(matrix.width) { matrix[it, 0] }
}

/** A photo with the white border of a print. */
private fun printed(image: ImageBitmap): Bitmap {
    val out = Bitmap.createBitmap(324, 432, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    canvas.drawColor(0xFFF8F7F4.toInt())
    val source = image.asAndroidBitmap()
    val window = android.graphics.Rect(10, 10, 314, 422)
    val zoom = maxOf(window.width() / source.width.toFloat(), window.height() / source.height.toFloat())
    val w = window.width() / zoom
    val h = window.height() / zoom
    val crop = android.graphics.Rect(
        ((source.width - w) / 2).toInt(), ((source.height - h) / 2).toInt(),
        ((source.width + w) / 2).toInt(), ((source.height + h) / 2).toInt(),
    )
    canvas.drawBitmap(source, crop, window, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
    return out
}

/** A plain sheet with ruled lines and the file type, for files without a picture. */
internal fun document(name: String): Bitmap {
    val out = Bitmap.createBitmap(324, 432, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    canvas.drawColor(0xFFF8F7F4.toInt())
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2A2927.toInt()
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
        textSize = 24f
    }
    canvas.drawText(name.substringAfterLast('.', "").uppercase().take(5).ifEmpty { "FILE" }, 28f, 50f, paint)
    var y = 84f
    var line = 0
    while (y < 400f) {
        canvas.drawRect(28f, y, if (line % 6 == 5) 170f else 296f, y + 2.4f, paint)
        y += 22f
        line++
    }
    return out
}

private fun blurred(source: Bitmap): Bitmap {
    val w = 54
    val h = 72
    val small = Bitmap.createScaledBitmap(source, w, h, true)
    var from = IntArray(w * h)
    small.getPixels(from, 0, w, 0, 0, w, h)
    repeat(2) {
        val to = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var sum = 0
            var count = 0
            for (dy in -1..1) for (dx in -1..1) {
                val px = x + dx
                val py = y + dy
                if (px in 0 until w && py in 0 until h) {
                    // Only brightness matters under orange plastic.
                    val c = from[py * w + px]
                    sum += ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10
                    count++
                }
            }
            val v = sum / count
            to[y * w + x] = 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v
        }
        from = to
    }
    return Bitmap.createBitmap(from, w, h, Bitmap.Config.ARGB_8888)
}
