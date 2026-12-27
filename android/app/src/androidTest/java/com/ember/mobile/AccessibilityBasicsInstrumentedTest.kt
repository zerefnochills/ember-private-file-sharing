package com.ember.mobile

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Before
import org.junit.Test

class AccessibilityBasicsInstrumentedTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun acceptTermsForExistingMainScreenChecks() {
        compose.activity.getSharedPreferences("ember_app", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("terms_accepted_v1", true).commit()
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
    }

    @Test
    fun primaryControlsExposeLabelsAndMinimumTouchTargets() {
        val context = compose.activity

        for (action in listOf(R.string.action_add_files, R.string.action_message, R.string.action_photos, R.string.tab_receive, R.string.tab_activity)) {
            assertMinimumTouchTarget(compose.onNodeWithText(context.getString(action)))
        }
        compose.onNodeWithText(context.getString(R.string.action_message)).performScrollTo().performClick()
        assertMinimumTouchTarget(compose.onNodeWithText(context.getString(R.string.open_once)).performScrollTo())
        assertMinimumTouchTarget(compose.onNodeWithContentDescription(context.getString(R.string.expires_in)).performScrollTo())
    }

    private fun assertMinimumTouchTarget(node: SemanticsNodeInteraction) {
        node.assertIsDisplayed()
        val bounds = node.fetchSemanticsNode().boundsInRoot
        val widthDp = with(compose.density) { bounds.width.toDp().value }
        val heightDp = with(compose.density) { bounds.height.toDp().value }
        assertTrue("Touch target is narrower than 48 dp", widthDp >= 48f)
        assertTrue("Touch target is shorter than 48 dp", heightDp >= 48f)
    }
}
