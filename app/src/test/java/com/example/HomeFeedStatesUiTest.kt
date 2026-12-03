package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.model.PublicProfile
import com.example.ui.screens.HomeFeedScreen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class HomeFeedStatesUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val currentUser = PublicProfile(userId = "me_1", displayName = "Me")

    @Test
    fun homeHeaderCreateShortcutOpensPostComposer() {
        composeTestRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(412.dp, 915.dp)) {
                    HomeFeedScreen(
                        myProfile = currentUser,
                        currentUserId = currentUser.userId
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_create_post_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_create_post_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_post_composer_sheet").assertExists()
    }

    @Test
    fun emptyTimelineShowsShimmerSkeletonWhileRefreshing() {
        // The shimmer is an infinite animation, so drive the clock manually instead of idling on it.
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(412.dp, 915.dp)) {
                    HomeFeedScreen(
                        myProfile = currentUser,
                        currentUserId = currentUser.userId,
                        isFeedRefreshing = true
                    )
                }
            }
        }

        composeTestRule.mainClock.advanceTimeBy(32L)
        composeTestRule.onNodeWithTag("feed_loading_skeleton").assertExists()
        composeTestRule.onNodeWithTag("feed_error_state").assertDoesNotExist()
    }

    @Test
    fun failedFeedShowsErrorStateAndRetryInvokesRefresh() {
        var retryCount = 0
        composeTestRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(412.dp, 915.dp)) {
                    HomeFeedScreen(
                        myProfile = currentUser,
                        currentUserId = currentUser.userId,
                        isFeedRefreshing = false,
                        feedErrorMessage = "Network unavailable",
                        onRefreshFeed = { retryCount++ }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_error_state").assertExists()
        composeTestRule.onNodeWithTag("feed_error_retry_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue("Retry should request a feed refresh", retryCount > 0)
        composeTestRule.onNodeWithTag("feed_loading_skeleton").assertDoesNotExist()
    }
}
