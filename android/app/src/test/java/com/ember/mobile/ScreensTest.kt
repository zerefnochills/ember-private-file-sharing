package com.ember.mobile

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.ember.mobile.ui.DarkColors
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.ExpiryRuler
import com.ember.mobile.ui.LightColors
import com.ember.mobile.ui.screens.Preparation
import com.ember.mobile.ui.screens.PrepareEditor
import com.ember.mobile.ui.screens.PrepareScreen
import com.ember.mobile.ui.screens.ReceiptScreen
import com.ember.mobile.ui.screens.UiTransfer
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
import kotlin.math.pow

/** Behaviour of the real app's screens, without the demo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis() / 1_000

    @Before
    fun acceptTerms() {
        app.getSharedPreferences("ember_app", Context.MODE_PRIVATE).edit().clear().putBoolean("terms_accepted_v1", true).commit()
        app.getSharedPreferences("ember_sent_drops", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun launchEmber(incoming: IncomingShare? = null) = compose.setContent { EmberTheme { EmberApp(incoming) {} } }

    private fun node(id: Int) = compose.onNodeWithText(app.getString(id))

    private fun count(id: Int) = compose.onAllNodes(hasText(app.getString(id), substring = true)).fetchSemanticsNodes().size

    @Test
    fun eachTabAndActionOpensItsOwnScreen() {
        launchEmber()
        node(R.string.action_add_files).assertIsDisplayed()
        node(R.string.action_photos).assertIsDisplayed()
        node(R.string.action_message).performClick()
        node(R.string.action_create_link).assertIsNotEnabled()
        compose.onNodeWithContentDescription(app.getString(R.string.action_back)).performClick()
        compose.onNodeWithText(app.getString(R.string.tab_receive)).performClick()
        node(R.string.action_scan).assertIsDisplayed()
        node(R.string.action_paste).performClick()
        node(R.string.action_check_link).assertIsNotEnabled()
    }

    @Test
    fun unfinishedFeaturesAreNotOffered() {
        launchEmber()
        compose.onNodeWithText(app.getString(R.string.tab_receive)).performClick()
        assertEquals("asking for files is not built yet", 0, count(R.string.action_ask))
        assertEquals("chat is hidden for launch", 0, count(R.string.thread_start))
        assertTrue(!Features.ASK_FOR_FILES && !Features.CHAT)
    }

    @Test
    fun lockingATransferNeedsAPassphrase() {
        launchEmber(IncomingShare.Message("shared from another app"))
        compose.onNodeWithText("shared from another app").assertIsDisplayed()
        node(R.string.action_create_link).assertIsEnabled()
        node(R.string.passphrase_note).performScrollTo().performClick()
        node(R.string.action_create_link).assertIsNotEnabled()
    }

    @Test
    fun sendingWithoutARelaySaysWhatToDo() {
        launchEmber(IncomingShare.Message("hello"))
        node(R.string.action_create_link).performClick()
        node(R.string.relay_missing).assertIsDisplayed()
    }

    @Test
    fun aSharedLinkWaitsForTheTermsAndIsCheckedForCompleteness() {
        app.getSharedPreferences("ember_app", Context.MODE_PRIVATE).edit().clear().commit()
        launchEmber(IncomingShare.Link("https://relay.example.org/d/AAAAAAAAAAAAAAAAAAAAAA#broken"))
        assertEquals(0, count(R.string.action_check_link))
        node(R.string.terms_accept_button).assertIsNotEnabled()
        node(R.string.terms_accept_checkbox).performClick()
        node(R.string.terms_accept_button).performClick()
        node(R.string.link_incomplete).assertIsDisplayed()
        node(R.string.action_check_link).assertIsNotEnabled()
    }

    @Test
    fun onlyAConfirmedOpeningIsCalledOpened() {
        var state by mutableStateOf(DropState.NotChecked)
        compose.setContent {
            EmberTheme {
                ReceiptScreen(UiTransfer("a", "Notes.pdf", "1 file", state, true, endedAt = "14:32", until = "18:00"), null, false, {}, {}, {}, {})
            }
        }
        for (next in DropState.entries) {
            state = next
            compose.waitForIdle()
            val opened = compose.onAllNodes(hasText(app.getString(R.string.head_opened))).fetchSemanticsNodes().size
            assertEquals("$next", if (next == DropState.Opened) 1 else 0, opened)
            assertEquals("$next", if (next == DropState.Opened) 1 else 0, count(R.string.fact_open_confirmed))
            // Every receipt says that saved copies are not covered.
            val said = listOf(R.string.receipt_copies, R.string.receipt_cancel_until, R.string.receipt_no_longer)
            assertEquals("$next", 1, said.sumOf { count(it) })
            assertTrue(said.all { "saved" in app.getString(it) })
        }
    }

    @Test
    fun theRulerWorksByTouchAndByAccessibilityService() {
        var minutes by mutableStateOf(360)
        compose.setContent { EmberTheme { ExpiryRuler("Expires in", minutes, { minutes = it }) } }
        val ruler = compose.onNodeWithContentDescription("Expires in")
        ruler.performTouchInput { down(Offset(0f, height / 2f)); up() }
        compose.runOnIdle { assertEquals(60, minutes) }
        ruler.performTouchInput {
            down(Offset(width * 0.2f, height / 2f))
            moveTo(Offset(width * 0.6f, height / 2f))
            moveTo(Offset(width.toFloat(), height / 2f))
            up()
        }
        compose.runOnIdle { assertEquals("never beyond 12 hours", MAX_DROP_MINUTES, minutes) }
        // Scrolling past the ruler must not change the time, even when only its ends are reported.
        ruler.performTouchInput {
            down(Offset(width * 0.4f, height * 0.9f))
            updatePointerTo(0, Offset(width * 0.4f, height * -4f))
            up()
        }
        compose.runOnIdle { assertEquals(MAX_DROP_MINUTES, minutes) }
        ruler.performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }
        compose.runOnIdle { assertEquals(150, minutes) }
    }

    @Test
    fun aCoverReachesFromWhereTheFingerWentDownToWhereItLifted() {
        var used: Preparation? = null
        val editor = PrepareEditor()
        val card = com.ember.mobile.demo.DemoData(app).specimenPicture
        compose.setContent { EmberTheme { PrepareScreen(card, editor, "today", null, {}) { used = it } } }
        compose.onNodeWithContentDescription(app.getString(R.string.picture_copy)).performTouchInput {
            down(Offset(width * 0.30f, height * 0.40f))
            for (i in 1..12) moveTo(Offset(width * (0.30f + 0.4f * i / 20), height * (0.40f + 0.1f * i / 20)))
            // The rest of the way arrives only with the finger lifting.
            updatePointerTo(0, Offset(width * 0.70f, height * 0.50f))
            up()
        }
        assertEquals("the copy is only made when asked for", null, used)
        val cover = editor.work.covers.single()
        assertEquals("nothing left of the finger may stay readable", 0.30f, cover.left, 0.004f)
        assertEquals(0.40f, cover.top, 0.004f)
        assertEquals(0.70f, cover.right, 0.004f)
        assertEquals(0.50f, cover.bottom, 0.004f)
    }

    @Test
    fun goingBackDoesNotDropCoversWithoutAsking() {
        var left = 0
        val editor = PrepareEditor()
        val card = com.ember.mobile.demo.DemoData(app).specimenPicture
        compose.setContent { EmberTheme { PrepareScreen(card, editor, "today", null, { left++ }) {} } }
        compose.onNodeWithContentDescription(app.getString(R.string.picture_copy)).performTouchInput {
            down(Offset(width * 0.3f, height * 0.4f))
            moveTo(Offset(width * 0.6f, height * 0.5f))
            up()
        }
        compose.onNodeWithContentDescription(app.getString(R.string.action_back)).performClick()
        node(R.string.ask_covers_title).assertIsDisplayed()
        assertEquals(0, left)
        node(R.string.action_keep_editing).performClick()
        assertEquals(0, left)
        compose.onNodeWithContentDescription(app.getString(R.string.action_back)).performClick()
        node(R.string.action_discard).performClick()
        assertEquals(1, left)
    }

    @Test
    fun timeLeftIsRoundedDownSoThatItNeverPromisesTooMuch() {
        fun words(minutes: Int, seconds: Int = 0) = timeLeftText(app.resources, now + minutes * 60 + seconds, now)
        assertEquals("5h left", words(359, 59))
        assertEquals("2h 59m left", words(179))
        assertEquals("2h left", words(120))
        assertEquals("1m left", words(1, 59))
        assertEquals("Under 1m left", words(0, 59))
        assertEquals("Under 1m left", words(-5))
    }

    @Test
    fun sentDropsAreForgottenAfterTheyExpireAndNeverHoldTheKey() {
        val store = SentDrops(app)
        store.add(SentDrop("relay.example.org", "old", "t1", now - 3_601, false, false), now - 5_000)
        store.add(SentDrop("relay.example.org", "new", "t2", now + 100, true, true, "a.jpg"), now)
        assertEquals(listOf("new"), SentDrops(app).read(now).map { it.blobId })
        assertTrue(SentDrops(app).read(now + 3_701).isEmpty())
        assertTrue(app.getSharedPreferences("ember_sent_drops", Context.MODE_PRIVATE).all.isEmpty())
    }

    @Test
    fun legalTextKeepsItsWordsAndDropsTheMarkup() {
        val text = markdownToReadableText("# Title\n\n## 1. Terms\n* **Bold** and `code`\n\n> *note*\n- plain").text
        assertEquals("1. Terms\n\u2022 Bold and code\n\nnote\n\u2022 plain", text)
        for (name in listOf("terms-of-use.md", "privacy-policy.md")) assertTrue(!loadBundledDocument(app, name).text.contains("**"))
    }

    @Test
    fun textIsReadableOnEveryBackgroundInBothThemes() {
        for (colors in listOf(LightColors, DarkColors)) {
            val pairs = mapOf(
                "body" to (colors.paper to colors.ink), "secondary" to (colors.paper to colors.inkSoft), "accent" to (colors.paper to colors.accentText),
                "main button" to (colors.vermilion to colors.onVermilion), "black button" to (colors.inkBlock to colors.onInkBlock),
                "ticket" to (colors.ticket to colors.ticketInk), "around the ticket" to (colors.signal to colors.onSignal),
            )
            for ((name, pair) in pairs) assertTrue("$name, dark: ${colors.isDark}", contrast(pair.first, pair.second) >= 4.5)
        }
    }

    @Test
    fun mainControlsAreLargeEnoughToTouch() {
        launchEmber()
        for (id in listOf(R.string.action_add_files, R.string.action_message, R.string.action_photos, R.string.tab_receive, R.string.tab_activity)) {
            val bounds = compose.onNodeWithText(app.getString(id)).fetchSemanticsNode().touchBoundsInRoot
            val least = with(compose.density) { 47.5.dp.toPx() }
            assertTrue(app.getString(id), bounds.width >= least && bounds.height >= least)
        }
    }

    private fun contrast(background: Color, foreground: Color): Double {
        val high = maxOf(luminance(background), luminance(foreground))
        val low = minOf(luminance(background), luminance(foreground))
        return (high + 0.05) / (low + 0.05)
    }

    private fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val component = value.toDouble()
            return if (component <= 0.04045) component / 12.92
            else ((component + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }
}
