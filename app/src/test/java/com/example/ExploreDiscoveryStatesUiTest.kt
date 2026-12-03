package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.example.model.DiscoveryCandidate
import com.example.model.FeedPost
import com.example.model.PublicProfile
import com.example.model.VisibilityLevel
import com.example.ui.screens.ExploreSearchScreen
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ExploreDiscoveryStatesUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val creator = PublicProfile(
        userId = "u_creator",
        displayName = "Aria Chen",
        username = "aria.travels",
        photosVisibility = VisibilityLevel.EVERYONE,
        videosVisibility = VisibilityLevel.EVERYONE
    )

    private fun photoPost(index: Int) = FeedPost(
        id = "p_$index",
        userId = creator.userId,
        authorName = creator.displayName,
        caption = "Sunset frame $index",
        mediaType = "PHOTO",
        mediaDataUrl = "https://example.com/p_$index.jpg",
        createdAt = Timestamp(100L + index, 0)
    )

    private fun setExplore(
        posts: List<FeedPost> = emptyList(),
        isRefreshing: Boolean = false,
        errorMessage: String? = null,
        onRetry: () -> Unit = {}
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(412.dp, 915.dp)) {
                    ExploreSearchScreen(
                        currentUserId = "me_1",
                        myProfile = PublicProfile(userId = "me_1", displayName = "Me"),
                        searchableProfiles = listOf(DiscoveryCandidate(profile = creator, distanceKm = 4.0)),
                        feedPosts = posts,
                        profilesByUid = mapOf(creator.userId to creator),
                        onOpenUserProfile = {},
                        onToggleFeedPostLike = { _, _ -> },
                        onToggleFeedPostSave = { _, _ -> },
                        resolveFeedPostVideoFile = { Result.failure(IllegalStateException("none")) },
                        onRefreshExplore = onRetry,
                        isExploreRefreshing = isRefreshing,
                        exploreErrorMessage = errorMessage
                    )
                }
            }
        }
    }

    @Test
    fun exploreShowsTitleAndThreeColumnSquareMosaic() {
        setExplore(posts = (1..5).map(::photoPost))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("explore_title").assertIsDisplayed()

        val first = composeTestRule.onNodeWithTag("explore_grid_tile_feed_p_1").fetchSemanticsNode().boundsInRoot
        val second = composeTestRule.onNodeWithTag("explore_grid_tile_feed_p_2").fetchSemanticsNode().boundsInRoot
        val third = composeTestRule.onNodeWithTag("explore_grid_tile_feed_p_3").fetchSemanticsNode().boundsInRoot

        assertTrue("Tiles must be square, got ${first.width}x${first.height}", abs(first.width - first.height) < 1f)
        assertEquals("First row tiles must share a top edge", first.top, third.top, 1f)
        assertTrue("Second tile must sit right of the first", second.left >= first.right - 1f)
        assertTrue("Third tile must sit right of the second", third.left >= second.right - 1f)
    }

    @Test
    fun exploreShowsSkeletonWhileFirstPageLoads() {
        // The shimmer is an infinite animation, so drive the clock manually instead of idling on it.
        composeTestRule.mainClock.autoAdvance = false
        setExplore(posts = emptyList(), isRefreshing = true)
        composeTestRule.mainClock.advanceTimeBy(32L)

        composeTestRule.onNodeWithTag("explore_loading_skeleton").assertExists()
        composeTestRule.onNodeWithTag("explore_error_state").assertDoesNotExist()
    }

    @Test
    fun exploreShowsErrorStateAndRetryInvokesRefresh() {
        var retries = 0
        setExplore(posts = emptyList(), errorMessage = "Network unavailable", onRetry = { retries++ })
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("explore_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("explore_error_retry").performClick()
        composeTestRule.waitForIdle()
        assertTrue("Retry must request a discovery refresh", retries > 0)
        composeTestRule.onNodeWithTag("explore_loading_skeleton").assertDoesNotExist()
    }

    @Test
    fun exploreSearchDebouncesThenShowsEmptyResultState() {
        setExplore(posts = (1..3).map(::photoPost))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("explore_search_input").performTextInput("zzzz-no-match")
        // Pending debounce is surfaced as an inline progress indicator.
        composeTestRule.onNodeWithTag("explore_search_loading").assertExists()

        composeTestRule.waitUntil(3_000) {
            composeTestRule.onAllNodesWithText("No matching results").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onAllNodesWithText("No matching results")[0].assertIsDisplayed()
        composeTestRule.onNodeWithTag("explore_search_loading").assertDoesNotExist()
    }

    @Test
    fun exploreGridPaginatesBeyondTheFirstPage() {
        setExplore(posts = (1..45).map(::photoPost))
        composeTestRule.waitForIdle()

        // First page only: the 31st tile has not been revealed yet.
        composeTestRule.onNodeWithTag("explore_grid_tile_feed_p_31").assertDoesNotExist()

        // Reaching the end of the first page appends the next page of tiles.
        composeTestRule.onNodeWithTag("explore_grid_list")
            .performScrollToNode(hasTestTag("explore_grid_tile_feed_p_30"))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("explore_grid_list")
            .performScrollToNode(hasTestTag("explore_grid_tile_feed_p_31"))
        composeTestRule.onNodeWithTag("explore_grid_tile_feed_p_31").assertExists()
    }
}
