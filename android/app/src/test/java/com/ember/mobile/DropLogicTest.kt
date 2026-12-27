package com.ember.mobile

import com.ember.mobile.core.EmberCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class DropLogicTest {
    private val host = "relay.ember.example"

    @Test
    fun oneOpenActionHandlesTextAndSmallFilesWithASingleClaim() {
        val cache = Files.createTempDirectory("ember-test").toFile()
        try {
            val textServer = FakeRelayServer(burn = true)
            val link = TextDropTransfer.sendWithRelay(host, "hello", null, true, 3_600, textServer.client(host))
            FileDropTransfer.prepareReceive(link, null) { textServer.client(it) }.use { prepared ->
                assertEquals(ReceivedDrop.Text("hello"), DropReceiver.open(prepared, cache))
            }
            assertEquals(1, textServer.claimCalls)
            assertEquals(1, textServer.finishCalls)

            val fileServer = FakeRelayServer(burn = true)
            val fileLink = EmberCrypto.generate().use { crypto ->
                val now = System.currentTimeMillis() / 1_000
                fileServer.seedCiphertext(
                    crypto.encryptFile(
                        "small.bin", "application/octet-stream", byteArrayOf(1, 2, 3, 4), true, now.toULong(), (now + 600).toULong(),
                    ),
                )
                crypto.buildLink(host, "AAAAAAAAAAAAAAAAAAAAAA")
            }
            FileDropTransfer.prepareReceive(fileLink, null) { fileServer.client(it) }.use { prepared ->
                val opened = DropReceiver.open(prepared, cache) as ReceivedDrop.SavedFile
                opened.file.use {
                    assertEquals("small.bin", it.metadata.name)
                    assertEquals(listOf<Byte>(1, 2, 3, 4), it.file.readBytes().toList())
                }
            }
            assertEquals("the claim must be reused, or a drop that opens once is lost", 1, fileServer.claimCalls)
            assertEquals(1, fileServer.finishCalls)
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun senderLearnsHowToTakeADropBack() {
        val server = FakeRelayServer(burn = false)
        var created: CreatedBlob? = null
        TextDropTransfer.sendWithRelay(host, "hello", null, false, 3_600, server.client(host), onCreated = { created = it })
        assertEquals("fake-delete-token", created?.deleteToken)
    }

    @Test
    fun sharedTextIsALinkOnlyWhenItHoldsAWholeEmberLink() {
        val link = "https://relay.example.org/d/AAAAAAAAAAAAAAAAAAAAAA#AQBF_9Uu"
        assertEquals(IncomingShare.Link(link), IncomingShare.fromText("Here you go: $link\nSent from my phone"))
        assertEquals(IncomingShare.Message("lunch?"), IncomingShare.fromText("lunch?"))
        assertNull(IncomingShare.findLink("https://relay.example.org/d/AAAAAAAAAAAAAAAAAAAAAA"))
        assertNull(IncomingShare.findLink("http://relay.example.org/d/AAAA#key"))
    }

    @Test
    fun hoursLeftRoundsUpAndStaysWithinTwelve() {
        assertEquals(0, hoursLeft(100, 100))
        assertEquals(0, hoursLeft(50, 100))
        assertEquals(1, hoursLeft(101, 100))
        assertEquals(1, hoursLeft(3_700, 100))
        assertEquals(2, hoursLeft(3_701, 100))
        assertEquals(12, hoursLeft(100 + 43_200, 100))
        assertEquals(12, hoursLeft(1_000_000, 100))
    }

    @Test
    fun aLockedDropNeedsAPassphraseAndAnUnlockedOneDropsIt() {
        assertFalse(SendOptions(locked = true).isComplete)
        assertTrue(SendOptions(locked = true, passphrase = "x").isComplete)
        assertNull(SendOptions(locked = false, passphrase = "x").passphraseOrNull)
        assertEquals(43_200L, SendOptions().ttlSeconds)
    }

    @Test
    fun storedDropsSurviveARoundTrip() {
        val drops = listOf(SentDrop(host, "id", "token", 123, true, false, "a.jpg", 9, DropReceipt(DropState.Opened, 120)), SentDrop(host, "id2", "token2", 456, false, true))
        assertEquals(drops, SentDrops.decode(SentDrops.encode(drops)))
    }

    @Test
    fun noStateButAConfirmationCountsAsOpened() {
        val drop = SentDrop(host, "id", "token", 1_000, true, true)
        assertEquals(DropState.NotChecked, drop.receiptAt(999).state)
        // Time running out says nothing about whether it was opened.
        assertEquals(DropReceipt(DropState.Expired, 1_000), drop.receiptAt(1_000))
        val opened = drop.copy(receipt = DropReceipt(DropState.Opened, 500))
        assertEquals("a confirmation outlives the time limit", DropState.Opened, opened.receiptAt(2_000).state)
        val lapsed = drop.copy(receipt = DropReceipt(DropState.OpeningLapsed, 500))
        assertEquals(DropState.OpeningLapsed, lapsed.receiptAt(2_000).state)
    }
}
