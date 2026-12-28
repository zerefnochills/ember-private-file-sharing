package com.ember.mobile

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.remember
import com.ember.mobile.demo.DemoData
import com.ember.mobile.demo.SamplePicker
import com.ember.mobile.ui.DemoStrip
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Tab
import com.ember.mobile.ui.TabBar
import com.ember.mobile.ui.screens.ActivityScreen
import com.ember.mobile.ui.screens.DetailsScreen
import com.ember.mobile.ui.screens.FoundScreen
import com.ember.mobile.ui.screens.LinkScreen
import com.ember.mobile.ui.screens.MatchCodeScreen
import com.ember.mobile.ui.screens.MessageScreen
import com.ember.mobile.ui.screens.OpenedScreen
import com.ember.mobile.ui.screens.Preparation
import com.ember.mobile.ui.screens.PrepareEditor
import com.ember.mobile.ui.screens.PrepareScreen
import com.ember.mobile.ui.screens.ReceiptScreen
import com.ember.mobile.ui.screens.ReceiveScreen
import com.ember.mobile.ui.screens.ReceivedFolderScreen
import com.ember.mobile.ui.screens.RequestEnd
import com.ember.mobile.ui.screens.RequestEndedScreen
import com.ember.mobile.ui.screens.SenderState
import com.ember.mobile.ui.screens.SendersScreen
import com.ember.mobile.ui.screens.UiSender
import com.ember.mobile.ui.screens.RequestOpenScreen
import com.ember.mobile.ui.screens.RequestSetupScreen
import com.ember.mobile.ui.screens.SendOptions
import com.ember.mobile.ui.screens.SendScreen
import com.ember.mobile.ui.screens.SettingsItem
import com.ember.mobile.ui.screens.SettingsScreen
import com.ember.mobile.ui.screens.TicketScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws every screen in light, dark and the largest text size. Set EMBER_SCREENSHOT_DIR to keep the pictures. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotsTest {
    @get:Rule val compose = createComposeRule()

    private var shown by mutableStateOf<@Composable () -> Unit>({})
    private var name by mutableStateOf("")
    private var dark by mutableStateOf(false)
    private var fontScale by mutableStateOf(1f)
    private val data by lazy { DemoData(RuntimeEnvironment.getApplication()) }

    private fun stage() = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            key(name) { EmberTheme(dark) { DemoStrip { shown() } } }
        }
    }

    private fun draw(title: String, content: @Composable () -> Unit) {
        dark = false
        fontScale = 1f
        shown = content
        name = title
        shoot(compose, "$title-light")
        dark = true
        shoot(compose, "$title-dark")
        dark = false
        fontScale = 2f
        shoot(compose, "$title-large")
    }

    private val send = @Composable { TabBar(Tab.Send) {} }
    private val receive = @Composable { TabBar(Tab.Receive) {} }
    private val activity = @Composable { TabBar(Tab.Activity) {} }
    private val three get() = listOf(data.facade, data.poster, data.brief)
    private val facts = "3 files \u00b7 18.4 MB"

    @Test
    fun sending() {
        stage()
        draw("terms") { TermsAcceptanceScreen({}, {}, {}) }
        draw("home") { SendScreen(three, data.transfers, null, false, send, {}, {}, {}, {}, {}, {}, {}, {}) }
        draw("home-empty") { SendScreen(emptyList(), data.transfers, null, false, send, {}, {}, {}, {}, {}, {}, {}, {}) }
        draw("home-first") { SendScreen(emptyList(), emptyList(), null, false, send, {}, {}, {}, {}, {}, {}, {}, {}) }
        draw("home-one") { SendScreen(listOf(data.facade), data.transfers, Notice("Reading the file", Notice.Kind.Busy), true, send, {}, {}, {}, {}, {}, {}, {}, {}) }
        draw("pick") { SamplePicker(data.all, emptyList(), {}) {} }
        draw("message") { MessageScreen("Meet at the north gate, 6:40. Bring the signed copies.", {}, SendOptions(locked = true, passphrase = "abc"), {}, null, false, {}, {}) }
        draw("details") { DetailsScreen("Studio assets", {}, three, facts, SendOptions(), {}, null, false, {}, {}, {}, {}) }
        draw("details-error") {
            DetailsScreen("Contract", {}, listOf(data.contract), "1 file \u00b7 0.4 MB", SendOptions(minutes = 150, opensOnce = false), {}, Notice("The relay did not answer. Check your connection, then try again.", Notice.Kind.Error), false, {}, {}, {}, {})
        }
        draw("ticket") { TicketScreen("Studio assets", facts, DemoData.LINK, 360, true, false, true, {}, null, {}, {}, {}) }
    }

    @Test
    fun preparing() {
        stage()
        val covers = listOf(Cover(0.32f, 0.375f, 0.62f, 0.445f), Cover(0.32f, 0.51f, 0.83f, 0.58f), Cover(0.32f, 0.645f, 0.72f, 0.715f))
        draw("prepare-start") { PrepareScreen(data.specimenPicture, remember { PrepareEditor() }, "27 Dec 2026", null, {}, {}) }
        draw("prepare") { PrepareScreen(data.specimenPicture, remember { PrepareEditor(Preparation(covers, Stamp("For flat viewing only", "27 Dec 2026", 0.44f, 0.82f))) }, "27 Dec 2026", null, {}, {}) }
    }

    @Test
    fun receiving() {
        stage()
        draw("receive") { ReceiveScreen(null, receive, {}, {}, {}, {}) }
        draw("receive-real") { ReceiveScreen(null, receive, {}, null, {}, {}) }
        draw("request-setup") { RequestSetupScreen("Rental documents", {}, 60, {}, {}, {}) }
        fun open(senders: List<UiSender>, waiting: Int = 0, offline: Boolean = false) = @androidx.compose.runtime.Composable {
            RequestOpenScreen("Rental documents", DemoData.REQUEST, DemoData.ADDRESS, "20:00", senders, waiting, offline, null, {}, {}, {}, {})
        }
        val ready = UiSender("a", "482 193", "2 files, 6.9 MB: a picture and a PDF", SenderState.Ready, 102, until = "01:55", files = listOf(data.specimen, data.brief))
        val second = UiSender("b", "017 554", "1 file, 7.6 MB: a picture", SenderState.Ready, 117, until = "21:30", files = listOf(data.facade))
        draw("request-open", open(emptyList()))
        draw("request-ready", open(listOf(ready, second), 2))
        draw("request-differ") {
            val other = ready.copy(state = SenderState.CodesDiffer)
            RequestOpenScreen("Rental documents", DemoData.REQUEST, DemoData.ADDRESS, "20:00", listOf(other), 0, false, null, {}, {}, {}, {}, other)
        }
        draw("request-offline", open(listOf(ready), offline = true))
        draw("match") { MatchCodeScreen("482 193", "Do they see this code?", ready.offer, null, false, {}, {}, 102) }
        draw("senders") { SendersScreen(listOf(ready, second, ready.copy(id = "c", code = "906 341", state = SenderState.Arriving, progress = 0.4f)), 2, "a", {}, null, {}, {}, {}) }
        draw("senders-results") {
            RequestEndedScreen(RequestEnd.ClosedByYou, SenderState.entries.filterNot { it.isLive }.mapIndexed { i, state -> ready.copy(id = "$i", code = "%03d %03d".format(i * 111, 999 - i * 97), state = state) }, {}, {}, {})
        }
        draw("request-expired") { RequestEndedScreen(RequestEnd.Expired, listOf(second.copy(state = SenderState.Arrived), ready.copy(state = SenderState.RequestClosed)), {}, {}, {}) }
        draw("request-paused") { RequestEndedScreen(RequestEnd.TooManyTries, emptyList(), {}, {}, {}) }
        draw("folder") { ReceivedFolderScreen("Rental documents", listOf(ready.copy(state = SenderState.Arrived), second.copy(state = SenderState.Arrived)), "20:00", null, {}, {}, {}) }
        draw("folder-empty") { ReceivedFolderScreen("Rental documents", emptyList(), "20:00", null, {}, {}, {}) }
        draw("link-error") {
            LinkScreen("https://relay.example.org/d/AAAA", {}, true, false, "", {}, false, {}, null, false, {}, {}, {})
        }
        draw("link-gone") {
            LinkScreen("https://relay.example.org/d/AAAAAAAAAAAAAAAAAAAAAA#AQBF_9Uu5ZEwNj8dmhNnO", {}, false, true, "abc", {}, false, {}, Notice(RuntimeEnvironment.getApplication().getString(R.string.error_missing_drop), Notice.Kind.Error), false, {}, {}, {})
        }
        draw("found") { FoundScreen(true, "3h 40m left", "7.6 MB", null, false, {}, {}, {}, {}) }
        draw("opened-file") { OpenedScreen(null, listOf(data.facade), null, "7.6 MB", true, null, false, {}, {}, {}, {}, {}) }
        draw("opened-files") {
            OpenedScreen(null, listOf(data.facade.copy(saved = true), data.poster, data.brief), "Studio assets", facts, true, null, false, {}, {}, {}, {}, {})
        }
        draw("uploading") {
            DetailsScreen(
                "Studio assets", {}, three, facts, SendOptions(), {}, Notice("Encrypting and uploading, 42%", Notice.Kind.Busy, 0.42f), true, {}, {}, null, {}, uploading = true,
            )
        }
        draw("upload-stopped") {
            DetailsScreen(
                "Studio assets", {}, three, facts, SendOptions(), {},
                Notice(RuntimeEnvironment.getApplication().getString(R.string.upload_stopped), Notice.Kind.Error), false, {}, {}, null, {}, stopped = true,
            )
        }
        draw("opened-message") { OpenedScreen("Meet at the north gate, 6:40. Bring the signed copies.", emptyList(), null, "", true, null, false, {}, {}, {}, {}, {}) }
    }

    @Test
    fun following() {
        stage()
        draw("activity") { ActivityScreen(data.transfers, null, false, activity, {}, {}, {}) }
        draw("activity-empty") { ActivityScreen(emptyList(), null, false, activity, {}, {}, {}) }
        val t = data.transfers.first()
        draw("receipt-waiting") { ReceiptScreen(t, null, false, {}, {}, {}, {}) }
        for ((title, state) in listOf("opened" to DropState.Opened, "lapsed" to DropState.OpeningLapsed, "expired" to DropState.Expired, "revoked" to DropState.Revoked)) {
            draw("receipt-$title") { ReceiptScreen(t.copy(state = state, endedAt = "14:32"), null, false, {}, {}, {}, {}) }
        }
        draw("receipt-cut-short") { ReceiptScreen(t.copy(state = DropState.Revoked, endedAt = "14:32", openingStarted = true), null, false, {}, {}, {}, {}) }
        draw("settings") { SettingsScreen("relay.example.org", SettingsItem.entries, "Version 0.0.1", null, {}, {}) }
    }
}
