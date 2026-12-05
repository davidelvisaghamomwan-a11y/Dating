package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.content.ContextCompat
import com.example.ui.components.LaunchSplashOverlay
import com.example.ui.components.SPLASH_DISPLAY_DURATION_MS
import com.example.ui.theme.KindredTheme
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class SplashScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun splashDrawableResources_inflateCleanly() {
        val app = RuntimeEnvironment.getApplication()
        assertNotNull(ContextCompat.getDrawable(app, R.drawable.app_splash_screen))
        assertNotNull(ContextCompat.getDrawable(app, R.drawable.launch_screen_background))
        assertNotNull(ContextCompat.getDrawable(app, R.drawable.ic_splash_transparent))
    }

    @Test
    fun launchSplashOverlay_showsAndHidesCleanly() {
        val app = RuntimeEnvironment.getApplication()
        val description = app.getString(R.string.cd_splash_screen)
        var visible by mutableStateOf(true)

        composeTestRule.setContent {
            KindredTheme {
                LaunchSplashOverlay(visible = visible)
            }
        }

        composeTestRule.onNodeWithTag("app_splash_screen").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(description).assertIsDisplayed()

        visible = false
        composeTestRule.waitForIdle()

        assertTrue(
            composeTestRule.onAllNodesWithTag("app_splash_screen").fetchSemanticsNodes().isEmpty()
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], qualifiers = "w360dp-h800dp-xhdpi")
class SplashScreenAndroid12ActivityTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivity_showsSplashThenDismissesAfterDuration() {
        composeTestRule.onNodeWithTag("app_splash_screen").assertIsDisplayed()

        composeTestRule.mainClock.advanceTimeBy(SPLASH_DISPLAY_DURATION_MS + 500L)
        composeTestRule.waitForIdle()

        assertTrue(
            composeTestRule.onAllNodesWithTag("app_splash_screen").fetchSemanticsNodes().isEmpty()
        )
    }
}
