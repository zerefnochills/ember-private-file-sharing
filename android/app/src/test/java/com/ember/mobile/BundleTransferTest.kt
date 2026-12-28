package com.ember.mobile

import android.app.Application
import android.net.Uri
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.CancellationException

/** Several files in one transfer, and what happens when something goes wrong on the way. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BundleTransferTest {
    @get:Rule val temp = TemporaryFolder()

    private val host = "relay.ember.example"

    private fun file(name: String, size: Int, seed: Int = 1) = ByteArray(size) { (it * seed % 251).toByte() }.let { bytes ->
        FileDropTransfer.prepareForSend(bytes.inputStream(), name, "application/octet-stream", size.toLong(), temp.newFolder())
    }

    private fun contents(files: List<PreparedFileSend>) = files.map { it.file.readBytes() }

    private fun open(server: FakeRelayServer, link: String): ReceivedDrop.Bundle =
        FileDropTransfer.prepareReceive(link, null) { server.client(it) }.use { DropReceiver.open(it, temp.root) as ReceivedDrop.Bundle }

    private fun upload(server: FakeRelayServer, files: List<PreparedFileSend>, title: String = "Studio assets") =
        Upload(host, UploadContent.of(files, title), null, server.burn, 3_600, server.client(host))

    private fun leftovers() = temp.root.listFiles().orEmpty().filter { it.isFile }

    @Test
    fun filesArriveInOrderWithTheirNamesAndTheTitle() {
        val server = FakeRelayServer(burn = true)
        val files = listOf(file("photo.bin", 1_400_000), file("photo.bin", 5, 3), file("Brief.pdf", 70_000, 7))
        val link = upload(server, files).use { it.run() }
        val opened = open(server, link)
        assertEquals("Studio assets", opened.title)
        assertEquals(listOf("photo.bin", "photo (2).bin", "Brief.pdf"), opened.files.map { it.metadata.name })
        opened.files.zip(contents(files)).forEach { (got, sent) -> assertArrayEquals(sent, got.file.readBytes()) }
        assertEquals("one transfer, one claim, one confirmation", listOf(1, 1), listOf(server.claimCalls, server.finishCalls))
        opened.files.forEach { it.close() }
        assertTrue("the bundle and its files are wiped", leftovers().isEmpty())
    }

    @Test
    fun oneFileIsStillSentAsBefore() {
        val server = FakeRelayServer(burn = false)
        val link = upload(server, listOf(file("a.bin", 5_000)), "renamed.bin").use { it.run() }
        FileDropTransfer.prepareReceive(link, null) { server.client(it) }.use { prepared ->
            val drop = DropReceiver.open(prepared, temp.root) as ReceivedDrop.SavedFile
            assertEquals("renamed.bin", drop.file.metadata.name)
            assertEquals(null, drop.file.metadata.bundleTitle)
            drop.file.close()
        }
    }

    @Test
    fun anInterruptedUploadGoesOnWhereItStopped() {
        val server = FakeRelayServer(burn = true)
        val files = listOf(file("a.bin", 2_300_000), file("b.bin", 2_100_000, 5))
        val upload = upload(server, files)
        server.offlineFrom = 3
        val error = assertThrows(IOException::class.java) { upload.run() }
        assertTrue(mayPass(error))
        assertEquals(3, upload.sent)
        assertEquals("nothing is thrown away while it can go on", 0, server.deleteCalls)

        server.offlineFrom = null
        val link = upload.use { it.run() }
        assertEquals("no part is sent twice", (0 until server.expectedParts).toList(), server.uploaded)
        val opened = open(server, link)
        opened.files.zip(contents(files)).forEach { (got, sent) -> assertArrayEquals(sent, got.file.readBytes()) }
        opened.files.forEach { it.close() }
    }

    @Test
    fun anInterruptedDownloadGoesOnWithoutASecondClaim() {
        val server = FakeRelayServer(burn = true)
        val files = listOf(file("a.bin", 2_300_000), file("b.bin", 2_100_000, 5))
        val link = upload(server, files).use { it.run() }
        FileDropTransfer.prepareReceive(link, null) { server.client(it) }.use { prepared ->
            server.offlineFrom = 2
            assertThrows(IOException::class.java) { DropReceiver.open(prepared, temp.root) }
            server.offlineFrom = null
            val opened = DropReceiver.open(prepared, temp.root) as ReceivedDrop.Bundle
            assertEquals("each part is fetched once", (0 until server.expectedParts).toList(), server.downloaded)
            assertEquals(1, server.claimCalls)
            opened.files.zip(contents(files)).forEach { (got, sent) -> assertArrayEquals(sent, got.file.readBytes()) }
            opened.files.forEach { it.close() }
        }
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun givingUpAnInterruptedDownloadLeavesNothingBehind() {
        val server = FakeRelayServer(burn = true)
        val link = upload(server, listOf(file("a.bin", 2_300_000), file("b.bin", 9))).use { it.run() }
        FileDropTransfer.prepareReceive(link, null) { server.client(it) }.use { prepared ->
            server.offlineFrom = 2
            assertThrows(IOException::class.java) { DropReceiver.open(prepared, temp.root) }
            assertEquals(1, leftovers().size)
        }
        assertTrue(leftovers().isEmpty())
        assertEquals("an unfinished opening is not confirmed", 0, server.finishCalls)
    }

    @Test
    fun aVerifiedFileIsNotLostWhenTheConfirmationFails() {
        val server = FakeRelayServer(burn = true)
        val link = upload(server, listOf(file("a.bin", 9), file("b.bin", 9))).use { it.run() }
        server.finishFails = true
        val opened = open(server, link)
        assertEquals(2, opened.files.size)
        assertEquals("the sender gets no false confirmation", 0, server.finishCalls)
        opened.files.forEach { it.close() }
    }

    @Test
    fun cancellingStopsTheUploadAndTheRelayIsAskedToDeleteIt() {
        val server = FakeRelayServer(burn = true)
        val upload = upload(server, listOf(file("a.bin", 3_000_000), file("b.bin", 9)))
        assertThrows(CancellationException::class.java) { upload.run { stage -> if ("part 2" in stage) upload.cancel() } }
        upload.discard()
        assertEquals(1, server.deleteCalls)
        assertEquals("uploading", server.state)
    }

    @Test
    fun aChangedFileAndTooManyBytesAreRefused() {
        val server = FakeRelayServer(burn = true)
        val files = listOf(file("a.bin", 2_000_000), file("b.bin", 9))
        val upload = upload(server, files)
        files[0].file.writeBytes(ByteArray(10))
        val error = assertThrows(IllegalArgumentException::class.java) { upload.run() }
        assertTrue("trying again cannot help", !mayPass(error))
        upload.close()
        assertThrows(TransferTooLarge::class.java) { UploadContent("a", "b/c", 50L * 1024 * 1024 + 1) { error("not opened") } }
        assertNotNull(UploadContent("a", "b/c", 50L * 1024 * 1024) { error("not opened") })
    }

    @Test
    fun aDamagedBundleIsOfferedAsAZipAndNothingElse() {
        val content = file("fake.zip", 500)
        val received = VerifiedFileReceive(content.file, FileMetadata("fake.zip", "application/zip", 500uL, true, "fake"))
        assertEquals(null, Download.takeApart(received, temp.root))
        assertTrue(leftovers().isEmpty())
        assertTrue(received.file.exists())
    }

    @Test
    fun severalSharedFilesArriveTogether() {
        val uris = listOf(Uri.parse("content://gallery/1"), Uri.parse("content://gallery/2"))
        assertEquals(uris, IncomingShare.SharedFiles(uris).uris)
    }
}
