package com.ember.mobile

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.ember.mobile.demo.Demo
import com.ember.mobile.demo.DemoApp
import com.ember.mobile.demo.DemoData
import com.ember.mobile.demo.Situation
import com.ember.mobile.ui.DemoStrip
import com.ember.mobile.ui.EmberTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Walks the demo from end to end, and checks that it says it is one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DemoFlowTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun start() = compose.setContent { EmberTheme(false) { DemoStrip { DemoApp {} } } }

    private fun shows(id: Int, vararg args: Any) = compose.onAllNodes(hasText(app.getString(id, *args))).fetchSemanticsNodes().isNotEmpty()

    private fun tap(id: Int) {
        compose.waitUntil(8_000) { shows(id) }
        assertEquals("every screen says it is a demo", true, shows(R.string.demo_strip))
        compose.onNode(hasText(app.getString(id)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    @Test
    fun sendingPrintsATicketAndNeverMakesARealLink() {
        start()
        tap(R.string.action_add_files)
        tap(R.string.demo_pick_action)
        tap(R.string.action_continue)
        tap(R.string.action_create_link)
        compose.waitUntil(8_000) { shows(R.string.ticket_title) }
        tap(R.string.action_copy_link)
        assertEquals(true, shows(R.string.demo_link_copied))
        assertFalse(DemoData.LINK.contains("http"))
        assertFalse(DemoData.REQUEST.contains("http"))
    }

    private fun showsText(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun choose(situation: Situation) {
        compose.setContent { EmberTheme(false) { Demo {} } }
        tap(R.string.situations_action)
        compose.onNodeWithText(app.getString(situation.title)).performScrollTo().performClick()
    }

    /** Waits for the comparison and answers it. */
    private fun answer(id: Int) {
        compose.waitUntil(12_000) { shows(R.string.match_question_receiver) }
        assertEquals("nothing is listed before the check", false, showsText("Specimen card.jpg"))
        tap(id)
    }

    @Test
    fun receivingNeedsTheCodesToMatchBeforeAnythingArrives() {
        start()
        tap(R.string.tab_receive)
        tap(R.string.action_ask)
        tap(R.string.action_open_request)
        compose.waitUntil(8_000) { shows(R.string.request_open_title) }
        assertEquals("the address can be compared", true, showsText(DemoData.ADDRESS))
        answer(R.string.action_match)
        compose.waitUntil(12_000) { shows(R.string.sender_arrived, "01:55") }
        tap(R.string.action_open_received)
        assertEquals(true, showsText("Brief.pdf"))
        assertEquals("both times are shown, with different words", listOf(true, true), listOf(shows(R.string.request_until, "20:00"), shows(R.string.folder_until, "01:55")))
    }

    @Test
    fun stoppingAtTheCodeReceivesNothing() {
        choose(Situation.OnePerson)
        answer(R.string.action_no_match)
        compose.waitUntil(8_000) { shows(R.string.sender_you_stopped) }
        assertEquals(false, shows(R.string.action_open_received))
    }

    @Test
    fun everyWayItCanFailSaysThatNothingWasSent() {
        val endings = mapOf(
            Situation.CodesDiffer to R.string.sender_differ, Situation.TheyGoOffline to R.string.sender_lost, Situation.NeverArrives to R.string.sender_never,
        )
        compose.setContent { EmberTheme(false) { Demo {} } }
        for ((next, words) in endings) {
            tap(R.string.situations_action)
            compose.onNodeWithText(app.getString(next.title)).performScrollTo().performClick()
            answer(R.string.action_match)
            compose.waitUntil(12_000) { showsText(app.getString(words)) }
            // In view without scrolling: the list of senders is below the QR code.
            compose.onNodeWithText(app.getString(R.string.sender_notice, "482 193", app.getString(words))).assertIsDisplayed()
            assertEquals("$next", false, shows(R.string.action_open_received))
        }
    }

    @Test
    fun aPersonWhoDoesNothingNeverSaysYes() {
        choose(Situation.NoAnswer)
        compose.waitUntil(20_000) { shows(R.string.sender_timed_out) }
        assertEquals(false, shows(R.string.match_question_receiver))
    }

    @Test
    fun theSenderCanStopOrCancel() {
        compose.setContent { EmberTheme(false) { Demo {} } }
        for ((next, words) in listOf(Situation.TheyStop to R.string.sender_they_stopped, Situation.CancelledLater to R.string.sender_cancelled)) {
            tap(R.string.situations_action)
            compose.onNodeWithText(app.getString(next.title)).performScrollTo().performClick()
            if (next == Situation.CancelledLater) answer(R.string.action_match)
            compose.waitUntil(20_000) { shows(words) }
        }
    }

    @Test
    fun severalPeopleAreAnsweredOneByOne() {
        choose(Situation.Several)
        compose.waitUntil(12_000) { shows(R.string.match_question_receiver) }
        compose.waitUntil(15_000) { showsText(app.resources.getQuantityString(R.plurals.match_others, 2, 2)) }
        assertEquals("the screen stays with the first person", true, showsText("482 193") && !showsText("017 554"))
        tap(R.string.action_match)
        compose.onNodeWithText(app.getString(R.string.action_pick_code)).assertIsNotEnabled()
        compose.onNode(isSelectable() and hasAnyDescendant(hasText("017 554")) or (isSelectable() and hasText("017 554"))).performScrollTo().performClick()
        compose.onNodeWithText(app.getString(R.string.action_match_named, "017 554")).performClick()
        compose.waitUntil(12_000) { showsText(app.getString(R.string.sender_arrived, "21:30")) }
        assertEquals("the third person is not answered by that", 1, compose.onAllNodes(isSelectable()).fetchSemanticsNodes().size)
        tap(R.string.action_no_match.also { compose.onAllNodes(isSelectable())[0].performScrollTo().performClick() })
        compose.waitUntil(8_000) { shows(R.string.sender_you_stopped) }
    }

    @Test
    fun theEndOfARequestDoesNotTouchWhatHasArrived() {
        choose(Situation.RequestExpires)
        compose.waitUntil(20_000) { shows(R.string.request_expired) }
        assertEquals(true, shows(R.string.request_ended_files))
        assertEquals(true, shows(R.string.sender_request_closed))
        tap(R.string.action_open_received)
        assertEquals(true, showsText("Facade.jpg"))
        assertEquals("nobody can close it twice", false, shows(R.string.action_close_request))
    }

    @Test
    fun losingTheConnectionIsSaidAndTriesAreLimited() {
        compose.setContent { EmberTheme(false) { Demo {} } }
        tap(R.string.situations_action)
        compose.onNodeWithText(app.getString(Situation.YouGoOffline.title)).performScrollTo().performClick()
        compose.waitUntil(12_000) { shows(R.string.request_offline) }
        tap(R.string.situations_action)
        compose.onNodeWithText(app.getString(Situation.TooManyTries.title)).performScrollTo().performClick()
        compose.waitUntil(15_000) { shows(R.string.request_paused) }
    }

    @Test
    fun theRealAppOffersNoneOfThis() {
        assertFalse(Features.ASK_FOR_FILES)
    }

    @Test
    fun aReceiptGoesFromWaitingToOpeningToOpened() {
        start()
        compose.onNodeWithText("Studio assets").performScrollTo().performClick()
        assertEquals(true, shows(R.string.head_waiting_once))
        tap(R.string.action_check)
        compose.waitUntil(8_000) { shows(R.string.head_opening) }
        tap(R.string.action_check)
        compose.waitUntil(8_000) { shows(R.string.head_opened) }
        compose.onNodeWithContentDescription(app.getString(R.string.action_back)).performClick()
    }
}
