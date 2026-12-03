package com.example.data

import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import com.example.model.KindredMediaItem
import com.example.model.KindredMediaType
import com.example.model.MediaAlbum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression tests for "No photos or videos – Try another album" on Samsung devices:
 * images and videos must be queried separately on every external volume, pending/trashed rows
 * excluded, and albums derived from what the queries actually returned.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaStoreQueryAndAlbumTest {

    private val imagesUri: Uri = MediaStore.Images.Media.getContentUri("external_primary")
    private val videosUri: Uri = MediaStore.Video.Media.getContentUri("external_primary")

    private fun cursor(columns: Array<String>, rows: List<Array<Any?>>): MatrixCursor =
        MatrixCursor(columns).apply { rows.forEach { addRow(it) } }

    private fun imageRow(
        id: Long,
        dateAdded: Long,
        name: String = "IMG_$id.jpg",
        bucketId: Long = 42L,
        bucketName: String = "Camera",
        relativePath: String = "DCIM/Camera/"
    ): Array<Any?> = arrayOf(
        id,
        dateAdded,
        name,
        1_200_000L,
        1080,
        1440,
        "image/jpeg",
        bucketId,
        bucketName,
        relativePath,
        dateAdded,
        null
    )

    private fun videoRow(
        id: Long,
        dateAdded: Long,
        name: String = "VID_$id.mp4",
        duration: Long = 9_000L
    ): Array<Any?> = arrayOf(
        id,
        dateAdded,
        name,
        8_400_000L,
        720,
        1280,
        "video/mp4",
        77L,
        "Videos",
        "DCIM/Camera/",
        dateAdded,
        duration
    )

    private val fullColumns = arrayOf(
        MediaStoreQueryPlanner.COLUMN_ID,
        MediaStoreQueryPlanner.COLUMN_DATE_ADDED,
        MediaStoreQueryPlanner.COLUMN_DISPLAY_NAME,
        MediaStoreQueryPlanner.COLUMN_SIZE,
        MediaStoreQueryPlanner.COLUMN_WIDTH,
        MediaStoreQueryPlanner.COLUMN_HEIGHT,
        MediaStoreQueryPlanner.COLUMN_MIME_TYPE,
        MediaStoreQueryPlanner.COLUMN_BUCKET_ID,
        MediaStoreQueryPlanner.COLUMN_BUCKET_NAME,
        MediaStoreQueryPlanner.COLUMN_RELATIVE_PATH,
        MediaStoreQueryPlanner.COLUMN_DATE_TAKEN,
        MediaStoreQueryPlanner.COLUMN_DURATION
    )

    // --- Query planning ------------------------------------------------------------------------

    @Test
    fun queriesImagesAndVideosSeparatelyOnEveryExternalVolume() {
        val specs = MediaStoreQueryPlanner.specs(
            albumsToLoad = listOf(MediaAlbum.RECENTS),
            sdkInt = 35,
            volumes = listOf("external_primary", "1234-5678")
        )

        assertEquals(4, specs.size)
        assertEquals(2, specs.count { it.kind == MediaQueryKind.IMAGE })
        assertEquals(2, specs.count { it.kind == MediaQueryKind.VIDEO })
        assertEquals(
            setOf("external_primary", "1234-5678"),
            specs.map { it.volume }.toSet()
        )
        // The image spec must target the images table, never the generic files table.
        val imageSpec = specs.first { it.kind == MediaQueryKind.IMAGE }
        assertTrue(imageSpec.collectionUri.toString().contains("/images/media"))
        assertFalse(imageSpec.collectionUri.toString().contains("/file"))
        val videoSpec = specs.first { it.kind == MediaQueryKind.VIDEO }
        assertTrue(videoSpec.collectionUri.toString().contains("/video/media"))
        assertTrue(videoSpec.projection.contains(MediaStoreQueryPlanner.COLUMN_DURATION))
        assertFalse(imageSpec.projection.contains(MediaStoreQueryPlanner.COLUMN_DURATION))
    }

    @Test
    fun queriesExcludePendingAndTrashedRowsNewestFirst() {
        val spec = MediaStoreQueryPlanner.specs(
            albumsToLoad = listOf(MediaAlbum.RECENTS),
            sdkInt = 35,
            volumes = listOf("external_primary")
        ).first()

        assertTrue(spec.selection.contains("is_pending = 0"))
        assertTrue(spec.selection.contains("is_trashed = 0"))
        assertTrue(spec.selection.contains("mime_type LIKE 'image/%'"))
        assertEquals("date_added DESC, _id DESC", spec.sortOrder)
        assertNull(spec.selectionArgs)
    }

    @Test
    fun legacyDevicesDoNotQueryColumnsThatDoNotExist() {
        val spec = MediaStoreQueryPlanner.specs(
            albumsToLoad = listOf(MediaAlbum.RECENTS),
            sdkInt = 28,
            volumes = listOf("external")
        ).first()

        assertFalse(spec.selection.contains("is_pending"))
        assertFalse(spec.selection.contains("is_trashed"))
        assertFalse(spec.projection.contains("relative_path"))
        assertFalse(spec.projection.contains("date_taken"))
        assertTrue(spec.collectionUri.toString().contains("content://media/external/images/media"))
    }

    @Test
    fun videosAlbumOnlyQueriesVideosAndPhotosAlbumOnlyQueriesImages() {
        assertEquals(listOf(MediaQueryKind.VIDEO), MediaStoreQueryPlanner.mediaKindsFor(MediaAlbum.VIDEOS))
        assertEquals(listOf(MediaQueryKind.IMAGE), MediaStoreQueryPlanner.mediaKindsFor(MediaAlbum.PHOTOS))
        assertEquals(
            listOf(MediaQueryKind.IMAGE, MediaQueryKind.VIDEO),
            MediaStoreQueryPlanner.mediaKindsFor(MediaAlbum.RECENTS)
        )
    }

    @Test
    fun legacyDevicesUseGenericExternalVolumeWithoutCallingApi29() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()

        assertEquals(listOf("external"), MediaStoreQueryPlanner.volumes(context, sdkInt = 28))
    }

    @Test
    fun modernDevicesAlwaysReturnAtLeastThePrimaryVolume() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()

        val volumes = MediaStoreQueryPlanner.volumes(context, sdkInt = 35)

        assertTrue(volumes.isNotEmpty())
        assertTrue(volumes.none { it.isBlank() })
    }

    @Test
    fun columnDisplayNameResolvesToSdkConstant() {
        assertEquals(MediaStore.MediaColumns.DISPLAY_NAME, MediaStoreQueryPlanner.COLUMN_DISPLAY_NAME)
        assertEquals("_display_name", MediaStoreQueryPlanner.COLUMN_DISPLAY_NAME)
    }

    @Test
    fun projectionsContainValidSdkColumns() {
        val imageProjection = MediaStoreQueryPlanner.projection(MediaQueryKind.IMAGE, 35)
        val videoProjection = MediaStoreQueryPlanner.projection(MediaQueryKind.VIDEO, 35)

        assertTrue(imageProjection.contains(MediaStore.MediaColumns.DISPLAY_NAME))
        assertTrue(videoProjection.contains(MediaStore.MediaColumns.DISPLAY_NAME))
        assertTrue(imageProjection.contains(MediaStore.MediaColumns._ID))
        assertTrue(videoProjection.contains(MediaStore.MediaColumns._ID))
        assertFalse(imageProjection.contains("display_name"))
        assertFalse(videoProjection.contains("display_name"))
    }

    // --- Cursor parsing ------------------------------------------------------------------------

    @Test
    fun parsesImageRowsWithMetadataAndBucket() {
        val items = MediaCursorReader.read(
            cursor(fullColumns, listOf(imageRow(11L, 1_700_000_000L))),
            MediaQueryKind.IMAGE,
            imagesUri
        )

        assertEquals(1, items.size)
        val item = items.first()
        assertEquals(11L, item.id)
        assertEquals(KindredMediaType.IMAGE, item.type)
        assertEquals("IMG_11.jpg", item.displayName)
        assertEquals(1_700_000_000L, item.dateAddedSeconds)
        assertEquals(42L, item.bucketId)
        assertEquals("Camera", item.bucketName)
        assertEquals("DCIM/Camera/", item.relativePath)
        assertNull(item.durationMs)
        assertTrue(item.uri.toString().startsWith(imagesUri.toString()))
    }

    @Test
    fun parsesVideoRowsWithDuration() {
        val items = MediaCursorReader.read(
            cursor(fullColumns, listOf(videoRow(21L, 1_700_000_500L))),
            MediaQueryKind.VIDEO,
            videosUri
        )

        assertEquals(1, items.size)
        val item = items.first()
        assertEquals(KindredMediaType.VIDEO, item.type)
        assertEquals(9_000L, item.durationMs)
        assertEquals("0:09", item.formattedDuration)
        assertTrue(item.uri.toString().startsWith(videosUri.toString()))
    }

    @Test
    fun toleratesProvidersThatOmitOptionalColumns() {
        val items = MediaCursorReader.read(
            cursor(
                arrayOf(MediaStoreQueryPlanner.COLUMN_ID, MediaStoreQueryPlanner.COLUMN_DATE_ADDED),
                listOf(arrayOf<Any?>(31L, 500L))
            ),
            MediaQueryKind.IMAGE,
            imagesUri
        )

        assertEquals(1, items.size)
        assertEquals(31L, items.first().id)
        assertEquals(500L, items.first().dateAddedSeconds)
        assertNull(items.first().displayName)
        assertNull(items.first().bucketId)
    }

    @Test
    fun mergesVolumesNewestFirstAndDropsDuplicates() {
        val primary = MediaCursorReader.read(
            cursor(fullColumns, listOf(imageRow(1L, 100L), imageRow(2L, 300L))),
            MediaQueryKind.IMAGE,
            imagesUri
        )
        val sdCardItems = MediaCursorReader.read(
            cursor(fullColumns, listOf(imageRow(2L, 300L), imageRow(3L, 200L))),
            MediaQueryKind.IMAGE,
            imagesUri
        )

        val merged = MediaCursorReader.mergeNewestFirst(listOf(primary, sdCardItems))
        assertEquals(listOf(2L, 3L, 1L), merged.map { it.id })
    }

    @Test
    fun emptyCursorProducesEmptyListInsteadOfCrashing() {
        val items = MediaCursorReader.read(cursor(fullColumns, emptyList()), MediaQueryKind.VIDEO, videosUri)
        assertTrue(items.isEmpty())
    }

    // --- Album derivation ----------------------------------------------------------------------

    private fun item(
        id: Long,
        dateAdded: Long,
        video: Boolean = false,
        bucketId: Long? = 10L,
        bucketName: String = "Camera",
        relativePath: String = "DCIM/Camera/"
    ) = KindredMediaItem(
        id = id,
        uri = Uri.parse("content://media/external/${if (video) "video" else "images"}/media/$id"),
        type = if (video) KindredMediaType.VIDEO else KindredMediaType.IMAGE,
        durationMs = if (video) 4_000L else null,
        dateAddedSeconds = dateAdded,
        bucketId = bucketId,
        bucketName = bucketName,
        relativePath = relativePath
    )

    @Test
    fun emptyGalleryHasNoAlbums() {
        assertTrue(DeviceMediaAlbums.build(emptyList()).isEmpty())
    }

    @Test
    fun albumsAreBuiltFromRealMediaIncludingPhotosAndVideos() {
        val items = listOf(
            item(1, 300),
            item(2, 200),
            item(3, 100, video = true, bucketName = "Videos", relativePath = "DCIM/Video/")
        )

        val albums = DeviceMediaAlbums.build(items)
        assertEquals(MediaAlbum.RECENTS, albums.first().id)
        assertEquals(3, albums.first().count)
        assertEquals(2, albums.first { it.id == MediaAlbum.PHOTOS }.count)
        assertEquals(1, albums.first { it.id == MediaAlbum.VIDEOS }.count)
        assertEquals(2, albums.first { it.id == MediaAlbum.CAMERA }.count)
    }

    @Test
    fun videosFilterShowsOnlyVideosAndPhotosFilterOnlyPhotos() {
        val items = listOf(
            item(1, 300),
            item(2, 200, video = true),
            item(3, 100)
        )

        assertEquals(listOf(2L), DeviceMediaAlbums.filter(items, MediaAlbum.VIDEOS).map { it.id })
        assertEquals(listOf(1L, 3L), DeviceMediaAlbums.filter(items, MediaAlbum.PHOTOS).map { it.id })
        assertEquals(listOf(1L, 2L, 3L), DeviceMediaAlbums.filter(items, MediaAlbum.RECENTS).map { it.id })
    }

    @Test
    fun screenshotAndDownloadAlbumsAreDetectedFromPaths() {
        val items = listOf(
            item(1, 100, bucketName = "Screenshots", relativePath = "DCIM/Screenshots/"),
            item(2, 90, bucketName = "Download", relativePath = "Download/"),
            item(3, 80, bucketId = 99L, bucketName = "Holiday", relativePath = "Pictures/Holiday/")
        )

        val albums = DeviceMediaAlbums.build(items)
        assertEquals(1, albums.first { it.id == MediaAlbum.SCREENSHOTS }.count)
        assertEquals(1, albums.first { it.id == MediaAlbum.DOWNLOADS }.count)
        val bucket = albums.first { it.id == MediaAlbum.forBucket(99L, "Holiday", 1).id }
        assertEquals("Holiday", bucket.name)
        assertEquals(
            listOf(3L),
            DeviceMediaAlbums.filter(items, bucket.id).map { it.id }
        )
    }
}
