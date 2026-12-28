package com.ember.mobile

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.ember.mobile.demo.DemoData
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.screens.Preparation
import com.ember.mobile.ui.screens.PrepareEditor
import com.ember.mobile.ui.screens.PrepareScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrepareEditorTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val editor = PrepareEditor()
    private var used: Preparation? = null

    private fun open() {
        val card = DemoData(app).specimenPicture
        compose.setContent { EmberTheme { PrepareScreen(card, editor, "27 Dec 2026", null, {}) { used = it } } }
        // The search for codes runs beside the screen.
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(app.getString(R.string.prepare_searching))).fetchSemanticsNodes().isEmpty() }
    }

    private fun board() = compose.onNodeWithContentDescription(app.getString(R.string.picture_copy))
    private fun icon(id: Int) = compose.onNodeWithContentDescription(app.getString(id))
    private fun text(id: Int, vararg args: Any) = compose.onNodeWithText(app.getString(id, *args))

    private fun drag(x1: Float, y1: Float, x2: Float, y2: Float) = board().performTouchInput {
        down(Offset(width * x1, height * y1))
        for (i in 1..10) moveTo(Offset(width * (x1 + (x2 - x1) * i / 10), height * (y1 + (y2 - y1) * i / 10)))
        up()
    }

    private fun near(expected: Cover, actual: Cover, by: Float = 0.006f) {
        for ((a, b) in listOf(expected.left to actual.left, expected.top to actual.top, expected.right to actual.right, expected.bottom to actual.bottom)) {
            assertEquals("$expected and $actual", a, b, by)
        }
    }

    @Test
    fun stepsCanBeTakenBackAndDoneAgain() {
        val one = Cover(0.1f, 0.1f, 0.2f, 0.2f)
        editor.addCover(one)
        editor.addCover(Cover(0.3f, 0.3f, 0.4f, 0.4f))
        assertTrue(editor.changed)
        editor.undo()
        assertEquals(listOf(one), editor.work.covers)
        assertNull("nothing points at a cover that is gone", editor.selected)
        editor.undo()
        assertTrue(editor.work.isEmpty && !editor.canUndo && !editor.changed)
        editor.undo()
        editor.redo()
        editor.redo()
        editor.redo()
        assertEquals(2, editor.work.covers.size)
        assertFalse(editor.canRedo)
        // A new step after going back replaces what was ahead.
        editor.undo()
        editor.change(editor.work.copy(stamp = Stamp("A", "", 0.5f, 0.5f)))
        assertFalse(editor.canRedo)
        assertEquals(1, editor.work.covers.size)
    }

    @Test
    fun typingIsOneStepAndSoIsOneMoveOfASlider() {
        editor.change(Preparation(stamp = Stamp("A", "", 0.5f, 0.5f)))
        for (word in listOf("Ab", "Abc", "Abcd")) editor.change(editor.work.copy(stamp = editor.work.stamp!!.copy(purpose = word)), "purpose")
        editor.undo()
        assertEquals("A", editor.work.stamp!!.purpose)
        editor.redo()
        for (size in listOf(1.1f, 1.2f)) editor.change(editor.work.copy(stamp = editor.work.stamp!!.copy(size = size)), "size")
        editor.seal()
        editor.change(editor.work.copy(stamp = editor.work.stamp!!.copy(size = 1.5f)), "size")
        editor.undo()
        assertEquals(1.2f, editor.work.stamp!!.size)
        editor.undo()
        assertEquals(1f, editor.work.stamp!!.size)
    }

    @Test
    fun aCoverIsDrawnResizedMovedAndRemovedByTouch() {
        open()
        drag(0.30f, 0.30f, 0.60f, 0.50f)
        near(Cover(0.30f, 0.30f, 0.60f, 0.50f), editor.work.covers.single())
        shoot(compose, "prepare-selected")
        assertEquals("a new cover can be corrected at once", 0, editor.selected)
        drag(0.60f, 0.50f, 0.72f, 0.62f)
        near(Cover(0.30f, 0.30f, 0.72f, 0.62f), editor.work.covers.single())
        drag(0.51f, 0.46f, 0.41f, 0.36f)
        near(Cover(0.20f, 0.20f, 0.62f, 0.52f), editor.work.covers.single())
        drag(0.40f, 0.40f, 1.4f, 0.40f)
        near(Cover(0.58f, 0.20f, 1f, 0.52f), editor.work.covers.single())
        text(R.string.action_remove_cover).performScrollTo().performClick()
        assertTrue(editor.work.covers.isEmpty())
        repeat(5) { icon(R.string.action_undo).performClick() }
        assertTrue(editor.work.isEmpty)
        icon(R.string.action_undo).assertIsNotEnabled()
        icon(R.string.action_redo).assertIsEnabled().performClick()
        near(Cover(0.30f, 0.30f, 0.60f, 0.50f), editor.work.covers.single())
    }

    @Test
    fun aTapSelectsAndASmallCoverCanBeMadeLarger() {
        open()
        drag(0.30f, 0.30f, 0.38f, 0.34f)
        board().performTouchInput { down(Offset(width * 0.8f, height * 0.8f)); up() }
        assertNull(editor.selected)
        board().performTouchInput { down(Offset(width * 0.34f, height * 0.32f)); up() }
        assertEquals(0, editor.selected)
        drag(0.385f, 0.345f, 0.70f, 0.60f)
        near(Cover(0.30f, 0.30f, 0.70f, 0.60f), editor.work.covers.single(), 0.01f)
    }

    @Test
    fun lookingCloserMakesCoversMorePreciseAndNeverDrawsOne() {
        open()
        board().performTouchInput {
            down(0, Offset(width * 0.45f, height * 0.5f))
            down(1, Offset(width * 0.55f, height * 0.5f))
            for (i in 1..10) {
                moveTo(0, Offset(width * (0.45f - 0.02f * i), height * 0.5f))
                moveTo(1, Offset(width * (0.55f + 0.02f * i), height * 0.5f))
            }
            up(0)
            up(1)
        }
        assertTrue("two fingers must not cover anything", editor.work.covers.isEmpty())
        drag(0.25f, 0.25f, 0.75f, 0.75f)
        val cover = editor.work.covers.single()
        val wide = cover.right - cover.left
        assertTrue("half the frame is now a small part of the picture: $wide", wide in 0.08f..0.2f)
        assertEquals("and still around the middle", 0.5f, (cover.left + cover.right) / 2, 0.02f)
    }

    @Test
    fun coversCanBeMadeWithoutDrawing() {
        open()
        text(R.string.action_add_cover).performScrollTo().performClick()
        val before = editor.work.covers.single()
        repeat(4) { icon(R.string.cover_left).performScrollTo().performClick() }
        icon(R.string.cover_down).performClick()
        near(before.copy(left = before.left - 0.02f, right = before.right - 0.02f, top = before.top + 0.005f, bottom = before.bottom + 0.005f), editor.work.covers.single(), 0.0005f)
        text(R.string.cover_size).performClick()
        repeat(200) { editor.nudge(-1, -1, size = true) }
        val smallest = editor.work.covers.single()
        assertTrue("it never disappears", smallest.right > smallest.left && smallest.bottom > smallest.top)
    }

    @Test
    fun theStampIsAdjustableAndShownInTheCopy() {
        open()
        text(R.string.tool_stamp).performScrollTo().performClick()
        text(R.string.action_stamp).performScrollTo().assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText(app.getString(R.string.field_purpose), substring = true)).performScrollTo().performTextReplacement("Flat viewing")
        text(R.string.action_stamp).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(Stamp("Flat viewing", "27 Dec 2026", 0.5f, 0.5f), editor.work.stamp)
        shoot(compose, "prepare-stamp")
        fun slide(id: Int, value: Float) = icon(id).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        slide(R.string.stamp_size, 1.5f)
        slide(R.string.stamp_angle, 20f)
        slide(R.string.stamp_strength, 0.5f)
        text(R.string.stamp_repeated).performScrollTo().performClick()
        val stamp = editor.work.stamp!!
        assertEquals(1.5f, stamp.size, 0.01f)
        assertEquals(20f, stamp.angle, 0.01f)
        assertEquals(0.5f, stamp.strength, 0.01f)
        assertTrue(stamp.repeated)
        shoot(compose, "prepare-repeated")
        compose.onNode(hasSetTextAction() and hasText("27 Dec 2026", substring = true)).performScrollTo().performTextReplacement("")
        assertEquals("the date can be left out", "", editor.work.stamp!!.date)
        repeat(2) { icon(R.string.action_undo).performClick() }
        assertFalse(editor.work.stamp!!.repeated)
        assertEquals("27 Dec 2026", editor.work.stamp!!.date)
    }

    @Test
    fun aVisibleCodeHasToBeConfirmed() {
        open()
        drag(0.30f, 0.30f, 0.60f, 0.40f)
        text(R.string.action_use_copy).performClick()
        text(R.string.ask_code_title).assertIsDisplayed()
        assertNull("not without asking", used)
        shoot(compose, "prepare-code")
        text(R.string.action_keep_editing).performClick()
        text(R.string.action_cover_code).performScrollTo().performClick()
        text(R.string.action_use_copy).performClick()
        assertEquals(2, used!!.covers.size)
    }

    @Test
    fun theOriginalCanBeComparedButNotChanged() {
        open()
        drag(0.30f, 0.30f, 0.60f, 0.40f)
        text(R.string.prepare_before).performClick()
        icon(R.string.picture_original).performTouchInput {
            down(Offset(width * 0.1f, height * 0.1f))
            moveTo(Offset(width * 0.9f, height * 0.9f))
            up()
        }
        assertEquals(1, editor.work.covers.size)
        text(R.string.prepare_after).performClick()
        board().assertIsDisplayed()
    }
}
