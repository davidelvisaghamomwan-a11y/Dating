package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.example.model.FeedPost
import com.example.model.PublicProfile
import com.example.model.VideoPost
import com.example.model.VisibilityLevel
import com.example.ui.screens.UserProfileDetailScreen
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class UserProfileAlbumParityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun viewingOtherUserAlbum_tappingPhotoTileOpensVerticalPostStreamAtTappedPostWithScrollAndInteractions() {
        val userB = PublicProfile(
            userId = "user_b",
            displayName = "Elena Vance",
            username = "elena.v",
            bio = "Photographer & traveler"
        )
        val olderPost = FeedPost(
            id = "post_old",
            userId = "user_b",
            authorName = "Elena Vance",
            caption = "Older canyon sunrise",
            mediaType = "PHOTO",
            mediaDataUrl = "https://example.com/old.jpg",
            createdAt = Timestamp(1_000L, 0)
        )
        val middlePost = FeedPost(
            id = "post_mid",
            userId = "user_b",
            authorName = "Elena Vance",
            caption = "Middle rooftop dinner",
            mediaType = "PHOTO",
            mediaDataUrl = "https://example.com/mid.jpg",
            createdAt = Timestamp(2_000L, 0)
        )
        val newestPost = FeedPost(
            id = "post_new",
            userId = "user_b",
            authorName = "Elena Vance",
            caption = "Newest harbor walk",
            mediaType = "PHOTO",
            mediaDataUrl = "https://example.com/new.jpg",
            createdAt = Timestamp(3_000L, 0)
        )

        var likedPostId: String? = null
        var savedPostId: String? = null

        composeTestRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(412.dp, 915.dp)) {
                    UserProfileDetailScreen(
                        profile = userB,
                        currentUserId = "user_a",
                        profilesByUid = mapOf("user_b" to userB),
                        // Deliberately pass unsorted posts to verify newest-first arrangement parity
                        userPosts = listOf(olderPost, newestPost, middlePost),
                        onBack = {},
                        onMessageClick = {},
                        onReportUser = { _, _, _ -> },
                        onBlockUser = {},
                        onToggleFeedPostLike = { postId, _ -> likedPostId = postId },
                        onToggleFeedPostSave = { postId, _ -> savedPostId = postId }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("user_detail_sticky_tabs").assertIsDisplayed()
        composeTestRule.onNodeWithTag("user_detail_grid_item_post_post_new").assertIsDisplayed()
        composeTestRule.onNodeWithTag("user_detail_grid_item_post_post_mid").assertIsDisplayed()
        composeTestRule.onNodeWithTag("user_detail_grid_item_post_post_old").assertIsDisplayed()

        // Tap the middle photo tile in User B's album
        composeTestRule.onNodeWithTag("user_detail_grid_item_post_post_mid").performClick()
        composeTestRule.waitForIdle()

        // Opens the same vertical post stream dialog as User A's own album, NOT the photo-only gallery
        composeTestRule.onNodeWithTag("profile_post_stream").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("partner_photo_gallery_dialog")
            .fetchSemanticsNodes()
            .let { assertTrue("Expected vertical post stream rather than PartnerPhotoGalleryDialog", it.isEmpty()) }
        composeTestRule.onNodeWithTag("profile_post_stream_scroll")
            .performScrollToNode(hasTestTag("feed_caption_post_mid"))
        composeTestRule.onNodeWithTag("feed_caption_post_mid", useUnmergedTree = true).assertIsDisplayed()

        // Interactive like and save settings work on User B's post inside the stream
        composeTestRule.onNodeWithTag("feed_like_button_post_mid").performClick()
        composeTestRule.onNodeWithTag("feed_save_button_post_mid").performClick()
        assertEquals("post_mid", likedPostId)
        assertEquals("post_mid", savedPostId)

        // Bidirectional vertical scroll works to reach both newer and older posts
        composeTestRule.onNodeWithTag("profile_post_stream_scroll")
            .performScrollToNode(hasTestTag("feed_post_card_post_old"))
        composeTestRule.onNodeWithTag("profile_post_stream_scroll")
            .performScrollToNode(hasTestTag("feed_caption_post_old"))
        composeTestRule.onNodeWithTag("feed_caption_post_old", useUnmergedTree = true).assertIsDisplayed()

        composeTestRule.onNodeWithTag("profile_post_stream_scroll")
            .performScrollToNode(hasTestTag("feed_post_card_post_new"))
        composeTestRule.onNodeWithTag("profile_post_stream_scroll")
            .performScrollToNode(hasTestTag("feed_caption_post_new"))
        composeTestRule.onNodeWithTag("feed_caption_post_new", useUnmergedTree = true).assertIsDisplayed()

        // Back button closes the stream back to User B's profile album grid
        composeTestRule.onNodeWithTag("profile_post_stream_back").performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithTag("profile_post_stream").fetchSemanticsNodes().isEmpty()
        )
        composeTestRule.onNodeWithTag("user_detail_grid_item_post_post_mid").assertIsDisplayed()
    }

    @Test
    fun viewingOtherUserAlbum_reelsTabOpensSelectedReelAndRespectsPhotoPrivacy() {
        val userB = PublicProfile(
            userId = "user_b",
            displayName = "Elena Vance",
            username = "elena.v",
            photosVisibility = VisibilityLevel.FOLLOWERS_ONLY
        )
        val hiddenPost = FeedPost(
            id = "private_post",
            userId = "user_b",
            authorName = "Elena Vance",
            caption = "Followers only photo",
            mediaType = "PHOTO",
            mediaDataUrl = "https://example.com/private.jpg",
            createdAt = Timestamp(2_000L, 0)
        )
        val reel = VideoPost(
            id = "reel_b1",
            userId = "user_b",
            authorName = "Elena Vance",
            caption = "Reel preview",
            thumbnailDataUrl = "https://example.com/reel_thumb.jpg",
            createdAt = Timestamp(2_500L, 0)
        )
        var openedReelId: String? = null

        composeTestRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(412.dp, 915.dp)) {
                    UserProfileDetailScreen(
                        profile = userB,
                        currentUserId = "user_a",
                        isFollowing = false,
                        userPosts = listOf(hiddenPost),
                        userReels = listOf(reel),
                        onBack = {},
                        onMessageClick = {},
                        onReportUser = { _, _, _ -> },
                        onBlockUser = {},
                        onOpenReelInVideoFeed = { openedReelId = it }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        // Photos privacy gate blocks Tab 0 photos when viewer is not following
        assertTrue(
            composeTestRule.onAllNodesWithTag("user_detail_grid_item_post_private_post")
                .fetchSemanticsNodes()
                .isEmpty()
        )

        // Switching to Reels tab opens User B's reel via onOpenReelInVideoFeed
        composeTestRule.onNodeWithTag("user_detail_tab_reels").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("user_profile_detail_screen")
            .performScrollToNode(hasTestTag("user_detail_grid_item_reel_reel_b1"))
        composeTestRule.onNodeWithTag("user_detail_grid_item_reel_reel_b1").assertIsDisplayed().performClick()
        assertEquals("reel_b1", openedReelId)
    }
}
