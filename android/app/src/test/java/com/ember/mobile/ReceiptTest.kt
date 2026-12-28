package com.ember.mobile

import android.app.Application
import android.app.job.JobScheduler
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.screens.OpenedScreen
import com.ember.mobile.ui.screens.ReceiptScreen
import com.ember.mobile.ui.screens.UiFile
import com.ember.mobile.ui.screens.UiTransfer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** What the phone remembers about sent transfers, how it learns what happened, and for how long. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReceiptTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis() / 1_000

    private fun drop(id: String, expiresAt: Long, name: String = "Lease and passport.pdf") =
        SentDrop("relay.example.org", id, "token", expiresAt, true, true, name, 10, 3_600, DropReceipt(DropState.Waiting), files = 3)

    @Before
    fun clear() {
        app.getSharedPreferences("ember_sent_drops", 0).edit().clear().commit()
        File(app.noBackupFilesDir, "sent-previews").deleteRecursively()
    }

    @Test
    fun anOpeningConfirmedJustBeforeTheEndIsStillLearned() {
        val store = SentDrops(app)
        store.add(drop("a", now - 5), now)
        val seen = store.read(now).single()
        assertEquals("shown as expired, on the phone's own word", DropReceipt(DropState.Expired, now - 5, confirmed = false), seen.receiptAt(now))
        assertTrue("so the relay is still asked", !seen.receipt.state.isOver)
        val told = store.update(mapOf("a" to DropReceipt(DropState.Opened, now - 60)), now).single()
        assertEquals(DropState.Opened, told.receiptAt(now).state)
        assertEquals(now, told.checkedAt)
    }

    @Test
    fun silenceChangesNothingAndAFinalAnswerStays() {
        val store = SentDrops(app)
        store.add(drop("a", now + 500), now)
        store.update(mapOf("a" to DropReceipt(DropState.Opening)), now)
        val silent = store.update(mapOf("a" to DropReceipt(DropState.NotChecked)), now + 50).single()
        assertEquals(DropState.Opening, silent.receipt.state)
        assertEquals("the time of the last real answer", now, silent.checkedAt)
        store.update(mapOf("a" to DropReceipt(DropState.Revoked, now)), now)
        assertEquals(DropState.Revoked, store.update(mapOf("a" to DropReceipt(DropState.GoneUnexplained)), now).single().receipt.state)
    }

    @Test
    fun theRecordSurvivesARestartAndOlderRecordsCanBeRead() {
        SentDrops(app).add(drop("a", now + 500), now)
        assertEquals(3, SentDrops(app).read(now).single().files)
        val old = """[{"host":"h","id":"b","token":"t","expires":${now + 9},"once":true,"file":true,"name":"x","size":1,"limit":9,"state":"Waiting","ended":0}]"""
        val read = SentDrops.decode(old).single()
        assertEquals(1, read.files)
        assertNull(read.checkedAt)
    }

    private val pictures = File(app.noBackupFilesDir, "sent-previews")

    private fun picture(width: Int = 900, height: Int = 600) = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    @Test
    fun aPictureGoesAsSoonAsItsTransferEndsAndTheNameAnHourLater() {
        val endings = listOf(
            DropState.Opened, DropState.OpeningLapsed, DropState.Expired, DropState.Revoked, DropState.Removed, DropState.GoneUnexplained,
        )
        for (ending in endings) {
            clear()
            val store = SentDrops(app)
            store.add(drop("ends", now + 5_000), now)
            store.add(drop("stays", now + 9_000), now)
            listOf("ends", "stays").forEach { store.previews.add(it, picture()) }
            store.update(mapOf("ends" to DropReceipt(DropState.Opening), "stays" to DropReceipt(DropState.NotChecked)), now)
            assertNotNull("$ending: still being opened", store.previews.find("ends"))

            store.update(mapOf("ends" to DropReceipt(ending, now)), now)
            assertNull("$ending", store.previews.find("ends"))
            assertNotNull(store.previews.find("stays"))
            assertEquals("the receipt keeps its name", "Lease and passport.pdf", store.read(now).first { it.blobId == "ends" }.name)
        }
    }

    @Test
    fun thePhoneRemovesAPictureAtTheTimeLimitWithoutAskingTheRelay() {
        val store = SentDrops(app)
        store.add(drop("a", now + 100), now)
        store.previews.add("a", picture())
        assertEquals(320, store.previews.find("a")!!.width)
        store.read(now + 99)
        assertNotNull(store.previews.find("a"))
        assertEquals("the entry is still there", 1, store.read(now + 100).size)
        assertTrue(pictures.list()!!.isEmpty())
        store.read(now + 100 + 3_601)
        assertTrue(app.getSharedPreferences("ember_sent_drops", 0).all.isEmpty())
    }

    @Test
    fun aPictureThatArrivesTooLateDoesNotStay() {
        val store = SentDrops(app)
        store.add(drop("a", now + 100), now)
        store.update(mapOf("a" to DropReceipt(DropState.Revoked, now)), now)
        store.previews.add("a", picture())
        store.previews.add("../../escape", picture(9, 6))
        assertEquals("only expected ids become file names", 1, pictures.list()!!.size)
        store.read(now + 1)
        assertTrue(pictures.list()!!.isEmpty())
    }

    @Test
    fun cleaningUpIsPlannedForWhenTheAppIsClosed() {
        val scheduler = app.getSystemService(JobScheduler::class.java)
        val wait = { scheduler.allPendingJobs.single().minLatencyMillis / 1_000 }
        val store = SentDrops(app)
        store.add(drop("a", now + 1_000), now)
        assertTrue("first the picture, at the time limit: ${wait()}", wait() in 990..1_010)
        store.update(mapOf("a" to DropReceipt(DropState.Opened, now)), now)
        assertTrue("then the name, an hour after it: ${wait()}", wait() in 4_590..4_610)
        store.remove("a", now)
        assertTrue(scheduler.allPendingJobs.isEmpty())
    }

    @Test
    fun cancellingAnOpeningThatHadStartedIsNotShownAsClean() {
        val store = SentDrops(app)
        store.add(drop("a", now + 500), now)
        store.update(mapOf("a" to DropReceipt(DropState.Revoked, now, openingStarted = true)), now)
        assertTrue("it survives a restart", SentDrops(app).read(now).single().receipt.openingStarted)
        val lapsed = drop("b", now - 1).copy(receipt = DropReceipt(DropState.Opening)).receiptAt(now)
        assertTrue(lapsed.openingStarted && !lapsed.confirmed)
    }

    @Test
    fun theReceiptSaysUntilWhenCancellingWorksAndWhatItCannotDo() {
        var shown by mutableStateOf(UiTransfer("a", "Notes", "1 file", DropState.Waiting, true, until = "18:00"))
        compose.setContent { EmberTheme { ReceiptScreen(shown, null, false, {}, {}, {}, {}) } }
        fun has(id: Int): Boolean {
            compose.waitForIdle()
            return compose.onAllNodes(hasText(app.getString(id), substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(has(R.string.receipt_cancel_until) && has(R.string.action_take_back))
        shown = shown.copy(opensOnce = false)
        assertTrue(has(R.string.receipt_cancel_until_many))
        shown = shown.copy(opensOnce = true, state = DropState.Opened, endedAt = "14:32")
        assertTrue(has(R.string.receipt_no_longer) && !has(R.string.action_take_back))
        shown = shown.copy(state = DropState.Revoked, openingStarted = true)
        assertTrue(has(R.string.fact_open_cut_short) && !has(R.string.fact_open_none))
        shown = shown.copy(openingStarted = false)
        assertTrue(has(R.string.fact_open_none) && has(R.string.receipt_copies))
    }

    @Test
    fun largeTextNeverBreaksALabelInsideAWord() {
        var scale by mutableStateOf(1f)
        val labels = listOf(R.string.fact_opening, R.string.fact_copy, R.string.fact_limit)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, scale)) {
                EmberTheme {
                    Box(Modifier.width(320.dp)) {
                        ReceiptScreen(UiTransfer("a", "Notes", "1 file", DropState.Revoked, true, endedAt = "14:32", until = "18:00"), null, false, {}, {}, {}, {})
                    }
                }
            }
        }
        for (next in listOf(1f, 1.3f, 1.5f, 1.8f, 2f)) {
            scale = next
            compose.waitForIdle()
            for (label in labels) {
                val text = app.getString(label)
                val found = mutableListOf<TextLayoutResult>()
                compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().forEach { node ->
                    node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(found)
                }
                val layout = found.first { it.layoutInput.text.text == text }
                for (line in 0 until layout.lineCount - 1) {
                    assertEquals("\"$text\" at $next", ' ', text[layout.getLineEnd(line) - 1])
                }
            }
        }
    }

    @Test
    fun aBusySharedNetworkIsExplainedWithTheRelaysOwnWaitingTime() {
        fun said(seconds: Long?) = transferErrorMessage(app.resources, RelayHttpException(429, seconds))
        assertEquals(app.getString(R.string.error_rate_limited), said(3))
        assertEquals(app.getString(R.string.error_rate_limited), said(null))
        assertTrue("7 minutes" in said(400))
    }

    @Test
    fun theReceiptSaysHowOldItsKnowledgeIsAndWhoReportedADeletion() {
        var shown by mutableStateOf(UiTransfer("a", "Notes", "1 file", DropState.Waiting, true, until = "18:00"))
        compose.setContent { EmberTheme { ReceiptScreen(shown, null, false, {}, {}, {}, {}) } }
        fun has(id: Int, vararg args: Any) = compose.onAllNodes(hasText(app.getString(id, *args), substring = true)).fetchSemanticsNodes().isNotEmpty()
        assertTrue(has(R.string.receipt_unanswered))
        shown = shown.copy(checkedAt = "14:30")
        compose.waitForIdle()
        assertTrue(has(R.string.receipt_checked, "14:30"))

        shown = shown.copy(state = DropState.Expired, endedAt = "18:00", confirmed = false)
        compose.waitForIdle()
        assertTrue("nobody has reported a deletion yet", has(R.string.fact_copy_expired, "18:00") && !has(R.string.fact_copy_deleted))
        shown = shown.copy(confirmed = true)
        compose.waitForIdle()
        assertTrue(has(R.string.fact_copy_deleted) && !has(R.string.fact_copy_expired, "18:00"))
    }

    @Test
    fun severalReceivedFilesCanBeSavedOneByOneOrTogether() {
        val all = List(3) { UiFile("$it", "file$it.jpg", "1 MB") }
        var files by mutableStateOf(all)
        val saved = mutableListOf<String>()
        var together = 0
        compose.setContent { EmberTheme { OpenedScreen(null, files, "Studio assets", "3 files", true, null, false, {}, { saved += it.id }, { together++ }, {}, {}) } }
        assertEquals(3, compose.onAllNodes(hasText(app.getString(R.string.action_save)) and hasClickAction()).fetchSemanticsNodes().size)
        compose.onAllNodes(hasText(app.getString(R.string.action_save)) and hasClickAction())[1].performClick()
        assertEquals(listOf("1"), saved)
        files = all.map { it.copy(saved = it.id == "1") }
        compose.waitForIdle()
        compose.onNode(hasText(app.resources.getQuantityString(R.plurals.action_save_rest, 2, 2)) and hasClickAction()).performClick()
        assertEquals(1, together)
        files = all.map { it.copy(saved = true) }
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodes(hasText(app.getString(R.string.action_done)) and hasClickAction()).fetchSemanticsNodes().size)
    }
}
