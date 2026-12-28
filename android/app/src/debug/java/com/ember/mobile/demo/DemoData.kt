package com.ember.mobile.demo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import com.ember.mobile.DropState
import com.ember.mobile.Picture
import com.ember.mobile.R
import com.ember.mobile.ui.screens.UiFile
import com.ember.mobile.ui.screens.UiTransfer

/** Drawn for this project. The specimen card is invented and says so on its face. */
class DemoData(context: Context) {
    private fun picture(id: Int): Bitmap = BitmapFactory.decodeResource(context.resources, id, BitmapFactory.Options().apply { inScaled = false })

    private val context = context.applicationContext
    val specimenPicture = Picture(picture(R.drawable.demo_specimen))
    private val facadePreview = picture(R.drawable.demo_facade).asImageBitmap()

    val facade = UiFile("facade", "Facade.jpg", "7.6 MB", facadePreview, CHECKED, isPicture = true)
    val poster = UiFile("poster", "Poster.png", "5.1 MB", picture(R.drawable.demo_poster).asImageBitmap(), CHECKED, isPicture = true)
    val brief = UiFile("brief", "Brief.pdf", "5.7 MB", null, CHECKED)
    val specimen = UiFile("specimen", "Specimen card.jpg", "1.2 MB", specimenPicture.bitmap.asImageBitmap(), CHECKED, isPicture = true)
    val contract = UiFile("contract", "Signed contract.pdf", "0.4 MB", null, warning = "Signed PDF. Hidden details were left in.")

    val all = listOf(facade, poster, brief, specimen, contract)

    val transfers = listOf(
        UiTransfer("t1", "Studio assets", "3 files\u00a0\u00b7 18.4\u00a0MB", DropState.Waiting, true, "4h left", 0.66f, until = "18:40", preview = facadePreview, checkedAt = "14:30"),
        UiTransfer("t2", "Notes.pdf", "1 file\u00a0\u00b7 0.3\u00a0MB", DropState.Opened, true, endedAt = "14:32", until = "17:05", checkedAt = "14:30"),
        UiTransfer("t3", "Flat viewing", "2 files\u00a0\u00b7 1.6\u00a0MB", DropState.Waiting, false, "9h left", 0.78f, until = "23:55", preview = specimen.preview, checkedAt = "14:30"),
        UiTransfer("t4", "Message", "0.1 kB", DropState.Expired, true, endedAt = "12:00", until = "12:00", checkedAt = "14:30"),
        UiTransfer("t5", "Poster.png", "1 file\u00a0\u00b7 5.1\u00a0MB", DropState.Revoked, true, endedAt = "11:18", until = "16:00", preview = poster.preview, checkedAt = "14:30"),
        UiTransfer("t6", "Invoice.pdf", "1 file\u00a0\u00b7 0.2\u00a0MB", DropState.OpeningLapsed, true, endedAt = "10:41", until = "15:30", checkedAt = "14:30"),
    )

    companion object {
        private const val CHECKED = "Hidden details removed: location, camera, author."
        const val LINK = "EMBER DEMO. This is not a real link and opens nothing."
        const val REQUEST = "EMBER DEMO. This is not a real request and receives nothing."
        const val ADDRESS = "links.example.org"

        fun total(files: List<UiFile>): String = "%.1f MB".format(java.util.Locale.ENGLISH, files.sumOf { it.size.substringBefore(' ').toDouble() })
    }
}
