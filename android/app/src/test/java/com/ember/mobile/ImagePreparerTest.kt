package com.ember.mobile

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.ember.mobile.demo.DemoData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/** What Cover and Stamp promise: covered content is not in the copy, and neither is the original file. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImagePreparerTest {
    private val specimen: Bitmap get() = DemoData(RuntimeEnvironment.getApplication()).specimenPicture

    private fun export(source: Bitmap, covers: List<Cover>, stamp: Stamp? = null): Bitmap {
        val jpeg = ImagePreparer.toJpeg(ImagePreparer.render(source, covers, stamp))
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
    }

    @Test
    fun coveredContentDoesNotReachTheExportedFile() {
        // Two pictures that differ only under the cover must export to the same pixels.
        val cover = Cover.between(0.32f, 0.27f, 0.75f, 0.45f)
        val real = specimen
        val altered = real.copy(Bitmap.Config.ARGB_8888, true).apply {
            for (x in (width * 0.33f).toInt()..(width * 0.74f).toInt()) for (y in (height * 0.29f).toInt()..(height * 0.43f).toInt()) {
                setPixel(x, y, if ((x + y) % 3 == 0) Color.RED else Color.GREEN)
            }
        }
        assertFalse(real.sameAs(altered))
        val a = ImagePreparer.toJpeg(ImagePreparer.render(real, listOf(cover), null))
        val b = ImagePreparer.toJpeg(ImagePreparer.render(altered, listOf(cover), null))
        assertTrue("the exported bytes must not depend on what is covered", a.contentEquals(b))
        assertEquals(Color.BLACK, export(real, listOf(cover)).run { getPixel(width / 2, (height * 0.36f).toInt()) })
    }

    @Test
    fun theOriginalPictureIsNotChanged() {
        val source = specimen.copy(Bitmap.Config.ARGB_8888, true)
        val before = source.copy(Bitmap.Config.ARGB_8888, false)
        ImagePreparer.render(source, listOf(Cover(0f, 0f, 1f, 1f)), Stamp("x", "y", 0.5f, 0.5f))
        assertTrue(before.sameAs(source))
    }

    @Test
    fun theCopyCarriesNothingFromTheOriginalFile() {
        val jpeg = ImagePreparer.toJpeg(specimen)
        val file = File.createTempFile("ember-test", ".jpg").apply { writeBytes(jpeg + "PRIVATE_VIDEO".toByteArray()) }
        try {
            val copy = ImagePreparer.toJpeg(ImagePreparer.render(ImagePreparer.decodeFile(file)!!, emptyList(), Stamp("Demo", "today", 0.5f, 0.5f)))
            assertFalse(String(copy, Charsets.ISO_8859_1).contains("PRIVATE"))
            assertFalse(String(copy, Charsets.ISO_8859_1).contains("Exif"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun aVisibleCodeIsPointedOutUntilItIsCovered() {
        val card = specimen
        val codes = ImagePreparer.uncoveredCodes(card, emptyList())
        assertEquals(1, codes.size)
        // The suggested cover must make the code unreadable, not only touch it.
        assertTrue(ImagePreparer.uncoveredCodes(ImagePreparer.render(card, codes, null), emptyList()).isEmpty())
        assertTrue(ImagePreparer.uncoveredCodes(card, codes).isEmpty())
    }

    @Test
    fun aStampStaysOnThePictureWhereverItIsPut() {
        val blank = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        for ((x, y) in listOf(0f to 0f, 1f to 1f, 0.5f to 0.5f)) {
            val out = ImagePreparer.render(blank, emptyList(), Stamp("For a very long purpose that goes on and on", "27 Dec 2026", x, y))
            val border = (0 until 600).flatMap { listOf(out.getPixel(it, 0), out.getPixel(it, 399)) } + (0 until 400).flatMap { listOf(out.getPixel(0, it), out.getPixel(599, it)) }
            assertTrue("stamp is cut off at $x, $y", border.all { it == Color.WHITE })
        }
    }

    @Test
    fun largePicturesAreScaledForPhonesWithLittleMemory() {
        val wide = Bitmap.createBitmap(4_800, 600, Bitmap.Config.RGB_565)
        assertEquals(ImagePreparer.MAX_SIDE, ImagePreparer.render(wide, emptyList(), null).width)
    }

    /**
     * The strict version: whatever is under the covers, the exported file is the same byte
     * for byte. So nothing in it can depend on, or reveal, what was covered.
     */
    @Test
    fun theExportedFileDoesNotDependOnAnythingUnderTheCovers() {
        val random = Random(20261227)
        // Small, odd, and large enough to be scaled down by an awkward factor.
        for ((w, h) in listOf(640 to 400, 333 to 517, 3_701 to 1_203, 1_201 to 4_111)) {
            repeat(3) {
                val covers = List(1 + random.nextInt(3)) {
                    Cover.between(random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat())
                }
                val pixels = IntArray(w * h) { 0xFF000000.toInt() or random.nextInt(0x1000000) }
                val changed = pixels.copyOf()
                var under = 0
                for (y in 0 until h) for (x in 0 until w) {
                    // Every pixel the cover touches, also in part.
                    val covered = covers.any { x + 1 > it.left * w && x < it.right * w && y + 1 > it.top * h && y < it.bottom * h }
                    if (covered) {
                        changed[y * w + x] = pixels[y * w + x] xor 0xFFFFFF
                        under++
                    }
                }
                assertTrue(under > 0)
                val a = ImagePreparer.toJpeg(ImagePreparer.render(Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888), covers, null))
                val b = ImagePreparer.toJpeg(ImagePreparer.render(Bitmap.createBitmap(changed, w, h, Bitmap.Config.ARGB_8888), covers, null))
                assertTrue("$w x $h $covers", a.contentEquals(b))
            }
        }
    }
}
