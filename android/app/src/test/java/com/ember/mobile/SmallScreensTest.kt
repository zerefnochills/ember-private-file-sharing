package com.ember.mobile

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.ember.mobile.demo.DemoData
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.Tab
import com.ember.mobile.ui.TabBar
import com.ember.mobile.ui.screens.ActivityScreen
import com.ember.mobile.ui.screens.ReceiveScreen
import com.ember.mobile.ui.screens.SendScreen
import com.ember.mobile.ui.screens.TicketScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The smallest phone worth supporting. Main actions must be on screen without scrolling. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h568dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SmallScreensTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val data by lazy { DemoData(app) }

    private fun action(id: Int) = compose.onNode(hasText(app.getString(id)) and hasClickAction())

    @Test
    fun askForFilesIsInViewOnTheReceiveScreen() {
        compose.setContent { EmberTheme(false) { ReceiveScreen(null, { TabBar(Tab.Receive) {} }, {}, {}, {}, {}) } }
        action(R.string.action_ask).assertIsDisplayed()
        shoot(compose, "small-receive")
        action(R.string.action_paste).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun continueIsInViewWithFilesInTheFolder() {
        compose.setContent { EmberTheme(true) { SendScreen(data.all.take(3), data.transfers, null, false, { TabBar(Tab.Send) {} }, {}, {}, {}, {}, {}, {}, {}, {}) } }
        action(R.string.action_continue).assertIsDisplayed()
        shoot(compose, "small-send")
    }

    @Test
    fun theTicketCanBeSharedWithTheLargestText() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, 2f)) {
                EmberTheme(false) { TicketScreen("Studio assets", "3 files", DemoData.LINK, 360, true, true, true, {}, null, {}, {}, {}) }
            }
        }
        action(R.string.action_share_link).assertIsDisplayed()
        action(R.string.action_copy_link).assertIsDisplayed()
        compose.onNode(hasText(app.getString(R.string.ticket_warning_locked))).performScrollTo().assertIsDisplayed()
        shoot(compose, "small-ticket-large")
    }

    /** Only a confirmed opening is called opened, in the list as well as on the receipt. */
    @Test
    fun theActivityListNeverClaimsAnUnconfirmedOpening() {
        val one = data.transfers.first()
        val all = DropState.entries.map { one.copy(id = it.name, name = it.name, state = it, endedAt = if (it.isOver) "14:32" else null) }
        compose.setContent { EmberTheme(false) { ActivityScreen(all, null, false, { TabBar(Tab.Activity) {} }, {}, {}, {}) } }
        assertEquals(1, compose.onAllNodes(hasText(app.getString(R.string.short_opened))).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodes(hasText(app.getString(R.string.stamp_taken_back))).fetchSemanticsNodes().size)
        shoot(compose, "small-activity")
    }
}
