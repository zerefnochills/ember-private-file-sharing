package com.ember.mobile

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.ember.mobile.demo.DemoApp
import com.ember.mobile.ui.DemoStrip
import com.ember.mobile.ui.EmberTheme
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Films the demo, one picture per 60th of a second on the test clock. Runs only when
 * EMBER_FILM_DIR is set. Turn the pictures into a video with ffmpeg.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FilmTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private var frame = 0
    private lateinit var folder: File

    private fun roll(name: String, dark: Boolean) {
        val base = System.getenv("EMBER_FILM_DIR")
        assumeTrue(base != null)
        folder = File(base, name).apply { mkdirs() }
        compose.mainClock.autoAdvance = false
        compose.setContent { EmberTheme(dark) { DemoStrip { DemoApp {} } } }
    }

    private fun film(millis: Long) = repeat((millis * 60 / 1_000).toInt()) {
        compose.mainClock.advanceTimeByFrame()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        File(folder, "%05d.jpg".format(frame++)).outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        image.recycle()
    }

    private fun button(id: Int) = compose.onNode(hasText(app.getString(id)) and hasClickAction())

    private fun tap(id: Int, then: Long) {
        button(id).performClick()
        film(then)
    }

    @Test
    fun sending() {
        roll("send", dark = false)
        film(1_300)
        tap(R.string.action_add_files, 700)
        tap(R.string.demo_pick_action, 2_300)
        tap(R.string.action_continue, 600)
        val ruler = compose.onNode(hasContentDescription(app.getString(R.string.expires_in)))
        ruler.performScrollTo()
        film(300)
        ruler.performTouchInput { down(Offset(width * 0.47f, height * 0.4f)) }
        for (i in 1..60) {
            val at = if (i <= 34) 0.47f - 0.32f * i / 34 else 0.15f + 0.26f * (i - 34) / 26
            ruler.performTouchInput { moveTo(Offset(width * at, height * 0.4f)) }
            film(17)
        }
        ruler.performTouchInput { up() }
        film(600)
        tap(R.string.action_create_link, 3_600)
    }

    @Test
    fun receiving() {
        roll("receive", dark = true)
        film(400)
        button(R.string.tab_receive).performClick()
        film(1_800)
        tap(R.string.action_ask, 700)
        tap(R.string.action_open_request, 4_700)
        tap(R.string.action_match, 3_400)
    }

    @Test
    fun followingUp() {
        roll("receipt", dark = false)
        film(300)
        button(R.string.tab_activity).performClick()
        film(900)
        compose.onNode(hasText("Studio assets") and hasClickAction()).performClick()
        film(700)
        tap(R.string.action_check, 1_300)
        tap(R.string.action_check, 2_400)
        compose.onNodeWithContentDescription(app.getString(R.string.action_back)).performClick()
        film(1_200)
    }

    @Test
    fun stamping() {
        roll("stamp", dark = false)
        film(100)
        button(R.string.action_add_files).performClick()
        film(200)
        for (name in listOf("Facade.jpg", "Poster.png", "Brief.pdf", "Specimen card.jpg")) compose.onNode(hasText(name) and hasClickAction()).performClick()
        film(400)
        tap(R.string.demo_pick_action, 1_100)
        tap(R.string.action_continue, 400)
        compose.onNodeWithContentDescription(app.getString(R.string.cover_and_stamp_named, "Specimen card.jpg")).performClick()
        film(600)
        val picture = compose.onNodeWithContentDescription(app.getString(R.string.picture_copy))
        for ((top, right) in listOf(0.375f to 0.62f, 0.51f to 0.83f, 0.645f to 0.72f)) {
            picture.performTouchInput { down(Offset(width * 0.32f, height * top)) }
            for (i in 1..18) {
                picture.performTouchInput { moveTo(Offset(width * (0.32f + (right - 0.32f) * i / 18), height * (top + 0.07f * i / 18))) }
                film(17)
            }
            picture.performTouchInput { up() }
            film(200)
        }
        tap(R.string.action_cover_code, 500)
        tap(R.string.tool_stamp, 300)
        for (end in 3..21 step 3) {
            compose.onNode(hasSetTextAction()).performTextReplacement("For flat viewing only".take(end))
            film(50)
        }
        film(300)
        tap(R.string.action_stamp, 1_600)
        tap(R.string.action_use_copy, 900)
    }
}
