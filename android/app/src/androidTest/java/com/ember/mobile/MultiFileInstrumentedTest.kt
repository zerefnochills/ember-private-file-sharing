package com.ember.mobile

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ember.mobile.ui.screens.SendOptions
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Drives the app's own controller on a device, against a relay on the computer (10.0.2.2:8080). */
@RunWith(AndroidJUnit4::class)
class MultiFileInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val shared = mutableListOf<Uri>()
    private val opened = mutableListOf<EmberController>()

    /** Requests for parts from this one on fail, as when a tunnel begins. */
    @Volatile private var offlineFrom = Int.MAX_VALUE
    private val partsSent = java.util.Collections.synchronizedList(mutableListOf<String>())

    private fun relay(host: String) = RelayClient("https://$host") { url ->
        val part = Regex("parts/(\\d+)$").find(url.path)?.groupValues?.get(1)?.toInt()
        if (part != null) {
            if (part >= offlineFrom) throw IOException("offline")
            partsSent += part.toString()
        }
        URL("http://10.0.2.2:8080${url.file}").openConnection() as HttpURLConnection
    }

    private fun controller(): EmberController {
        lateinit var made: EmberController
        instrumentation.runOnMainSync {
            made = EmberController(context, ::relay)
            made.acceptTerms()
            made.setRelay("relay.example.org")
        }
        return made.also { opened += it }
    }

    private fun share(name: String, bytes: ByteArray, mime: String = "application/octet-stream"): Uri {
        val row = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
        }
        val uri = checkNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, row))
        checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(bytes) }
        shared += uri
        return uri
    }

    private fun read(uri: Uri) = checkNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytes() }

    private fun on(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun wait(controller: EmberController, what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < end) {
            var ready = false
            on { ready = !controller.busy && done() }
            if (ready) return
            Thread.sleep(50)
        }
        throw AssertionError("$what did not happen: ${controller.notice?.text}")
    }

    private fun bytes(size: Int, seed: Int) = ByteArray(size) { (it * seed % 251).toByte() }

    @After
    fun tidy() {
        on { opened.forEach { it.close() } }
        shared.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
        context.getSharedPreferences("ember_sent_drops", 0).edit().clear().commit()
        context.getSharedPreferences("ember_app", 0).edit().remove("relay_host").commit()
    }

    @Test
    fun filesTravelTogetherAndTheReceiptTearsOnlyAfterTheOpening() {
        val contents = listOf(bytes(2_400_000, 3), bytes(700_000, 5), "hello".toByteArray())
        val names = listOf("Plan.bin", "Photo set.bin", "Note.txt")
        val uris = names.zip(contents).map { (name, content) -> share(name, content) }
        val sender = controller()
        // One of them has been deleted since it was chosen. The others must still go.
        on { sender.stage(uris + Uri.parse("content://media/external/downloads/999999999")) }
        wait(sender, "adding") { sender.staged.size == 3 }
        assertNotNull("the missing file is reported", sender.notice)
        on {
            sender.rename("Flat papers")
            sender.choose(SendOptions(minutes = 60, opensOnce = true))
            sender.sendFiles()
        }
        wait(sender, "sending") { sender.created != null }
        val link = sender.created!!.link
        val id = sender.created!!.drop.blobId
        on { sender.refresh() }
        wait(sender, "asking") { sender.sent.single().checkedAt != null }
        assertEquals(DropState.Waiting, sender.transfers().single().state)
        assertEquals(3, sender.sent.single().files)

        val receiver = controller()
        on {
            receiver.openLink(link)
            receiver.checkLink()
        }
        wait(receiver, "finding") { receiver.found != null }
        on { sender.refresh() }
        Thread.sleep(1_500)
        assertEquals("looking at a link is not opening it", DropState.Waiting, sender.transfers().single().state)

        on { receiver.openFound() }
        wait(receiver, "opening") { receiver.received.isNotEmpty() }
        assertEquals("Flat papers", receiver.receivedTitle)
        assertEquals(names, receiver.receivedUi().map { it.name })
        assertTrue(receiver.hasUnsavedFile)
        for ((index, content) in contents.withIndex()) {
            val target = share("saved-$index.bin", ByteArray(0))
            on { receiver.save(receiver.received[index].id, target) }
            wait(receiver, "saving") { receiver.received[index].saved }
            assertArrayEquals(content, read(target))
            assertFalse("the private copy is gone once it is saved", receiver.received[index].file.file.exists())
        }
        assertFalse(receiver.hasUnsavedFile)

        // Nobody pressed anything: this is what the app does by itself while it is open.
        on { sender.refresh() }
        wait(sender, "the confirmation") { sender.transfers().single().state == DropState.Opened }
        on { sender.takeBack(id) }
        wait(sender, "the refusal") { sender.notice != null }
        assertEquals("too late to cancel, and it does not pretend otherwise", DropState.Opened, sender.transfers().single().state)
    }

    @Test
    fun anUploadGoesOnAfterTheConnectionWasLost() {
        val uris = listOf(share("a.bin", bytes(3_000_000, 3)), share("b.bin", bytes(2_000_000, 7)))
        val sender = controller()
        on { sender.stage(uris) }
        wait(sender, "adding") { sender.staged.size == 2 }
        offlineFrom = 3
        on { sender.sendFiles() }
        wait(sender, "the interruption") { sender.uploadStopped }
        assertEquals(2, sender.staged.size)
        offlineFrom = Int.MAX_VALUE
        on { sender.sendFiles() }
        wait(sender, "sending") { sender.created != null }
        assertEquals("every part once", partsSent.distinct().size, partsSent.size)
        on { sender.takeBack(sender.created!!.drop.blobId) }
        wait(sender, "cancelling") { sender.transfers().single().state == DropState.Revoked }
    }

    @Test
    fun turningThePhoneKeepsTheFilesAndTheUpload() {
        context.getSharedPreferences("ember_app", 0).edit().putBoolean("terms_accepted_v1", true).commit()
        val uris = listOf(share("a.bin", bytes(90_000, 3)), share("b.bin", bytes(80_000, 7)))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var before: EmberController
            scenario.onActivity { before = ViewModelProvider(it)[EmberViewModel::class.java].controller }
            on { before.stage(uris) }
            wait(before, "adding") { before.staged.size == 2 }
            scenario.recreate()
            scenario.onActivity {
                val after = ViewModelProvider(it)[EmberViewModel::class.java].controller
                assertTrue(after === before)
                assertEquals(2, after.staged.size)
                assertTrue(after.staged.all { file -> file.file.file.exists() })
                after.clearStaged()
            }
        }
    }

    @Test
    fun savesEverythingIntoAFolderAndKeepsWhatCouldNotBeSaved() {
        val contents = listOf(bytes(300_000, 3), bytes(20, 5), bytes(90_000, 7))
        val sender = controller()
        on { sender.stage(contents.mapIndexed { index, content -> share("ember-all-$index.bin", content) }) }
        wait(sender, "adding") { sender.staged.size == 3 }
        on { sender.sendFiles() }
        wait(sender, "sending") { sender.created != null }
        val receiver = controller()
        on {
            receiver.openLink(sender.created!!.link)
            receiver.checkLink()
        }
        wait(receiver, "finding") { receiver.found != null }
        on { receiver.openFound() }
        wait(receiver, "opening") { receiver.received.size == 3 }

        // Android allows access to the folder for as long as the screen that asked is open.
        ActivityScenario.launch(MainActivity::class.java).use { scenario -> saveInto(pickFolder(scenario), receiver, contents) }
    }

    private fun saveInto(folder: Uri, receiver: EmberController, contents: List<ByteArray>) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        fun saved() = buildMap {
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            checkNotNull(context.contentResolver.query(children, columns, null, null, null)).use {
                while (it.moveToNext()) {
                    if (it.getString(0).startsWith("ember-all-")) put(it.getString(0), DocumentsContract.buildDocumentUriUsingTree(folder, it.getString(1)))
                }
            }
        }
        saved().values.forEach { DocumentsContract.deleteDocument(context.contentResolver, it) }
        try {
            // One private copy cannot be read for a moment. The other two must still be saved.
            val hidden = receiver.received[1].file.file
            val aside = java.io.File(hidden.path + ".aside")
            assertTrue(hidden.renameTo(aside))
            on { receiver.saveAll(folder) }
            wait(receiver, "saving two") { receiver.received.count { it.saved } == 2 }
            assertNotNull("the missing one is reported", receiver.notice)
            assertTrue("leaving would lose it, so Ember asks first", receiver.hasUnsavedFile)
            assertEquals("no empty file is left behind", setOf("ember-all-0.bin", "ember-all-2.bin"), saved().keys)

            assertTrue(aside.renameTo(hidden))
            on { receiver.saveAll(folder) }
            wait(receiver, "saving the last") { !receiver.hasUnsavedFile }
            val all = saved()
            contents.forEachIndexed { index, content -> assertArrayEquals(content, read(all.getValue("ember-all-$index.bin"))) }
        } finally {
            saved().values.forEach { DocumentsContract.deleteDocument(context.contentResolver, it) }
        }
    }

    /** Chooses Documents in Android's own folder picker, as a person would. */
    private fun pickFolder(scenario: ActivityScenario<MainActivity>): Uri {
        var chosen: Uri? = null
        var hasPicker = true
        scenario.onActivity { activity ->
            val picker = activity.activityResultRegistry.register("folder", ActivityResultContracts.OpenDocumentTree()) { chosen = it }
            try {
                picker.launch(DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents"))
            } catch (_: ActivityNotFoundException) {
                hasPicker = false
            }
        }
        assumeTrue("trimmed emulator images come without Android's file picker", hasPicker)
        val end = System.currentTimeMillis() + 90_000
        while (chosen == null && System.currentTimeMillis() < end) {
            Thread.sleep(700)
            val root = instrumentation.uiAutomation.rootInActiveWindow ?: continue
            root.findAccessibilityNodeInfosByViewId("android:id/button1").orEmpty()
                .firstOrNull { it.isEnabled && it.isClickable }?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        return checkNotNull(chosen) { "The folder picker gave no folder" }
    }

    /** The computer reads this link with the CLI and a browser: see scripts. */
    @Test
    fun sendsABundleToTheOtherClients() {
        val callback = InstrumentationRegistry.getArguments().getString("bundle_callback")
        assumeTrue(callback != null)
        val sender = controller()
        on { sender.stage(listOf(share("Größe.bin", bytes(1_300_000, 3)), share("b.bin", bytes(80_000, 7)))) }
        wait(sender, "adding") { sender.staged.size == 2 }
        on {
            sender.rename("From Android")
            sender.choose(SendOptions(opensOnce = false))
            sender.sendFiles()
        }
        wait(sender, "sending") { sender.created != null }
        val connection = URL(callback).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.outputStream.use { it.write(sender.created!!.link.toByteArray()) }
        assertTrue(connection.responseCode in 200..299)
    }

    @Test
    fun opensABundleFromTheCli() {
        val link = InstrumentationRegistry.getArguments().getString("bundle_link")
        assumeTrue(link != null)
        val receiver = controller()
        on {
            receiver.openLink(link!!)
            receiver.checkLink()
        }
        wait(receiver, "finding") { receiver.found != null }
        on { receiver.openFound() }
        wait(receiver, "opening") { receiver.received.isNotEmpty() }
        assertEquals("From the CLI", receiver.receivedTitle)
        assertEquals(listOf("one.bin", "two.txt"), receiver.receivedUi().map { it.name })
        assertEquals(1_200_000L, receiver.received[0].file.file.length())
        assertEquals("two", receiver.received[1].file.file.readText())
    }
}
