package com.example

import android.net.Uri
import com.example.model.KindredMediaItem
import com.example.model.KindredMediaType
import com.example.model.MediaAlbum
import com.example.model.MediaSelectionRejection
import com.example.model.MediaSelectionState
import com.example.model.PostMediaRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaPickerSelectionTest {

    private fun photo(id: Long) = KindredMediaItem(
        id = id,
        uri = Uri.parse("content://media/external/images/media/$id"),
        type = KindredMediaType.IMAGE,
        width = 1080,
        height = 1350,
        displayName = "IMG_$id.jpg",
        sizeBytes = 220_000L
    )

    private fun video(id: Long, durationMs: Long) = KindredMediaItem(
        id = id,
        uri = Uri.parse("content://media/external/video/media/$id"),
        type = KindredMediaType.VIDEO,
        durationMs = durationMs,
        width = 720,
        height = 1280,
        displayName = "VID_$id.mp4",
        sizeBytes = 3_400_000L
    )

    @Test
    fun storyDefault_singleSelectionDeliversOneItem() {
        val state = MediaSelectionState(maxSelection = 1)
        val result = state.toggle(photo(1))
        assertFalse(result.limitReached)
        assertEquals(1, result.state.count)
        assertEquals(1, result.state.orderOf(1))
        assertTrue(result.state.canProceed)
    }

    @Test
    fun selectionOrder_isPreservedForTheEditor() {
        var state = MediaSelectionState(maxSelection = 5).withSelectionMode(true)
        state = state.toggle(video(2, 9_000)).state
        state = state.toggle(photo(1)).state
        state = state.toggle(photo(7)).state

        assertEquals(listOf(2L, 1L, 7L), state.selected.map { it.id })
        assertEquals(1, state.orderOf(2))
        assertEquals(2, state.orderOf(1))
        assertEquals(3, state.orderOf(7))
    }

    @Test
    fun tappingTheSameItemAgainDeselectsIt() {
        var state = MediaSelectionState(maxSelection = 3)
        state = state.toggle(photo(1)).state
        assertEquals(1, state.count)
        state = state.toggle(photo(1)).state
        assertEquals(0, state.count)
    }

    @Test
    fun duplicateIdsCannotOccupyTwoSlots() {
        var state = MediaSelectionState(maxSelection = 3)
        state = state.toggle(photo(1)).state
        state = state.toggle(
            photo(1).copy(id = 99, uri = Uri.parse("content://media/external/images/media/1"))
        ).state
        assertEquals(listOf(1L), state.selected.map { it.id })
    }

    @Test
    fun sameUriWithDifferentId_isStillTreatedAsDuplicate() {
        val item = photo(4)
        val duplicate = item.copy(id = 99)
        var state = MediaSelectionState(maxSelection = 3)
        state = state.toggle(item).state
        state = state.toggle(duplicate).state
        assertEquals(1, state.count)
    }

    @Test
    fun deselection_removesTheItemAndRenumbers() {
        var state = MediaSelectionState(maxSelection = 4)
        state = state.toggle(photo(1)).state
        state = state.toggle(photo(2)).state
        state = state.toggle(photo(3)).state

        state = state.toggle(photo(2)).state
        assertEquals(listOf(1L, 3L), state.selected.map { it.id })
        assertNull(state.orderOf(2))
        assertEquals(2, state.orderOf(3))
    }

    @Test
    fun maximumSelection_isEnforcedWithHelpfulMessageState() {
        var state = MediaSelectionState(maxSelection = 2)
        state = state.toggle(photo(1)).state
        state = state.toggle(photo(2)).state
        assertTrue(state.atLimit)

        val blocked = state.toggle(photo(3))
        assertTrue(blocked.limitReached)
        assertEquals(2, blocked.state.count)
        assertEquals(listOf(1L, 2L), blocked.state.selected.map { it.id })
    }

    @Test
    fun singleItemLimit_replacesInsteadOfBlocking() {
        var state = MediaSelectionState(maxSelection = 1)
        state = state.toggle(photo(1)).state
        val replaced = state.toggle(video(2, 4_000))
        assertFalse(replaced.limitReached)
        assertEquals(listOf(2L), replaced.state.selected.map { it.id })
    }

    @Test
    fun postMediaRules_blockMixedPhotoAndVideoSelections() {
        var state = MediaSelectionState(maxSelection = 6).withMediaRules(allowMixedMedia = false, maxVideos = 1)
        state = state.toggle(photo(1)).state

        val videoRejected = state.toggle(video(2, 9_000))
        assertEquals(MediaSelectionRejection.MIXED_MEDIA, videoRejected.rejection)
        assertEquals(listOf(1L), videoRejected.state.selected.map { it.id })

        var videoFirst = MediaSelectionState(maxSelection = 6).withMediaRules(allowMixedMedia = false, maxVideos = 1)
        videoFirst = videoFirst.toggle(video(2, 9_000)).state
        val photoRejected = videoFirst.toggle(photo(1))
        assertEquals(MediaSelectionRejection.MIXED_MEDIA, photoRejected.rejection)
        assertEquals(listOf(2L), photoRejected.state.selected.map { it.id })
    }

    @Test
    fun postMediaRules_allowManyPhotosInOrder() {
        var state = MediaSelectionState(maxSelection = 6).withMediaRules(allowMixedMedia = false, maxVideos = 1)
        listOf(photo(3), photo(1), photo(2)).forEach { state = state.toggle(it).state }
        assertEquals(listOf(3L, 1L, 2L), state.selected.map { it.id })
        assertEquals(1, state.orderOf(3L)!!)
        assertEquals(3, state.orderOf(2L)!!)
    }

    @Test
    fun postMediaRules_allowExactlyOneVideo() {
        var state = MediaSelectionState(maxSelection = 6).withMediaRules(allowMixedMedia = false, maxVideos = 1)
        state = state.toggle(video(5, 12_000)).state
        val second = state.toggle(video(6, 6_000))
        assertEquals(MediaSelectionRejection.SINGLE_VIDEO, second.rejection)
        assertEquals(listOf(5L), second.state.selected.map { it.id })
    }

    @Test
    fun postMediaRules_detectMixedListsBeforeHandOff() {
        assertTrue(PostMediaRules.isMixed(listOf(photo(1), video(2, 1_000))))
        assertFalse(PostMediaRules.isMixed(listOf(photo(1), photo(2))))
        assertFalse(PostMediaRules.isMixed(listOf(video(2, 1_000))))
        assertFalse(PostMediaRules.isMixed(emptyList()))
    }

    @Test
    fun preparationFailureMessage_isActionableAndNamesTheMedia() {
        assertNull(PostMediaRules.preparationFailureMessage(emptyList()))
        val single = PostMediaRules.preparationFailureMessage(listOf(photo(1)))!!
        assertTrue(single.contains("IMG_1.jpg"))
        assertTrue(single.contains("Try again", ignoreCase = true))
        val multiple = PostMediaRules.preparationFailureMessage(listOf(photo(1), photo(2)))!!
        assertTrue(multiple.contains("2 photos"))
        assertTrue(multiple.contains("Try again", ignoreCase = true))
    }

    @Test
    fun imagesExposeNoDuration_videosFormatAsMinutesAndSeconds() {
        val image = photo(1)
        assertNull(image.durationMs)
        assertNull(image.formattedDuration)

        assertEquals("0:09", KindredMediaItem.formatDuration(9_000))
        assertEquals("1:01", video(2, 61_000).formattedDuration)
        assertEquals("0:00", KindredMediaItem.formatDuration(0))
        assertEquals("2:05", KindredMediaItem.formatDuration(125_400))
    }

    @Test
    fun mediaMetadata_isCarriedOnTheModel() {
        val item = video(8, 12_000)
        assertEquals(KindredMediaType.VIDEO, item.type)
        assertTrue(item.isVideo)
        assertEquals(720, item.width)
        assertEquals(1280, item.height)
        assertEquals("VID_8.mp4", item.displayName)
        assertEquals(3_400_000L, item.sizeBytes)
    }

    @Test
    fun albumIds_mapToBucketFiltersWithoutCollisions() {
        val bucket = MediaAlbum.forBucket(42L, "Camera Roll", 7)
        assertEquals("bucket:42", bucket.id)
        assertEquals("Camera Roll", bucket.name)
        assertEquals(7, bucket.count)
        assertEquals(42L, MediaAlbum.bucketIdOf(bucket.id))
        assertNull(MediaAlbum.bucketIdOf(MediaAlbum.RECENTS))
        assertNull(MediaAlbum.bucketIdOf("bucket:not-a-number"))
        assertEquals("Recents", MediaAlbum.recents.name)
    }
}
