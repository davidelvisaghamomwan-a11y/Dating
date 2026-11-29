package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.model.FeedComment
import com.example.model.PublicProfile
import com.example.ui.components.buildCommentThreads
import com.example.ui.screens.AuthScreen
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class CommentRepliesAndAuthUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun buildCommentThreads_nestsDirectAndNestedRepliesUnderRootAndKeepsOrphansVisible() {
        val comments = listOf(
            FeedComment(
                id = "c1",
                postId = "p1",
                userId = "u1",
                authorName = "Maya",
                text = "Love this!",
                createdAt = Timestamp(Date(1_000L))
            ),
            FeedComment(
                id = "c2",
                postId = "p1",
                userId = "u2",
                authorName = "Liam",
                text = "Awesome photo!",
                createdAt = Timestamp(Date(2_000L))
            ),
            FeedComment(
                id = "c3_reply_to_c1",
                postId = "p1",
                userId = "u3",
                authorName = "Sofia",
                text = "Me too!",
                replyToCommentId = "c1",
                replyToAuthorName = "Maya",
                replyToText = "Love this!",
                createdAt = Timestamp(Date(3_000L))
            ),
            FeedComment(
                id = "c4_reply_to_c3",
                postId = "p1",
                userId = "u1",
                authorName = "Maya",
                text = "Thank you Sofia!",
                replyToCommentId = "c3_reply_to_c1",
                replyToAuthorName = "Sofia",
                replyToText = "Me too!",
                createdAt = Timestamp(Date(4_000L))
            ),
            FeedComment(
                id = "c5_orphan",
                postId = "p1",
                userId = "u4",
                authorName = "Noah",
                text = "Agreed on that point",
                replyToCommentId = "deleted_parent",
                replyToAuthorName = "DeletedUser",
                createdAt = Timestamp(Date(5_000L))
            )
        )

        val threads = buildCommentThreads(comments)
        assertEquals(3, threads.size)
        assertEquals("c1", threads[0].rootComment.id)
        assertEquals(listOf("c3_reply_to_c1", "c4_reply_to_c3"), threads[0].replies.map { it.id })
        assertEquals("c2", threads[1].rootComment.id)
        assertTrue(threads[1].replies.isEmpty())
        assertEquals("c5_orphan", threads[2].rootComment.id)
    }

    @Test
    fun authScreen_rendersCleanWhiteLoginLayoutWithoutWallpaperOverlay() {
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(412.dp, 915.dp)) {
                    AuthScreen(
                        onAuthSuccess = {},
                        enableAutoSignIn = false
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeBy(150)

        composeTestRule.onNodeWithTag("auth_brand_wordmark").assertIsDisplayed()
        composeTestRule.onNodeWithText("Phone number, username or email").assertIsDisplayed()
        composeTestRule.onNodeWithText("Password").assertIsDisplayed()
        composeTestRule.onNodeWithText("Forgot password?").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_login_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("Log In").assertIsDisplayed()
        composeTestRule.onNodeWithText("OR").assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_sign_in_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auth_switch_mode_text_button").assertIsDisplayed()

        // Toggle to Sign Up and verify extra fields appear cleanly
        composeTestRule.onNodeWithTag("auth_switch_mode_text_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(200)
        composeTestRule.onNodeWithTag("auth_signup_name_input").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("auth_forgot_password_button").fetchSemanticsNodes().size)
    }
}
