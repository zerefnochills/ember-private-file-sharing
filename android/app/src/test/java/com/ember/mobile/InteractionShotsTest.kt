package com.ember.mobile

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.ember.mobile.demo.DemoData
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.Tab
import com.ember.mobile.ui.TabBar
import com.ember.mobile.ui.screens.ReceiptScreen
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

/** Steps the clock by hand to look at the signature motions part-way, and to check that they end. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InteractionShotsTest {
    @get:Rule val compose = createComposeRule()

    private val data by lazy { DemoData(RuntimeEnvironment.getApplication()) }

    private fun frames(name: String, vararg steps: Long) {
        steps.forEachIndexed { index, step ->
            compose.mainClock.advanceTimeBy(step)
            shoot(compose, "motion-$name-$index", settle = false)
        }
    }

    @Test
    fun filesSlideIntoTheFolder() {
        var files by mutableStateOf(listOf(data.facade))
        compose.mainClock.autoAdvance = false
        compose.setContent { EmberTheme(false) { SendScreen(files, data.transfers, null, false, { TabBar(Tab.Send) {} }, {}, {}, {}, {}, {}, {}, {}, {}) } }
        frames("folder", 130)
        files = listOf(data.facade, data.poster)
        frames("folder-b", 190)
        files = listOf(data.facade, data.poster, data.brief)
        frames("folder-c", 190, 1_500)
    }

    @Test
    fun theTicketPrintsOnce() {
        var printed = 0
        compose.mainClock.autoAdvance = false
        compose.setContent { EmberTheme(false) { TicketScreen("Studio assets", "3 files \u00b7 18.4 MB", DemoData.LINK, 360, true, false, false, { printed++ }, null, {}, {}, {}) } }
        frames("print", 330, 270, 280, 1_000)
        assertEquals(1, printed)
    }

    @Test
    fun theReceiptTearsWhenTheOpeningIsConfirmed() {
        var transfer by mutableStateOf(data.transfers.first().copy(state = DropState.Opening))
        compose.mainClock.autoAdvance = false
        compose.setContent { EmberTheme(false) { ReceiptScreen(transfer, null, false, {}, {}, {}, {}) } }
        frames("tear", 100)
        transfer = transfer.copy(state = DropState.Opened, endedAt = "14:32")
        frames("tear-b", 260, 210, 1_000)
    }
}
