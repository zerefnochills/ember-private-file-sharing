package com.ember.mobile

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws the real screens on the JVM. Set EMBER_SCREENSHOT_DIR to keep a picture of each one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h740dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis() / 1_000

    @Before
    fun acceptTerms() {
        app.getSharedPreferences("ember_app", Context.MODE_PRIVATE).edit().clear()
            .putBoolean("terms_accepted_v1", true).commit()
        app.getSharedPreferences("ember_sent_drops", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private var shown by mutableStateOf<@Composable () -> Unit>({})
    private var dark by mutableStateOf(false)
    private var fontScale by mutableStateOf(1f)

    /** Each screen is drawn in light, dark and with the largest system text size. */
    private fun draw(name: String, content: @Composable () -> Unit) {
        shown = content
        dark = false
        fontScale = 1f
        shoot(compose, "$name-light")
        dark = true
        shoot(compose, "$name-dark")
        dark = false
        fontScale = 2f
        shoot(compose, "$name-large")
    }

    @Test
    fun everyScreenDraws() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                EmberTheme(dark) { shown() }
            }
        }
        val drop = SentDrop("relay.example.org", "AAAAAAAAAAAAAAAAAAAAAA", "token", now + 5 * 3_600 - 60, true, false)
        val text = "Meet at the north gate, 6:40. Bring the signed copies."
        val link = "https://relay.example.org/d/AAAAAAAAAAAAAAAAAAAAAA#AQBF_9Uu5ZEwNj8dmhNnO_nLUBAH2i-7hdtk6kNHYUELFw"
        draw("terms") { TermsAcceptanceScreen({}, {}, {}) }
        draw("home") {
            HomeScreen(
                null, listOf(drop, drop.copy(blobId = "B", isFile = true, expiresAt = now + 40_000), drop.copy(blobId = "C")),
                mapOf("C" to SentDropState.Gone), now, true, {}, {}, {}, {}, {}, {}, {},
            )
        }
        draw("home-empty") { HomeScreen(null, emptyList(), emptyMap(), now, true, {}, {}, {}, {}, {}, {}, {}) }
        draw("message") {
            MessageScreen(text, {}, SendOptions(hours = 5, opensOnce = true, locked = true, passphrase = "abc"), {}, null, false, {}, {})
        }
        draw("message-busy") {
            MessageScreen(text, {}, SendOptions(), {}, Notice("Uploading 1 of 2…", busy = true), true, {}, {})
        }
        draw("file") {
            FileScreen("site-photo.jpg", "2.4 MB", "Removed hidden details from this JPEG: GPS, camera.", false, SendOptions(hours = 1), {}, null, false, {}, {})
        }
        draw("sent") { SentScreen(link, true, 5, "4 h 59 min left", null, false, {}, {}, {}, {}) }
        draw("sent-list") {
            SentListScreen(
                listOf(drop, drop.copy(blobId = "B", isFile = true)),
                mapOf(drop.blobId to SentDropState.Waiting, "B" to SentDropState.Gone), now, null, false, {}, {}, {}, {},
            )
        }
        draw("link") { LinkScreen(link, {}, false, true, "", {}, false, {}, null, false, {}, {}, {}) }
        draw("link-error") {
            LinkScreen(link, {}, false, false, "", {}, false, {}, Notice(app.getString(R.string.error_missing_drop), isError = true), false, {}, {}, {})
        }
        draw("drop") { DropScreen(true, 5, "4 h 59 min left", null, false, {}, {}, {}, {}, {}) }
        draw("opened-text") { OpenedScreen(text, null, "", true, 5, "", false, null, false, {}, {}, {}, {}, {}) }
        draw("opened-file") { OpenedScreen(null, "site-photo.jpg", "2.4 MB", false, 5, "4 h 59 min left", false, null, false, {}, {}, {}, {}, {}) }
        draw("chat") {
            ThreadScreen(
                ThreadUiState(
                    localHandle = "amber-fox-4821", peerHandle = "quiet-river-1190", sessionReady = true,
                    expiryEpochSeconds = (now + 7_200).toULong(),
                    messages = listOf(
                        ThreadUiMessage(0u, 0u, "quiet-river-1190", "Got the file. Which page do I sign?", false),
                        ThreadUiMessage(1u, 0u, "amber-fox-4821", "Page 3, and initial page 5.", true),
                    ),
                ), {}, {}, {}, {},
            )
        }
    }

    private fun launchEmber(incoming: IncomingShare? = null) = compose.setContent { EmberTheme { EmberHome(incoming) {} } }

    private fun string(id: Int) = app.getString(id)

    @Test
    fun homeOffersEachActionAndOpensItsOwnScreen() {
        launchEmber()
        for (action in listOf(R.string.home_message, R.string.home_photo, R.string.home_file, R.string.nav_scan, R.string.home_paste, R.string.nav_sent)) {
            compose.onNodeWithText(string(action)).assertIsDisplayed()
        }
        compose.onNodeWithText(string(R.string.home_message)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.action_encrypt_send)).assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText(string(R.string.field_send_text)).performTextInput("hello")
        compose.onNodeWithText(string(R.string.action_encrypt_send)).assertIsEnabled()
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.onNodeWithContentDescription(string(R.string.nav_new)).performClick()
        compose.onNodeWithText(string(R.string.nav_scan)).assertExists()
        compose.onAllNodesWithText(string(R.string.home_message))[1].performClick()
        compose.onNodeWithText(string(R.string.action_encrypt_send)).assertIsDisplayed()
        compose.onNodeWithContentDescription(string(R.string.action_back)).performClick()
        compose.onNodeWithText(string(R.string.home_paste)).performClick()
        compose.onNodeWithText(string(R.string.action_check_link)).assertIsDisplayed().assertIsNotEnabled()
    }

    @Test
    fun lockingADropNeedsAPassphrase() {
        launchEmber(IncomingShare.Message("shared from another app"))
        compose.onNodeWithText("shared from another app").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.passphrase_switch)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.action_encrypt_send)).assertIsNotEnabled()
        compose.onNodeWithText(string(R.string.field_send_passphrase)).performScrollTo().performTextInput("correct horse")
        compose.onNodeWithText(string(R.string.action_encrypt_send)).assertIsEnabled()
    }

    @Test
    fun sendingWithoutARelaySaysWhatToDo() {
        launchEmber(IncomingShare.Message("hello"))
        compose.onNodeWithText(string(R.string.action_encrypt_send)).performClick()
        compose.onNodeWithText(string(R.string.relay_missing)).assertIsDisplayed()
    }

    @Test
    fun sharedLinkOpensTheReceiveScreenOnlyAfterTheTermsAreAccepted() {
        app.getSharedPreferences("ember_app", Context.MODE_PRIVATE).edit().clear().commit()
        launchEmber(IncomingShare.Link("https://relay.example.org/d/AAAAAAAAAAAAAAAAAAAAAA#broken"))
        compose.onNodeWithText(string(R.string.terms_title)).assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText(string(R.string.action_check_link)).fetchSemanticsNodes().size)
        compose.onNodeWithText(string(R.string.terms_accept_checkbox)).performClick()
        compose.onNodeWithText(string(R.string.terms_accept_button)).performClick()
        compose.onNodeWithText(string(R.string.link_incomplete)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.action_check_link)).assertIsNotEnabled()
    }

    @Test
    fun hourStripChoosesHoursByTouchAndByAccessibilityService() {
        var hours by mutableStateOf(12)
        compose.setContent { EmberTheme { HourStrip(hours) { hours = it } } }
        val row = compose.onNodeWithContentDescription(string(R.string.hours_choose))
        row.performTouchInput { down(Offset(width * 2.5f / 12, height / 2f)); up() }
        compose.runOnIdle { assertEquals(3, hours) }
        row.performTouchInput {
            down(Offset(width * 2.5f / 12, height / 2f))
            moveTo(Offset(width * 5f / 12, height / 2f))
            moveTo(Offset(width * 8.5f / 12, height / 2f))
            up()
        }
        compose.runOnIdle { assertEquals(9, hours) }
        row.performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }
        compose.runOnIdle { assertEquals(6, hours) }
    }

    @Test
    fun sentDropsAreForgottenWhenTheyExpireAndNeverHoldTheKey() {
        val store = SentDrops(app)
        store.add(SentDrop("relay.example.org", "old", "t1", now - 1, false, false), now - 100)
        store.add(SentDrop("relay.example.org", "new", "t2", now + 100, true, true), now)
        assertEquals(listOf("new"), SentDrops(app).read(now).map { it.blobId })
        assertTrue(SentDrops(app).read(now + 101).isEmpty())
        assertTrue(app.getSharedPreferences("ember_sent_drops", Context.MODE_PRIVATE).all.isEmpty())
    }

    @Test
    fun legalTextKeepsItsWordsAndDropsTheMarkup() {
        val text = markdownToReadableText("# Title\n\n## 1. Terms\n* **Bold** and `code`\n\n> *note*\n- plain").text
        assertEquals("1. Terms\n• Bold and code\n\nnote\n• plain", text)
        for (name in listOf("terms-of-use.md", "privacy-policy.md")) {
            assertTrue(!loadBundledDocument(app, name).text.contains("**"))
        }
    }
}
