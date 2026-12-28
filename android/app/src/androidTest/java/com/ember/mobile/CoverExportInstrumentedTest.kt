package com.ember.mobile

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ember.mobile.ui.screens.Preparation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Takes a photo through the same steps as the app, and looks at the file that would be sent. */
@RunWith(AndroidJUnit4::class)
class CoverExportInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** A document photo as a phone stores it: turned sideways, with a place and a camera model. */
    private fun photo(secret: String): File {
        val upright = Bitmap.createBitmap(1_500, 2_700, Bitmap.Config.ARGB_8888)
        Canvas(upright).apply {
            drawColor(Color.WHITE)
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 150f }
            drawText("PUBLIC LINE", 200f, 500f, ink)
            drawText(secret, 200f, 1_500f, ink)
        }
        val sideways = Bitmap.createBitmap(upright, 0, 0, 1_500, 2_700, android.graphics.Matrix().apply { setRotate(-90f) }, false)
        val file = File(context.cacheDir, "cover-test-${secret.hashCode()}.jpg")
        file.outputStream().use { sideways.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, "6")
            setAttribute(ExifInterface.TAG_MODEL, "TEST CAMERA")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "12/1,34/1,56/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            saveAttributes()
        }
        return file
    }

    /** Offers the photo as the gallery does. The app accepts files in no other way. */
    private fun share(photo: File): Uri {
        val row = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "ID card 0000 1111 2222 ${photo.name}")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        }
        val uri = checkNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, row))
        checkNotNull(context.contentResolver.openOutputStream(uri)).use { out -> photo.inputStream().use { it.copyTo(out) } }
        return uri
    }

    private fun settle(controller: EmberController, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < end) {
            instrumentation.waitForIdleSync()
            var ready = false
            instrumentation.runOnMainSync { ready = !controller.busy && done() }
            if (ready) return
            Thread.sleep(100)
        }
        throw AssertionError("The app did not finish: ${controller.notice?.text}")
    }

    private fun exported(secret: String, covers: List<Cover>): Pair<ByteArray, String> {
        val photo = photo(secret)
        val shared = share(photo)
        lateinit var controller: EmberController
        instrumentation.runOnMainSync { controller = EmberController(context) }
        try {
            instrumentation.runOnMainSync { controller.stage(listOf(shared)) }
            settle(controller) { controller.staged.isNotEmpty() }
            val first = controller.staged.single().file.file
            instrumentation.runOnMainSync { controller.prepare(controller.staged.single().id) }
            settle(controller) { controller.picture != null }
            assertTrue("the photo is shown upright", controller.picture!!.height > controller.picture!!.width)
            instrumentation.runOnMainSync { controller.usePreparation(Preparation(covers)) }
            settle(controller) { controller.preparation.covers.isNotEmpty() && controller.staged.single().file.file != first }
            assertFalse("the uncovered copy must be gone", first.exists())
            return controller.staged.single().file.file.readBytes() to controller.fileName
        } finally {
            instrumentation.runOnMainSync { controller.close() }
            photo.delete()
            context.contentResolver.delete(shared, null, null)
        }
    }

    @Test
    fun theFileThatIsSentHoldsNothingFromUnderACover() {
        // Tight around the line: the app adds what the photo's compression needs.
        val covers = listOf(Cover(0.13f, 0.505f, 0.90f, 0.565f))
        val (a, name) = exported("0000 1111 2222", covers)
        val (b, _) = exported("9999 8888 7777", covers)

        assertTrue("two different numbers under the cover must give the same file", a.contentEquals(b))
        assertEquals(context.getString(R.string.prepared_name), name)

        val text = String(a, Charsets.ISO_8859_1)
        for (trace in listOf("Exif", "TEST CAMERA", "GPS")) assertFalse(trace, text.contains(trace))

        val picture = BitmapFactory.decodeByteArray(a, 0, a.size)
        assertNotNull(picture)
        var brightest = 0
        for (y in (picture.height * 0.507).toInt()..(picture.height * 0.563).toInt() step 3) {
            for (x in (picture.width * 0.14).toInt()..(picture.width * 0.89).toInt() step 3) brightest = maxOf(brightest, Color.red(picture.getPixel(x, y)))
        }
        assertTrue("the cover is solid black, brightest was $brightest", brightest <= 4)
        // And the rest is still there, so this did not pass because everything is black.
        val line = (0 until picture.width).any { Color.red(picture.getPixel(it, (picture.height * 0.17).toInt())) < 80 }
        assertTrue("the public line is still readable", line)
    }

    /** Copies made on this device for tools/cover-check: see scripts in that folder. */
    @Test
    fun copiesForTheIndependentCheck() {
        val folder = InstrumentationRegistry.getArguments().getString("cover_cases")
        org.junit.Assume.assumeTrue(folder != null)
        val to = File(context.getExternalFilesDir(null), "cover-out").apply { deleteRecursively(); mkdirs() }
        CoverCases.export(File(folder!!), to, context.cacheDir)
        assertEquals(36, to.list()!!.size)
    }
}
