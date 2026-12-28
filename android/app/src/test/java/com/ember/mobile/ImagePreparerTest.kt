package com.ember.mobile

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.ember.mobile.demo.DemoData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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
    private val specimen: Bitmap get() = DemoData(RuntimeEnvironment.getApplication()).specimenPicture.bitmap

    private fun export(source: Bitmap, covers: List<Cover>, stamp: Stamp? = null): Bitmap {
        val jpeg = ImagePreparer.toJpeg(ImagePreparer.render(Picture(source), covers, stamp))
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
        val a = ImagePreparer.toJpeg(ImagePreparer.render(Picture(real), listOf(cover), null))
        val b = ImagePreparer.toJpeg(ImagePreparer.render(Picture(altered), listOf(cover), null))
        assertTrue("the exported bytes must not depend on what is covered", a.contentEquals(b))
        assertEquals(Color.BLACK, export(real, listOf(cover)).run { getPixel(width / 2, (height * 0.36f).toInt()) })
    }

    @Test
    fun theOriginalPictureIsNotChanged() {
        val source = specimen.copy(Bitmap.Config.ARGB_8888, true)
        val before = source.copy(Bitmap.Config.ARGB_8888, false)
        ImagePreparer.render(Picture(source), listOf(Cover(0f, 0f, 1f, 1f)), Stamp("x", "y", 0.5f, 0.5f))
        assertTrue(before.sameAs(source))
    }

    @Test
    fun theCopyCarriesNothingFromTheOriginalFile() {
        val jpeg = ImagePreparer.toJpeg(specimen)
        val file = File.createTempFile("ember-test", ".jpg").apply { writeBytes(jpeg + "PRIVATE_VIDEO".toByteArray()) }
        try {
            val copy = ImagePreparer.toJpeg(ImagePreparer.render(ImagePreparer.open(file)!!, emptyList(), Stamp("Demo", "today", 0.5f, 0.5f)))
            assertFalse(String(copy, Charsets.ISO_8859_1).contains("PRIVATE"))
            assertFalse(String(copy, Charsets.ISO_8859_1).contains("Exif"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun aStampStaysOnThePictureWhereverItIsPut() {
        val blank = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        for ((x, y) in listOf(0f to 0f, 1f to 1f, 0.5f to 0.5f)) {
            val out = ImagePreparer.render(Picture(blank), emptyList(), Stamp("For a very long purpose that goes on and on", "27 Dec 2026", x, y))
            val border = (0 until 600).flatMap { listOf(out.getPixel(it, 0), out.getPixel(it, 399)) } + (0 until 400).flatMap { listOf(out.getPixel(0, it), out.getPixel(599, it)) }
            assertTrue("stamp is cut off at $x, $y", border.all { it == Color.WHITE })
        }
    }

    @Test
    fun largePicturesAreScaledForPhonesWithLittleMemory() {
        val wide = Bitmap.createBitmap(4_800, 600, Bitmap.Config.RGB_565)
        assertEquals(ImagePreparer.MAX_SIDE, ImagePreparer.render(Picture(wide), emptyList(), null).width)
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
                val a = ImagePreparer.toJpeg(ImagePreparer.render(Picture(Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)), covers, null))
                val b = ImagePreparer.toJpeg(ImagePreparer.render(Picture(Bitmap.createBitmap(changed, w, h, Bitmap.Config.ARGB_8888)), covers, null))
                assertTrue("$w x $h $covers", a.contentEquals(b))
            }
        }
    }

    /**
     * A photo mixes its pixels in blocks, so letters reach further than they look. Two photos of
     * different numbers must still give the same file when the cover is drawn tight.
     */
    @Test
    fun aTightCoverAlsoHidesTheTracesInTheBlocksAroundIt() {
        fun photo(number: String): File {
            val page = Bitmap.createBitmap(1_237, 803, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(page).apply {
                drawColor(0xFFEDE8DC.toInt())
                drawText(number, 203f, 405f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 48f; color = 0xFF141E46.toInt() })
            }
            return File.createTempFile("ember-photo", ".jpg").apply { outputStream().use { page.compress(Bitmap.CompressFormat.JPEG, 60, it) } }
        }
        val cover = listOf(Cover(200f / 1_237, 362f / 803, 560f / 1_237, 418f / 803))
        val files = listOf("4821 9930", "7756 1204").map(::photo)
        try {
            val (a, b) = files.map { ImagePreparer.toJpeg(ImagePreparer.render(ImagePreparer.open(it)!!, cover, null)) }
            assertFalse("the photos differ", files[0].readBytes().contentEquals(files[1].readBytes()))
            assertTrue(a.contentEquals(b))
        } finally {
            files.forEach { it.delete() }
        }
    }

    @Test
    fun aCoverGrowsOnlyAsFarAsItHasTo() {
        val picture = Picture(Bitmap.createBitmap(1_600, 1_600, Bitmap.Config.RGB_565))
        val drawn = Cover(0.30f, 0.30f, 0.60f, 0.40f)
        val grown = picture.grown(drawn)
        val sides = listOf(drawn.left - grown.left, drawn.top - grown.top, grown.right - drawn.right, grown.bottom - drawn.bottom)
        assertTrue("$sides", sides.all { it * 1_600 in 3.9f..20.5f })
        assertEquals(Cover(0f, 0f, 1f, 1f), picture.grown(Cover(0f, 0f, 1f, 1f)))
    }

    @Test
    fun everyStampSettingStaysOnThePictureAndMakesADifference() {
        val blank = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        fun made(stamp: Stamp) = ImagePreparer.render(Picture(blank), emptyList(), stamp)
        fun ink(picture: Bitmap): Int {
            val pixels = IntArray(900 * 600).also { picture.getPixels(it, 0, 900, 0, 0, 900, 600) }
            return pixels.count { it != Color.WHITE }
        }
        val usual = Stamp("For flat viewing only", "27 Dec 2026", 0.5f, 0.5f)
        for (size in listOf(0.6f, 1f, 2f)) for (angle in listOf(-45f, -7f, 0f, 45f)) for (x in listOf(0f, 1f)) {
            val out = made(usual.copy(size = size, angle = angle, x = x, y = x))
            val border = (0 until 900).flatMap { listOf(out.getPixel(it, 0), out.getPixel(it, 599)) } + (0 until 600).flatMap { listOf(out.getPixel(0, it), out.getPixel(899, it)) }
            assertTrue("cut off: size $size, angle $angle, at $x", border.all { it == Color.WHITE })
        }
        assertTrue(ink(made(usual.copy(size = 1.6f))) > ink(made(usual)))
        assertTrue("without a date there is less to draw", ink(made(usual.copy(date = ""))) < ink(made(usual)))
        assertFalse(made(usual.copy(strength = 0.4f)).sameAs(made(usual)))
        // The repeated stamp reaches every quarter of the picture.
        val all = made(usual.copy(repeated = true))
        for (qx in 0..1) for (qy in 0..1) {
            val part = Bitmap.createBitmap(all, qx * 450, qy * 300, 450, 300)
            val pixels = IntArray(450 * 300).also { part.getPixels(it, 0, 450, 0, 0, 450, 300) }
            assertTrue("quarter $qx $qy", pixels.any { it != Color.WHITE })
        }
    }

    @Test
    fun aStampNeverUncoversAnything() {
        val covers = listOf(Cover(0.1f, 0.1f, 0.9f, 0.9f))
        val stamp = Stamp("For flat viewing only", "27 Dec 2026", 0.5f, 0.5f, strength = 0.3f)
        val real = specimen
        val altered = real.copy(Bitmap.Config.ARGB_8888, true).apply { setPixel(width / 2, height / 2, Color.GREEN) }
        assertTrue(ImagePreparer.toJpeg(ImagePreparer.render(Picture(real), covers, stamp)).contentEquals(ImagePreparer.toJpeg(ImagePreparer.render(Picture(altered), covers, stamp))))
    }

    /** Copies for tools/cover-check, which looks at them without any of this code. */
    @Test
    fun copiesForTheIndependentCheck() {
        val from = File(System.getenv("EMBER_COVER_CASES") ?: "missing")
        val to = File(System.getenv("EMBER_COVER_OUT") ?: "missing")
        assumeTrue(File(from, "cases.json").exists())
        to.mkdirs()
        val cache = File.createTempFile("ember-cases", "").apply { delete(); mkdirs() }
        CoverCases.export(from, to, cache)
        assertTrue("no private copies stay behind", cache.listFiles().orEmpty().isEmpty())
    }
}
