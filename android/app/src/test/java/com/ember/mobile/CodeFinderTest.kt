package com.ember.mobile

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.ember.mobile.demo.DemoData
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A code that stays visible can give away what the covers hide. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CodeFinderTest {
    private fun code(format: BarcodeFormat, text: String, width: Int, height: Int): Bitmap {
        val matrix = MultiFormatWriter().encode(text, format, width, height)
        return Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888).apply {
            for (x in 0 until matrix.width) for (y in 0 until matrix.height) setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
        }
    }

    /** A page with text around the code, so that it has to be found and not only read. */
    private fun page(code: Bitmap, left: Float, top: Float, turn: Float = 0f): Picture {
        val page = Bitmap.createBitmap(1_500, 1_100, Bitmap.Config.ARGB_8888)
        Canvas(page).apply {
            drawColor(0xFFF1EEE6.toInt())
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f }
            for (line in 0..4) drawText("Name, address and other printed lines $line", 60f, 80f + line * 48f, ink)
            drawBitmap(code, Matrix().apply { setRotate(turn, code.width / 2f, code.height / 2f); postTranslate(left, top) }, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return Picture(page)
    }

    /** The browser looks for codes with its own code. It is tested with the same pages. */
    private fun share(what: String, picture: Picture, x: Float, y: Float) {
        val folder = java.io.File(System.getenv("EMBER_CODE_PAGES") ?: return).apply { mkdirs() }
        java.io.File(folder, "$what@${(x * 1_000).toInt()},${(y * 1_000).toInt()}.png").outputStream().use { picture.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun check(what: String, picture: Picture, x: Float, y: Float) {
        share(what, picture, x, y)
        val found = CodeFinder.find(picture)
        assertTrue("$what was not found at $x, $y: $found", found.any { it.contains(x, y) })
        assertTrue("$what: the suggestion covers half the page: $found", found.all { (it.right - it.left) * (it.bottom - it.top) < 0.5f })
        assertEquals(found, CodeFinder.visible(found, picture, emptyList()))
        assertTrue(CodeFinder.visible(found, picture, found).isEmpty())
        val left = CodeFinder.find(Picture(ImagePreparer.render(picture, found, null)))
        assertTrue("$what can still be found after covering it: $left", left.isEmpty())
    }

    @Test
    fun qrCodesOfAllSizesAreFound() {
        check("small", page(code(BarcodeFormat.QR_CODE, "https://example.org", 160, 160), 1_200f, 850f), 1_280f / 1_500, 930f / 1_100)
        check("dense", page(code(BarcodeFormat.QR_CODE, "0123456789ABCDEF".repeat(70), 520, 520), 800f, 420f), 1_060f / 1_500, 680f / 1_100)
        check("turned", page(code(BarcodeFormat.QR_CODE, "https://example.org/turned", 320, 320), 900f, 500f, 24f), 1_060f / 1_500, 660f / 1_100)
    }

    @Test
    fun aCodeThatIsTooBlurredToReadIsStillPointedOut() {
        val sharp = code(BarcodeFormat.QR_CODE, "0123456789ABCDEF".repeat(30), 460, 460)
        val tiny = Bitmap.createScaledBitmap(sharp, 118, 118, true)
        val picture = page(Bitmap.createScaledBitmap(tiny, 460, 460, true), 800f, 480f)
        share("blurred", picture, 1_030f / 1_500, 710f / 1_100)
        assertTrue(CodeFinder.find(picture).any { it.contains(1_030f / 1_500, 710f / 1_100) })
    }

    @Test
    fun otherCodesAreFoundWithTheirWholeHeight() {
        for ((format, text) in listOf(
            BarcodeFormat.CODE_128 to "EMBER-0042-TEST", BarcodeFormat.EAN_13 to "4006381333931", BarcodeFormat.CODE_39 to "EMBER42", BarcodeFormat.ITF to "30712345000010",
        )) {
            val picture = page(code(format, text, 620, 180), 420f, 640f)
            check("$format", picture, 730f / 1_500, 730f / 1_100)
            val cover = CodeFinder.find(picture).single()
            assertTrue("$format from ${cover.top * 1_100} to ${cover.bottom * 1_100}", cover.top * 1_100 <= 642 && cover.bottom * 1_100 >= 818)
        }
        check("PDF417", page(code(BarcodeFormat.PDF_417, "Name, address, date of birth and more", 620, 220), 420f, 640f), 730f / 1_500, 730f / 1_100)
        check("Aztec", page(code(BarcodeFormat.AZTEC, "EMBER TEST 42", 240, 240), 900f, 640f), 1_020f / 1_500, 760f / 1_100)
    }

    @Test
    fun aBarcodeOnItsSideIsCoveredToo() {
        val lying = code(BarcodeFormat.CODE_128, "EMBER-0042-TEST", 560, 150)
        val standing = Bitmap.createBitmap(lying, 0, 0, lying.width, lying.height, Matrix().apply { setRotate(90f) }, false)
        check("standing", page(standing, 1_100f, 380f), 1_175f / 1_500, 660f / 1_100)
    }

    @Test
    fun everyCodeOnAPageCountsAndPartsOfACodeCountAsVisible() {
        val both = page(code(BarcodeFormat.QR_CODE, "one", 260, 260), 900f, 700f)
        Canvas(both.bitmap).drawBitmap(code(BarcodeFormat.CODE_128, "EMBER-TWO", 480, 140), 120f, 760f, null)
        val found = CodeFinder.find(both)
        assertEquals("$found", 2, found.size)
        val qr = found.first { it.contains(1_030f / 1_500, 830f / 1_100) }
        val half = qr.copy(right = (qr.left + qr.right) / 2)
        assertTrue(qr in CodeFinder.visible(found, both, listOf(half)))
        // Two covers that meet hide it together.
        assertTrue(qr !in CodeFinder.visible(found, both, listOf(half, half.copy(left = half.right, right = qr.right))))
    }

    @Test
    fun aPageWithoutCodesRaisesNoAlarm() {
        val data = DemoData(RuntimeEnvironment.getApplication())
        assertEquals(1, CodeFinder.find(data.specimenPicture).size)
        val plain = page(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888), 0f, 0f)
        assertEquals(emptyList<Cover>(), CodeFinder.find(plain))
    }
}
