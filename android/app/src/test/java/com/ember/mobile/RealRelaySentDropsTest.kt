package com.ember.mobile

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files

/** Runs against a local `ember-server` when EMBER_TEST_RELAY is set, for example to 127.0.0.1:8080. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class RealRelaySentDropsTest {
    private val host: String? = System.getenv("EMBER_TEST_RELAY")

    private fun client() = RelayClient("https://relay.example.org") { url ->
        URL("http://$host${url.file}").openConnection() as HttpURLConnection
    }

    private fun send(once: Boolean): Pair<String, SentDrop> {
        var created: CreatedBlob? = null
        val link = TextDropTransfer.sendWithRelay(
            "relay.example.org", "hello", null, once, 5 * 3_600, client(), onCreated = { created = it },
        )
        val blob = created!!
        return link to SentDrop("relay.example.org", blob.id, blob.deleteToken, blob.expiresAt.toLong(), once, false)
    }

    private fun check(drop: SentDrop) = SentDrops.check(drop, client()).state

    @Test
    fun takingADropBackIsReportedAsRevoked() {
        assumeTrue(host != null)
        val (_, drop) = send(once = false)
        assertEquals(5, hoursLeft(drop.expiresAt - 1, System.currentTimeMillis() / 1_000))
        assertEquals(DropState.Waiting, check(drop))
        assertEquals(DropState.Revoked, SentDrops.takeBack(drop, 1, client()).state)
        assertEquals(DropState.Revoked, check(drop))
        // A second attempt reports what happened instead of claiming a new deletion.
        assertEquals(DropState.Revoked, SentDrops.takeBack(drop, 1, client()).state)
    }

    @Test
    fun openedIsReportedOnlyAfterTheRecipientFinishes() {
        assumeTrue(host != null)
        val (link, drop) = send(once = true)
        assertEquals(DropState.Waiting, check(drop))
        val cache = Files.createTempDirectory("ember-test").toFile()
        try {
            FileDropTransfer.prepareReceive(link, null) { client() }.use { prepared ->
                prepared.activeClaim = prepared.relay.claimBlob(prepared.blobId)
                assertEquals("starting is not the same as opening", DropState.Opening, check(drop))
                assertEquals(ReceivedDrop.Text("hello"), DropReceiver.open(prepared, cache))
            }
        } finally {
            cache.deleteRecursively()
        }
        assertEquals(DropState.Opened, check(drop))
        assertEquals("too late, and it says why", DropState.Opened, SentDrops.takeBack(drop, 1, client()).state)
    }

    @Test
    fun aStrangerWithTheIdLearnsNothing() {
        assumeTrue(host != null)
        val (_, drop) = send(once = false)
        val guess = drop.copy(deleteToken = "A".repeat(43))
        assertEquals(DropState.NotChecked, check(guess))
    }
}
