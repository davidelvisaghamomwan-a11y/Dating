package com.example

import android.net.Uri
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.data.DeviceMediaSource
import com.example.data.MediaAccessChecker
import com.example.model.KindredMediaItem
import com.example.model.KindredMediaType
import com.example.model.MediaAlbum
import com.example.model.MediaPickerMode
import com.example.model.StoryMediaDestination
import com.example.model.StoryMediaHandoff
import com.example.ui.components.KindredMediaPicker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Regression coverage for the Story creation screen using the same media picker as Create Post:
 * recent photos and videos, a camera control that hands off to the device camera app, albums,
 * retryable permission denial, and the hand-off into the existing Story editor/preview/upload.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class StoriesMediaPickerRegressionTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /**
     * `FileProvider` caches its parsed `<paths>` roots per authority in a process-wide static map,
     * and it keeps whatever cache directory the *first* caller in the process had. Robolectric
     * gives every test method its own data directory, so the second test in this class that opens
     * the camera resolved those stale roots and threw
     * "Failed to find configured root that contains …/story_media_capture/story_video_….mp4" —
     * a test-isolation artefact, not a picker bug (the roots in `res/xml/file_paths.xml` do cover
     * `story_media_capture/`, and the same helper works for photos and for chat video capture).
     * Clearing the cache before each test makes the roots resolve against this test's own context.
     */
    @Before
    fun resetFileProviderRootCache() {
        androidx.core.content.FileProvider::class.java.declaredFields
            .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .filter { java.util.Map::class.java.isAssignableFrom(it.type) }
            .forEach { field ->
                field.isAccessible = true
                (field.get(null) as? MutableMap<*, *>)?.clear()
            }
    }

    private val photo = KindredMediaItem(
        id = 1,
        uri = Uri.parse("content://media/external/images/media/1"),
        type = KindredMediaType.IMAGE,
        displayName = "one.jpg"
    )

    private val video = KindredMediaItem(
        id = 2,
        uri = Uri.parse("content://media/external/video/media/2"),
        type = KindredMediaType.VIDEO,
        durationMs = 9_000,
        displayName = "two.mp4"
    )

    private class FakeMediaSource(
        private val items: List<KindredMediaItem>
    ) : DeviceMediaSource {

        val requestedAlbums = mutableListOf<String>()

        override suspend fun loadAlbums(): List<MediaAlbum> = listOf(
            MediaAlbum.recents.copy(count = items.size),
            MediaAlbum.photos.copy(count = items.count { !it.isVideo }),
            MediaAlbum.videos.copy(count = items.count { it.isVideo })
        )

        override suspend fun loadMedia(albumId: String, limit: Int, offset: Int): List<KindredMediaItem> {
            if (offset == 0) requestedAlbums += albumId
            val inAlbum = when (albumId) {
                MediaAlbum.VIDEOS -> items.filter { it.isVideo }
                MediaAlbum.PHOTOS -> items.filterNot { it.isVideo }
                else -> items
            }
            return inAlbum.drop(offset).take(limit)
        }

        override suspend fun readMedia(uri: Uri): KindredMediaItem? =
            items.firstOrNull { it.uri == uri }
    }

    private class FakeAccessChecker(private var granted: Boolean) : MediaAccessChecker {
        override fun requiredPermissions(): Array<String> = emptyArray()
        override fun hasFullAccess(): Boolean = granted
        override fun hasPartialAccess(): Boolean = false
        fun grant() {
            granted = true
        }
    }

    private fun setStoryPicker(
        source: FakeMediaSource = FakeMediaSource(listOf(photo, video)),
        checker: FakeAccessChecker = FakeAccessChecker(true),
        onSelected: (List<KindredMediaItem>) -> Unit = {}
    ) {
        rule.setContent {
            MaterialTheme {
                KindredMediaPicker(
                    mode = MediaPickerMode.STORY,
                    maxSelection = 1,
                    onDismiss = {},
                    onMediaSelected = onSelected,
                    mediaSource = source,
                    accessChecker = checker
                )
            }
        }
    }

    private fun awaitTag(tag: String, timeoutMs: Long = 5_000L) {
        rule.waitUntil(timeoutMs) {
            rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // --- Recent media --------------------------------------------------------------------------

    @Test
    fun storyPicker_showsRecentPhotosAndVideosImmediately() {
        setStoryPicker()

        awaitTag("media_picker_item_1")
        rule.onNodeWithTag("media_picker_item_1").assertIsDisplayed()
        rule.onNodeWithTag("media_picker_item_2").assertIsDisplayed()
        rule.onNodeWithTag("media_picker_duration_2", useUnmergedTree = true)
            .assertTextEquals("0:09")
        rule.onNodeWithTag("media_picker_album_name", useUnmergedTree = true)
            .assertTextEquals("Recents")
    }

    // --- Camera control ------------------------------------------------------------------------

    @Test
    fun storyCameraControl_launchesTheDeviceCameraForAPhoto() {
        setStoryPicker()
        awaitTag("media_picker_item_1")

        rule.onNodeWithTag("media_picker_camera_tile").performClick()
        rule.onNodeWithTag("media_picker_camera_photo").performClick()
        rule.waitForIdle()

        val started = shadowOf(rule.activity).nextStartedActivityForResult
        assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, started?.intent?.action)
    }

    @Test
    fun storyCameraControl_launchesTheDeviceCameraForAVideo() {
        setStoryPicker()
        awaitTag("media_picker_item_1")

        rule.onNodeWithTag("media_picker_camera_tile").performClick()
        rule.onNodeWithTag("media_picker_camera_video").performClick()
        rule.waitForIdle()

        val started = shadowOf(rule.activity).nextStartedActivityForResult
        assertEquals(MediaStore.ACTION_VIDEO_CAPTURE, started?.intent?.action)
    }

    // --- Selection routing into the existing Story flow ----------------------------------------

    @Test
    fun storyPhotoSelection_opensTheStoryEditor() {
        var delivered: List<KindredMediaItem> = emptyList()
        setStoryPicker(onSelected = { delivered = it })
        awaitTag("media_picker_item_1")

        rule.onNodeWithTag("media_picker_item_1").performClick()

        assertEquals(listOf(photo.id), delivered.map { it.id })
        assertEquals(StoryMediaDestination.EDITOR, StoryMediaHandoff.destinationFor(delivered.first()))
    }

    @Test
    fun storyVideoSelection_opensTheExistingVideoPreview() {
        var delivered: List<KindredMediaItem> = emptyList()
        setStoryPicker(onSelected = { delivered = it })
        awaitTag("media_picker_item_2")

        rule.onNodeWithTag("media_picker_item_2").performClick()

        assertEquals(listOf(video.id), delivered.map { it.id })
        assertEquals(
            StoryMediaDestination.VIDEO_PREVIEW,
            StoryMediaHandoff.destinationFor(delivered.first())
        )
    }

    // --- Albums --------------------------------------------------------------------------------

    @Test
    fun storyAlbumSelection_switchesAlbumAndReloads() {
        val source = FakeMediaSource(listOf(photo, video))
        setStoryPicker(source = source)
        awaitTag("media_picker_item_1")

        rule.onNodeWithTag("media_picker_album_selector").performClick()
        rule.onNodeWithTag("media_picker_album_${MediaAlbum.VIDEOS}").performClick()

        rule.waitUntil(5_000) { source.requestedAlbums.contains(MediaAlbum.VIDEOS) }
        rule.onNodeWithTag("media_picker_album_name", useUnmergedTree = true)
            .assertTextEquals("Videos")
    }

    // --- Permissions ---------------------------------------------------------------------------

    @Test
    fun storyPermissionDenial_isHandledAndRetryable() {
        val checker = FakeAccessChecker(granted = false)
        setStoryPicker(checker = checker)

        rule.onNodeWithTag("media_picker_permission_title").assertIsDisplayed()
        assertEquals(
            0,
            rule.onAllNodesWithTag("media_picker_grid").fetchSemanticsNodes().size
        )

        // The user grants access (in the system dialog or in Settings) and retries.
        checker.grant()
        rule.onNodeWithTag("media_picker_permission_retry").performClick()

        awaitTag("media_picker_item_1")
        rule.onNodeWithTag("media_picker_item_1").assertIsDisplayed()
    }

    // --- Upload hand-off -----------------------------------------------------------------------

    @Test
    fun storySelection_reachesTheUploadFlowUnchanged() {
        // A Story carries exactly one item: a multi-item delivery must not reach the uploader.
        assertEquals(listOf(photo), StoryMediaHandoff.toStudio(listOf(photo, video)))
        assertTrue(StoryMediaHandoff.toStudio(emptyList()).isEmpty())

        var delivered: List<KindredMediaItem> = emptyList()
        setStoryPicker(onSelected = { delivered = it })
        awaitTag("media_picker_item_1")

        rule.onNodeWithTag("media_picker_item_1").performClick()

        val handedToStudio = StoryMediaHandoff.toStudio(delivered)
        assertEquals(1, handedToStudio.size)
        assertEquals(photo.uri, handedToStudio.first().uri)
    }
}
