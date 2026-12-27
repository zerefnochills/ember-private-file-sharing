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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.content.res.ResourcesCompat
import com.ember.mobile.R
import kotlinx.coroutines.delay

/** A file as the folder shows it. [preview] is a small local picture, or null for a plain sheet. */
data class FolderItem(val id: String, val name: String, val preview: ImageBitmap? = null)

/** Where a sheet rests: centre, width, height and angle. Later files sit further back. */
internal class Slot(val x: Float, val y: Float, val w: Float, val h: Float, val angle: Float)

private val slots = listOf(
    Slot(138f, 206f, 216f, 290f, -8.5f),
    Slot(306f, 214f, 164f, 262f, 8f),
    Slot(284f, 152f, 216f, 290f, 5f),
)

/**
 * The translucent folder. Files slide in one after another, press the front out a little as
 * they land, and lift out again when they are removed. The code on the front is the number
 * of files inside, as text and as a real barcode.
 *
 * The plastic is drawn once into bitmaps by [FolderPlastic]. A frame is then a few bitmap
 * copies, with no blur, blend mode or layer, so it stays cheap on slow phones.
 */
@Composable
fun TransferFolder(items: List<FolderItem>, description: String, modifier: Modifier = Modifier) {
    val dark = EmberTheme.colors.isDark
    val context = LocalContext.current
    remember { ResourcesCompat.getFont(context, R.font.mono_regular)?.also { FolderPlastic.mono = it } }
    val visible = items.take(slots.size)
    // Sheets on their way out stay here until they have left.
    val held = remember { mutableStateListOf<FolderItem>() }
    LaunchedEffect(visible) {
        held.removeAll { old -> visible.any { it.id == old.id } }
        held.addAll(visible)
    }
    val drawn = visible + held.filter { old -> visible.none { it.id == old.id } }
    val sheets = drawn.map { item ->
        key(item.id) {
            val inside = visible.any { it.id == item.id }
            val drop = remember { Animatable(0f) }
            LaunchedEffect(inside) {
                if (inside) {
                    drop.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 190f, visibilityThreshold = 0.0005f))
                } else {
                    drop.animateTo(0f, tween(240))
                    held.removeAll { it.id == item.id }
                }
            }
            val slot = remember(inside) { mutableSlot(visible.indexOfFirst { it.id == item.id }) }
            val place = visible.indexOfFirst { it.id == item.id }.takeIf { it >= 0 }?.also { slot[0] = it } ?: slot[0]
            Sheet(remember(item.preview, item.name) { SheetArt.of(item) }, slots[place.coerceIn(slots.indices)], drop.value)
        }
    }
    val bulge = remember { Animatable(0f) }
    LaunchedEffect(items.size) {
        if (items.isEmpty()) return@LaunchedEffect
        delay(170)
        bulge.animateTo(1f, tween(110))
        bulge.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 260f))
    }
    // With nothing inside, the folder closes up instead of leaving a hole above it.
    val open by animateFloatAsState(if (items.isEmpty()) 0f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "open")
    val top = 140f * (1f - open)

    Canvas(
        modifier.fillMaxWidth().aspectRatio(FolderPlastic.WIDTH / (FolderPlastic.HEIGHT + 26f - top)).semantics { contentDescription = description },
    ) {
        val unit = size.width / FolderPlastic.WIDTH
        val plastic = FolderPlastic.at(unit)
        scale(unit, unit, Offset.Zero) {
            withTransform({ translate(0f, -top) }) {
                layer(plastic.shadow(dark))
                layer(plastic.back)
                sheets.asReversed().forEach { sheet(it.art, it.slot, it.progress) }
                // Pressed from inside, the front comes slightly towards the viewer.
                withTransform({ scale(1f + bulge.value * 0.004f, 1f + bulge.value * 0.016f, Offset(207f, 406f)) }) {
                    layer(plastic.front)
                    plastic.inPocket(this) {
                        sheets.asReversed().forEach { frosted(it.art, it.slot, it.progress) }
                    }
                    layer(plastic.gloss)
                    layer(plastic.label(items.size))
                }
            }
        }
    }
}

private fun mutableSlot(index: Int) = intArrayOf(index)

internal class Sheet(val art: SheetArt, val slot: Slot, val progress: Float)

/** Draws a layer that was rendered for the whole grid. */
internal fun DrawScope.layer(layer: Plastic.Layer) = picture(layer.image, layer.area, FilterQuality.Low)

private fun DrawScope.atSlot(slot: Slot, progress: Float, block: DrawScope.(Rect) -> Unit) {
    withTransform({
        translate(slot.x, slot.y - (1f - progress) * 185f)
        // A falling sheet is almost straight. It leans to its resting angle as it lands.
        rotate(slot.angle * (0.3f + 0.7f * progress), Offset.Zero)
    }) { block(Rect(-slot.w / 2, -slot.h / 2, slot.w / 2, slot.h / 2)) }
}

