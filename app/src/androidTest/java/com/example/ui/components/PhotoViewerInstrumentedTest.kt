package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.center
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Runs the real viewer on an emulator, where gestures and springs use the device's frame clock.
 * Screenshots are written to the app's external files dir under "screens" for the CI job to upload.
 */
class PhotoViewerInstrumentedTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val items = listOf(
        PhotoViewerItem("p1", "https://example.invalid/1.jpg"),
        PhotoViewerItem("p2", "https://example.invalid/2.jpg"),
        PhotoViewerItem("p3", "https://example.invalid/3.jpg")
    )

    private fun setViewer(onDismiss: () -> Unit = {}) {
        composeTestRule.setContent {
            PhotoViewerDialog(
                items = items,
                initialIndex = 0,
                tileBounds = TileBoundsRegistry(),
                onDismiss = onDismiss
            )
        }
    }

    private fun rootWidth(): Float =
        composeTestRule.onNodeWithTag(PHOTO_VIEWER_ROOT_TAG).fetchSemanticsNode().size.width.toFloat()

    /**
     * Left edge of a page in its window; 0 means it sits fullscreen, a page width away means off to the side.
     * Returns null while the page is not in the tree, so waitUntil can retry instead of failing.
     */
    private fun pageLeftOrNull(key: String): Float? =
        composeTestRule.onAllNodesWithTag(photoViewerPageTag(key))
            .fetchSemanticsNodes()
            .firstOrNull()
            ?.boundsInRoot
            ?.left

    private fun pageLeft(key: String): Float =
        pageLeftOrNull(key) ?: error("Photo page $key is not in the tree")

    private fun saveScreenshot(name: String) {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext
            .getExternalFilesDir("screens") ?: return
        dir.mkdirs()
        val bitmap = composeTestRule.onNodeWithTag(PHOTO_VIEWER_ROOT_TAG)
            .captureToImage()
            .asAndroidBitmap()
        FileOutputStream(File(dir, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun opensFullscreenOnTheFirstPhoto() {
        setViewer()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(photoViewerPageTag("p1")).assertExists()
        assertEquals(0f, pageLeft("p1"), 2f)
        assertEquals(rootWidth(), composeTestRule.onNodeWithTag(photoViewerPageTag("p1"))
            .fetchSemanticsNode().size.width.toFloat(), 2f)
        saveScreenshot("01_open_fullscreen")
    }

    @Test
    fun fastSwipeLeftAdvancesToTheNextPhoto() {
        setViewer()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(PHOTO_VIEWER_ROOT_TAG).performTouchInput { swipeLeft() }
        composeTestRule.waitUntil(timeoutMillis = 3_000) { pageLeftOrNull("p2")?.let { abs(it) < 2f } == true }

        assertEquals(0f, pageLeft("p2"), 2f)
        assertTrue(pageLeft("p1") < -rootWidth() / 2f)
        saveScreenshot("02_after_swipe_left")
    }

    @Test
    fun shortSlowDragSpringsBackToTheSamePhoto() {
        setViewer()
        composeTestRule.waitForIdle()

        // 120 px at a slow pace: under 30% of the width and below flick speed, so it must snap back.
        composeTestRule.onNodeWithTag(PHOTO_VIEWER_ROOT_TAG).performTouchInput {
            down(center)
            repeat(12) {
                moveBy(Offset(-10f, 0f))
                advanceEventTime(100)
            }
            up()
        }
        composeTestRule.waitUntil(timeoutMillis = 3_000) { pageLeftOrNull("p1")?.let { abs(it) < 2f } == true }

        assertEquals(0f, pageLeft("p1"), 2f)
        assertTrue(pageLeft("p2") > rootWidth() / 2f)
    }

    @Test
    fun downwardSwipePastThresholdDismisses() {
        var dismissed = false
        setViewer(onDismiss = { dismissed = true })
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(PHOTO_VIEWER_ROOT_TAG).performTouchInput { swipeDown() }
        composeTestRule.waitUntil(timeoutMillis = 5_000) { dismissed }

        assertTrue(dismissed)
    }

    @Test
    fun shortSlowDownwardDragDoesNotDismiss() {
        var dismissed = false
        setViewer(onDismiss = { dismissed = true })
        composeTestRule.waitForIdle()

        // About 60 px at a slow pace: below the 100 dp release distance, so the photo returns.
        composeTestRule.onNodeWithTag(PHOTO_VIEWER_ROOT_TAG).performTouchInput {
            down(center)
            repeat(3) {
                moveBy(Offset(0f, 20f))
                advanceEventTime(200)
            }
            up()
        }
        composeTestRule.waitForIdle()

        assertFalse(dismissed)
        composeTestRule.onNodeWithTag(photoViewerPageTag("p1")).assertExists()
    }
}
