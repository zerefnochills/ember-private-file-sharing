package com.ember.mobile

import android.app.Application
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.ember.mobile.demo.DemoApp
import com.ember.mobile.demo.DemoData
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

    @Test
    fun receivingNeedsTheCodesToMatchBeforeAnythingArrives() {
        start()
        tap(R.string.tab_receive)
        tap(R.string.action_ask)
        tap(R.string.action_open_request)
        compose.waitUntil(12_000) { shows(R.string.match_question_receiver) }
        assertEquals("nothing is listed before the check", 0, compose.onAllNodes(hasText("Specimen card.jpg")).fetchSemanticsNodes().size)
        tap(R.string.action_match)
        compose.waitUntil(8_000) { compose.onAllNodes(hasText("Brief.pdf")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun stoppingAtTheCodeReceivesNothing() {
        start()
        tap(R.string.tab_receive)
        tap(R.string.action_ask)
        tap(R.string.action_open_request)
        compose.waitUntil(12_000) { shows(R.string.match_question_receiver) }
        tap(R.string.action_no_match)
        assertEquals(true, shows(R.string.ask_title))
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
