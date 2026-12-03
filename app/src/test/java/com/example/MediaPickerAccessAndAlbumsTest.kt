package com.example

import android.Manifest
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.AndroidMediaAccessChecker
import com.example.data.DeviceMediaAlbums
import com.example.data.DeviceMediaSource
import com.example.data.MediaAccessChecker
import com.example.data.MediaAccessState
import com.example.data.MediaQueryException
import com.example.model.KindredMediaItem
import com.example.model.KindredMediaType
import com.example.model.MediaAlbum
import com.example.model.MediaPickerMode
import com.example.ui.components.KindredMediaPicker
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class MediaPickerAccessAndAlbumsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun photo(id: Long, bucket: String = "Camera") = KindredMediaItem(
        id = id,
        uri = Uri.parse("content://media/external/images/media/$id"),
        type = KindredMediaType.IMAGE,
        displayName = "IMG_$id.jpg",
        dateAddedSeconds = 1_000L + id,
        bucketId = id,
        bucketName = bucket,
        relativePath = "DCIM/Camera/"
    )

    private fun video(id: Long) = KindredMediaItem(
        id = id,
        uri = Uri.parse("content://media/external/video/media/$id"),
        type = KindredMediaType.VIDEO,
        durationMs = 9_000L,
        displayName = "VID_$id.mp4",
        dateAddedSeconds = 500L + id,
        bucketId = 900L,
        bucketName = "Videos",
        relativePath = "DCIM/Video/"
    )

    private class FakeSource(
        var items: List<KindredMediaItem> = emptyList(),
        var failure: Exception? = null,
        var gate: CompletableDeferred<Unit>? = null
    ) : DeviceMediaSource {
        var refreshCalls = 0
        val requestedAlbums = mutableListOf<String>()
        var persistedUris = 0

        override suspend fun loadAlbums(): List<MediaAlbum> {
            gate?.await()
            failure?.let { throw it }
            return DeviceMediaAlbums.build(items)
        }

        override suspend fun loadMedia(albumId: String, limit: Int, offset: Int): List<KindredMediaItem> {
            failure?.let { throw it }
            requestedAlbums += albumId
            return DeviceMediaAlbums.filter(items, albumId).drop(offset).take(limit)
        }

        override suspend fun readMedia(uri: Uri): KindredMediaItem? =
            items.firstOrNull { it.uri == uri }

        override suspend fun refresh() {
            refreshCalls++
        }

        override fun persistSelectionAccess(uri: Uri) {
            persistedUris++
        }
    }

    private class FakeChecker(
        var full: Boolean = true,
        var partial: Boolean = false
    ) : MediaAccessChecker {
        override fun requiredPermissions(): Array<String> = arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        override fun hasFullAccess(): Boolean = full
        override fun hasPartialAccess(): Boolean = partial
        override fun hasImageAccess(): Boolean = full || partial
        override fun hasVideoAccess(): Boolean = full || partial
    }

    private fun setPicker(
        source: FakeSource,
        checker: FakeChecker,
        onSelected: (List<KindredMediaItem>) -> Unit = {}
    ) {
        rule.setContent {
            MaterialTheme {
                KindredMediaPicker(
                    mode = MediaPickerMode.POST,
                    maxSelection = 6,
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

    // --- Permission models ---------------------------------------------------------------------

    @Test
    fun android14AccessMatrixDistinguishesFullPartialAndDenied() {
        assertEquals(
            MediaAccessState.FULL,
            AndroidMediaAccessChecker.resolveAccessState(
                hasImages = true, hasVideos = true, hasUserSelected = false, hasFull = true
            )
        )
        // Android 14 "Select photos": granular grants are denied, only the selected-set grant is set.
        assertEquals(
            MediaAccessState.PARTIAL,
            AndroidMediaAccessChecker.resolveAccessState(
                hasImages = false, hasVideos = false, hasUserSelected = true, hasFull = false
            )
        )
        // A device/user that only allowed images is still partial, not full access.
        assertEquals(
            MediaAccessState.PARTIAL,
            AndroidMediaAccessChecker.resolveAccessState(
                hasImages = true, hasVideos = false, hasUserSelected = false, hasFull = false
            )
        )
        assertEquals(
            MediaAccessState.DENIED,
            AndroidMediaAccessChecker.resolveAccessState(
                hasImages = false, hasVideos = false, hasUserSelected = false, hasFull = false
            )
        )
    }

    // --- Permission UI -------------------------------------------------------------------------

    @Test
    fun deniedPermission_showsExplanationAndBothFallbacks() {
        setPicker(FakeSource(listOf(photo(1))), FakeChecker(full = false))

        rule.onNodeWithTag("media_picker_permission_title").assertIsDisplayed()
        rule.onNodeWithTag("media_picker_grant_access").assertIsDisplayed()
        rule.onNodeWithTag("media_picker_open_settings").assertIsDisplayed()
        rule.onNodeWithTag("media_picker_system_picker").assertIsDisplayed()
        rule.onNodeWithTag("media_picker_permission_retry").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTag("media_picker_grid").fetchSemanticsNodes().size)
    }

    @Test
    fun permissionGrantedInSettings_isPickedUpByRetry() {
        val checker = FakeChecker(full = false)
        val source = FakeSource(listOf(photo(1), photo(2)))
        setPicker(source, checker)

        rule.onNodeWithTag("media_picker_permission_title").assertIsDisplayed()

        // Simulates the user granting access in Android settings and coming back.
        checker.full = true
        rule.onNodeWithTag("media_picker_permission_retry").performClick()

        awaitTag("media_picker_item_1")
        rule.onNodeWithTag("media_picker_item_1").assertIsDisplayed()
        assertTrue(source.requestedAlbums.contains(MediaAlbum.RECENTS))
    }

    @Test
    fun android14PartialAccess_showsBannerAndStillListsSelectedMedia() {
        setPicker(
            FakeSource(listOf(photo(1))),
            FakeChecker(full = false, partial = true)
        )

        awaitTag("media_picker_item_1")
        rule.onNodeWithTag("media_picker_partial_access", useUnmergedTree = true).assertIsDisplayed()
        rule.onAllNodesWithTag("media_picker_partial_allow_full").fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty())
        }
    }

    // --- Loading / empty / failure -------------------------------------------------------------

    @Test
    fun loadingState_neverShowsTheEmptyAlbumMessage() {
        val gate = CompletableDeferred<Unit>()
        val source = FakeSource(items = listOf(photo(1)), gate = gate)
        setPicker(source, FakeChecker())

        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag("media_picker_loading").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, rule.onAllNodesWithTag("media_picker_empty_state").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("No photos or videos").fetchSemanticsNodes().size)

        gate.complete(Unit)
        awaitTag("media_picker_item_1")
    }

    @Test
    fun emptyAlbum_showsRefreshAndSystemPickerActions() {
        setPicker(FakeSource(emptyList()), FakeChecker())

        awaitTag("media_picker_empty_state")
        rule.onNodeWithText("No photos or videos").assertIsDisplayed()
        rule.onNodeWithTag("media_picker_retry").assertIsDisplayed()
        rule.onNodeWithTag("media_picker_empty_system_picker").assertIsDisplayed()
        rule.onNodeWithTag("media_picker_camera_tile").assertIsDisplayed()
    }

    @Test
    fun failedMediaQuery_offersRetryInsteadOfSilentEmptyGallery() {
        setPicker(FakeSource(failure = MediaQueryException("boom")), FakeChecker())

        awaitTag("media_picker_failure_retry")
        rule.onNodeWithText("boom").assertIsDisplayed()
        rule.onNodeWithText("Try again").assertIsDisplayed()
    }

    // --- Albums / thumbnails -------------------------------------------------------------------

    @Test
    fun albumSwitching_loadsOnlyVideosForTheVideosAlbum() {
        val source = FakeSource(listOf(photo(1), photo(2), video(3)))
        setPicker(source, FakeChecker())
        awaitTag("media_picker_item_1")

        rule.onNodeWithTag("media_picker_album_selector").performClick()
        rule.onNodeWithTag("media_picker_album_videos").performClick()

        rule.waitUntil(5_000) { source.requestedAlbums.contains(MediaAlbum.VIDEOS) }
        rule.onNodeWithTag("media_picker_album_name", useUnmergedTree = true)
            .assertTextEquals("Videos")
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag("media_picker_thumbnail_container_3", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            0,
            rule.onAllNodesWithTag("media_picker_thumbnail_container_1", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )
    }

    @Test
    fun photosAndVideosBothRenderClickableThumbnailSlots() {
        setPicker(FakeSource(listOf(photo(1), video(2))), FakeChecker())
        awaitTag("media_picker_item_1")

        rule.onNodeWithTag("media_picker_thumbnail_container_1", useUnmergedTree = true)
            .assertExists()
        rule.onNodeWithTag("media_picker_thumbnail_container_2", useUnmergedTree = true)
            .assertExists()
        rule.onNodeWithTag("media_picker_duration_2", useUnmergedTree = true).assertTextEquals("0:09")
    }

    @Test
    fun refreshButton_requeriesMediaStore() {
        val source = FakeSource(listOf(photo(1)))
        setPicker(source, FakeChecker())
        awaitTag("media_picker_item_1")

        rule.onNodeWithTag("media_picker_refresh").performClick()
        rule.waitUntil(5_000) { source.refreshCalls > 0 }
        assertTrue(source.refreshCalls > 0)
    }
}
