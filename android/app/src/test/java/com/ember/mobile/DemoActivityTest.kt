package com.ember.mobile

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.ember.mobile.demo.DemoActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The other demo tests use the screens directly. This one opens the demo as a person does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DemoActivityTest {
    @get:Rule val compose = createAndroidComposeRule<DemoActivity>()

    @Test
    fun opensWithTheStripAndTheSituations() {
        compose.onNodeWithText(compose.activity.getString(R.string.demo_strip)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.situations_action)).performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.situations_title)).assertIsDisplayed()
    }
}
