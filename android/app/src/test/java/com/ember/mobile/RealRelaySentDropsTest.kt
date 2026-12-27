package com.ember.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun aDropCanBeCheckedAndTakenBack() {
        assumeTrue(host != null)
        val (_, drop) = send(once = false)
        assertEquals(5, hoursLeft(drop.expiresAt - 1, System.currentTimeMillis() / 1_000))
        assertEquals(SentDropState.Waiting, SentDrops.check(drop, client()))
        assertTrue(SentDrops.takeBack(drop, client()))
        assertEquals(SentDropState.Gone, SentDrops.check(drop, client()))
        assertFalse(SentDrops.takeBack(drop, client()))
    }

    @Test
    fun theSenderSeesThatADropWasOpened() {
        assumeTrue(host != null)
        val (link, drop) = send(once = true)
        // Checking must never use the drop up.
        assertEquals(SentDropState.Waiting, SentDrops.check(drop, client()))
        val cache = Files.createTempDirectory("ember-test").toFile()
        try {
            FileDropTransfer.prepareReceive(link, null) { client() }.use {
                assertEquals(ReceivedDrop.Text("hello"), DropReceiver.open(it, cache))
            }
        } finally {
            cache.deleteRecursively()
        }
        assertEquals(SentDropState.Gone, SentDrops.check(drop, client()))
    }
}
