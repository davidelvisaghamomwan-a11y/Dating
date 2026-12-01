package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.model.VideoPost
import com.example.ui.screens.AdminStorageScreen
import com.example.util.StorageInventory
import com.example.util.buildStorageInventory
import com.google.firebase.Timestamp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class AdminStorageUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun adminStorageScreen_showsTrackedReelFilesAndSizes() {
        val reel = VideoPost(
            id = "reel_storage",
            userId = "u1",
            authorName = "Maya Lin",
            mediaStoragePath = "users/u1/reels/reel_storage.mp4",
            thumbnailStoragePath = "users/u1/reels/reel_storage.jpg",
            mediaByteSize = 3L * 1024 * 1024,
            createdAt = Timestamp(100L, 0)
        )
        val inventory = buildStorageInventory(
            feedPosts = emptyList(),
            videoPosts = listOf(reel)
        )
        var backClicked = false

        composeTestRule.setContent {
            MaterialTheme {
                AdminStorageScreen(
                    inventory = inventory,
                    onBack = { backClicked = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("admin_storage_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_storage_total").assertTextEquals("3.0 MB")
        composeTestRule.onNodeWithTag("admin_storage_files").assertTextEquals("2")
        composeTestRule.onNodeWithTag("admin_storage_duplicates").assertTextEquals("0")
        composeTestRule.onNodeWithTag("admin_storage_embedded").assertTextEquals("0")
        composeTestRule.onNodeWithTag("admin_storage_asset_0").assertIsDisplayed()
        composeTestRule.onNodeWithText("users/u1/reels/reel_storage.mp4").assertIsDisplayed()

        composeTestRule.onNodeWithTag("admin_storage_back").performClick()
        assertTrue(backClicked)
    }

    @Test
    fun adminStorageScreen_statesThatUnreferencedObjectsCannotBeListed() {
        composeTestRule.setContent {
            MaterialTheme {
                AdminStorageScreen(
                    inventory = StorageInventory(assets = emptyList(), embeddedMediaCount = 0),
                    onBack = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("admin_storage_note").assertIsDisplayed()
        composeTestRule
            .onNodeWithText("No stored media is referenced by current posts or reels.")
            .assertIsDisplayed()
    }
}
