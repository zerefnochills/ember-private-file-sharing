package com.ember.mobile

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.ember.mobile.demo.DemoData
import com.ember.mobile.ui.DemoStrip
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.screens.MatchCodeScreen
import com.ember.mobile.ui.screens.PrepareEditor
import com.ember.mobile.ui.screens.PrepareScreen
import com.ember.mobile.ui.screens.ReceivedFolderScreen
import com.ember.mobile.ui.screens.RequestEnd
import com.ember.mobile.ui.screens.RequestEndedScreen
import com.ember.mobile.ui.screens.RequestOpenScreen
import com.ember.mobile.ui.screens.RequestSetupScreen
import com.ember.mobile.ui.screens.SenderState
import com.ember.mobile.ui.screens.SendersScreen
import com.ember.mobile.ui.screens.UiSender
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The request screens and Cover and Stamp on a small phone, with ordinary and with doubled text:
 * everything can be reached, is large enough to press, has a name that can be read out, and no
 * word is cut off.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h568dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RequestScreensFitTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val data by lazy { DemoData(app) }
    private val ready by lazy { UiSender("a", "482 193", "2 files, 6.9 MB: a picture and a PDF", SenderState.Ready, 102, until = "01:55", files = listOf(data.specimen, data.brief)) }
    private val second by lazy { UiSender("b", "017 554", "1 file, 7.6 MB: a picture", SenderState.Ready, 117, until = "21:30", files = listOf(data.facade)) }
    private val results by lazy { SenderState.entries.mapIndexed { i, state -> ready.copy(id = "$i", state = state, progress = 0.4f) } }

    private val screens: Map<String, @Composable () -> Unit> by lazy {
        mapOf(
            "setup" to { RequestSetupScreen("Rental documents", {}, 60, {}, {}, {}) },
            "open" to { RequestOpenScreen("Rental documents", DemoData.REQUEST, DemoData.ADDRESS, "20:00", emptyList(), 0, false, null, {}, {}, {}, {}) },
            "open-ready" to { RequestOpenScreen("Rental documents", DemoData.REQUEST, DemoData.ADDRESS, "20:00", listOf(ready, second), 2, false, null, {}, {}, {}, {}) },
            "open-offline" to { RequestOpenScreen("Rental documents", DemoData.REQUEST, DemoData.ADDRESS, "20:00", results, 1, true, null, {}, {}, {}, {}) },
            "match" to { MatchCodeScreen("482 193", app.getString(R.string.match_question_receiver), ready.offer, Notice(app.getString(R.string.request_offline), Notice.Kind.Error), false, {}, {}, 102, 2) },
            "senders" to { SendersScreen(listOf(ready, second) + results.drop(1), 2, "a", {}, null, {}, {}, {}) },
            "ended" to { RequestEndedScreen(RequestEnd.Expired, results.filterNot { it.state.isLive }, {}, {}, {}) },
            "paused" to { RequestEndedScreen(RequestEnd.TooManyTries, emptyList(), {}, {}, {}) },
            "folder" to { ReceivedFolderScreen("Rental documents", listOf(ready.copy(state = SenderState.Arrived), second.copy(state = SenderState.Arrived), second.copy(id = "c", state = SenderState.Cancelled)), "20:00", null, {}, {}, {}) },
            "prepare" to { PrepareScreen(data.specimenPicture, remember { PrepareEditor() }, "28 Dec 2026", null, {}) {} },
        )
    }

    private fun words(node: SemanticsNode): String =
        ((node.config.getOrNull(SemanticsProperties.ContentDescription) ?: emptyList()) + (node.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()) +
            listOfNotNull(node.config.getOrNull(SemanticsProperties.EditableText)?.text)).joinToString(" ").trim()

    private fun problems(name: String): List<String> {
        val found = mutableListOf<String>()
        val density = compose.density.density
        val clickable = compose.onAllNodes(hasClickAction())
        for (i in clickable.fetchSemanticsNodes().indices) {
            // Reachable, if need be by scrolling.
            runCatching { clickable[i].performScrollTo() }
            val node = clickable[i].fetchSemanticsNode()
            val what = words(node).ifEmpty { "a control without a name" }
            if (words(node).isEmpty()) found += "$name: $what"
            val size = node.touchBoundsInRoot
            if (size.width < 47.5f * density || size.height < 47.5f * density) found += "$name: \"$what\" is ${size.width / density} x ${size.height / density} dp"
            if (node.boundsInRoot.isEmpty) found += "$name: \"$what\" cannot be reached"
            if (node.boundsInRoot.right > 320 * density + 1) found += "$name: \"$what\" is wider than the screen"
        }
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
        for (node in texts) {
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            // hasVisualOverflow also reports rounding, so the lines are measured.
            for (layout in layouts) {
                val lines = 0 until layout.lineCount
                val wide = lines.maxOf { layout.getLineRight(it) - layout.getLineLeft(it) } - layout.size.width
                val tall = layout.getLineBottom(layout.lineCount - 1) - layout.size.height
                val short = lines.any { layout.isLineEllipsized(it) } || layout.getLineEnd(layout.lineCount - 1) < layout.layoutInput.text.length
                if (wide > 2 || tall > 2 || short) found += "$name: \"${words(node)}\" is cut off ($wide, $tall, $short)"
            }
        }
        return found.distinct()
    }

    private fun check(fontScale: Float) {
        var shown by mutableStateOf("setup")
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, fontScale)) { EmberTheme(false) { DemoStrip { key(shown) { screens.getValue(shown)() } } } }
        }
        val found = screens.keys.flatMap { name ->
            compose.runOnIdle { shown = name }
            compose.waitForIdle()
            if (name in listOf("open-ready", "match", "senders", "folder", "prepare")) shoot(compose, "small-$name-${if (fontScale > 1) "large" else "normal"}")
            // What people compare is on screen before anything is scrolled.
            val compared = mapOf("open" to DemoData.ADDRESS, "open-ready" to DemoData.ADDRESS, "match" to "482 193", "senders" to "482 193")[name]
            if (compared != null) compose.onAllNodes(hasText(compared, substring = true) and !hasClickAction() or (hasText(compared) and isSelectable()), useUnmergedTree = true)[0].assertIsDisplayed()
            problems(name)
        }
        assertEquals("", found.joinToString("\n"))
    }

    @Test
    fun ordinaryText() = check(1f)

    @Test
    fun doubledText() = check(2f)
}
