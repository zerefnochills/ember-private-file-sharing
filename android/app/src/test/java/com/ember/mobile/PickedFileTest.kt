package com.ember.mobile

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Other apps describe their files with varying care. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PickedFileTest {
    class Gallery : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any?>("photo.jpg", listed)) }
        override fun getType(uri: Uri) = "image/jpeg"
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun pick(bytes: Int, size: Long?): PickedFile {
        file = File.createTempFile("picked", ".jpg").apply { writeBytes(ByteArray(bytes)) }
        listed = size
        Robolectric.setupContentProvider(Gallery::class.java, "gallery")
        return try {
            queryPickedFile(app, Uri.parse("content://gallery/1"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun theSizeComesFromTheFileWhenTheListingIsMissingOrBehind() {
        assertEquals(1_234, pick(1_234, null).size)
        assertEquals(1_234, pick(1_234, 0).size)
        assertEquals(1_234, pick(1_234, 99).size)
    }

    @Test
    fun anEmptyFileIsExplained() {
        val error = assertThrows(UnknownFileSize::class.java) { pick(0, null) }
        assertEquals(app.getString(R.string.error_unknown_size), transferErrorMessage(app.resources, error))
    }

    private companion object {
        lateinit var file: File
        var listed: Long? = null
    }
}