internal fun DrawScope.sheet(art: SheetArt, slot: Slot, progress: Float) {
    if (progress <= 0f) return
    atSlot(slot, progress) { box ->
        // The shadow falls to the lower right, on the sheet behind.
        val alpha = appearing(progress)
        picture(SheetArt.shadow, Rect(box.left - 9f, box.top - 6f, box.right + 13f, box.bottom + 16f), FilterQuality.Low, alpha)
        val clear = SheetArt.CLEAR * box.width / (art.sharp.width - 2 * SheetArt.CLEAR)
        picture(art.sharp, box.inflate(clear), FilterQuality.High, alpha)
    }
}

internal fun DrawScope.frosted(art: SheetArt, slot: Slot, progress: Float) {
    if (progress <= 0f) return
    atSlot(slot, progress) { box -> picture(art.frost, box, FilterQuality.Low, appearing(progress)) }
}

/** A sheet comes into view in the first part of its fall, before it could touch the bar above. */
private fun appearing(progress: Float) = (progress * 2.6f).coerceIn(0f, 1f)

internal fun DrawScope.picture(image: ImageBitmap, box: Rect, quality: FilterQuality, alpha: Float = 1f) {
    // Scaled as a transform, because whole-pixel sizes are too coarse on this grid.
    withTransform({
        translate(box.left, box.top)
        scale(box.width / image.width, box.height / image.height, Offset.Zero)
    }) {
        val size = IntSize(image.width, image.height)
        drawImage(image, IntOffset.Zero, size, IntOffset.Zero, size, alpha = alpha, filterQuality = quality)
    }
}

/** A sheet as it looks in the open, and as it looks through the plastic. */
internal class SheetArt(val sharp: ImageBitmap, val frost: ImageBitmap) {
    companion object {
        fun of(item: FolderItem): SheetArt = of(item.preview?.let(::printed) ?: document(item.name))

        fun of(sharp: Bitmap) = SheetArt(withClearEdge(sharp).asImageBitmap(), frost(sharp).asImageBitmap())

        /** A turned bitmap has stepped edges. With a clear border, the edge is smoothed like the rest. */
        private fun withClearEdge(sharp: Bitmap): Bitmap {
            val out = Bitmap.createBitmap(sharp.width + 2 * CLEAR, sharp.height + 2 * CLEAR, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(out).drawBitmap(sharp, CLEAR.toFloat(), CLEAR.toFloat(), null)
            return out
        }

        const val CLEAR = 2

        /** A soft shadow for any sheet, stretched to fit. */
        val shadow: ImageBitmap by lazy {
            val w = 48
            val h = 64
            val edge = 4.5f
            val pixels = IntArray(w * h) { i ->
                val x = i % w + 0.5f
                val y = i / w + 0.5f
                val inside = minOf(minOf(x, w - x) / edge, minOf(y, h - y) / edge).coerceIn(0f, 1f)
                (0.30f * inside * inside * 255).toInt() shl 24
            }
            Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
}

private val THROUGH_DARK = 0xFF8A2208.toInt()
private val THROUGH_MID = 0xFFD93A0E.toInt()
private val THROUGH_LIGHT = 0xFFFF5524.toInt()

/**
 * What orange plastic does to a sheet: brightness becomes a depth of orange, and detail gets
 * softer towards the bottom, where the sheet lies further from the front.
 */
private fun frost(source: Bitmap): Bitmap {
    val w = 135
    val h = 180
    val small = Bitmap.createScaledBitmap(source, w, h, true)
    val argb = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
    val sharp = FloatArray(w * h) { i -> argb[i].let { ((it shr 16 and 255) * 3 + (it shr 8 and 255) * 6 + (it and 255)) / 2550f } }
    val near = blur(sharp, w, h, 1)
    val far = blur(blur(near, w, h, 3), w, h, 3)
    val out = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val depth = ((y - h * 0.38f) / (h * 0.55f)).coerceIn(0f, 1f)
        val light = near[i] + (far[i] - near[i]) * depth
        val edge = minOf(x + 1, w - x, y + 1, h - y)
        val cover = (0.86f - 0.16f * depth) * (edge / 3f).coerceAtMost(1f)
        val tint = if (light < 0.5f) mix(THROUGH_DARK, THROUGH_MID, light * 2) else mix(THROUGH_MID, THROUGH_LIGHT, light * 2 - 1)
        (cover * 255).toInt() shl 24 or (tint and 0xFFFFFF)
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

private fun mix(a: Int, b: Int, t: Float): Int {
    fun part(shift: Int) = ((a shr shift and 255) + ((b shr shift and 255) - (a shr shift and 255)) * t).toInt() shl shift
    return part(16) or part(8) or part(0)
}

/** A box blur, once across and once down. */
private fun blur(source: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
    fun pass(from: FloatArray, length: Int, lines: Int, step: Int, jump: Int) = FloatArray(from.size).also { to ->
        for (line in 0 until lines) {
            for (at in 0 until length) {
                var sum = 0f
                for (d in -radius..radius) sum += from[line * jump + (at + d).coerceIn(0, length - 1) * step]
                to[line * jump + at * step] = sum / (radius * 2 + 1)
            }
        }
    }
    return pass(pass(source, w, h, 1, w), h, w, w, 1)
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
