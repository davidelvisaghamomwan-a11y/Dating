package com.example.data

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.example.model.KindredMediaItem
import com.example.model.KindredMediaType
import com.example.model.MediaAlbum
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Read-only access to device photos and videos for [com.example.ui.components.KindredMediaPicker].
 *
 * Implementations only read metadata and thumbnails — never full-resolution media — and never
 * upload or transform files.
 */
interface DeviceMediaSource {
    suspend fun loadAlbums(): List<MediaAlbum>
    suspend fun loadMedia(albumId: String, limit: Int, offset: Int): List<KindredMediaItem>
    suspend fun readMedia(uri: Uri): KindredMediaItem?
}

/** Runtime media permissions required to browse the gallery on this OS version. */
interface MediaAccessChecker {
    fun requiredPermissions(): Array<String>
    fun hasFullAccess(): Boolean
    fun hasPartialAccess(): Boolean
    fun canReadMedia(): Boolean = hasFullAccess() || hasPartialAccess()
}

class AndroidMediaAccessChecker(private val context: Context) : MediaAccessChecker {

    override fun requiredPermissions(): Array<String> = companionPermissions()

    override fun hasFullAccess(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return granted(Manifest.permission.READ_MEDIA_IMAGES) &&
                granted(Manifest.permission.READ_MEDIA_VIDEO)
        }
        return granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    override fun hasPartialAccess(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        }
        return false
    }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    companion object {
        /** Android 13+ granular media permissions; legacy storage permission below that. */
        fun companionPermissions(): Array<String> = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}

/**
 * MediaStore-backed source. Queries metadata only (no bitmaps) and reads album-scoped pages so a
 * large gallery never loads full libraries into memory.
 */
class MediaStoreDeviceMediaSource(private val context: Context) : DeviceMediaSource {

    private val resolver: ContentResolver get() = context.contentResolver

    override suspend fun loadAlbums(): List<MediaAlbum> = withContext(Dispatchers.IO) {
        val projection = buildList {
            add(MediaStore.Images.ImageColumns.BUCKET_ID)
            add(MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME)
            add(MediaStore.Files.FileColumns.MEDIA_TYPE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Files.FileColumns.RELATIVE_PATH)
            }
        }.toTypedArray()

        val counts = linkedMapOf<Long, Pair<String, Int>>()
        var cameraCount = 0
        var videoCount = 0
        var screenshotCount = 0
        var downloadsCount = 0
        var total = 0
        var scanned = 0

        runCatching {
            resolver.query(
                collectionUri(),
                projection,
                typeClause(),
                null,
                "${MediaStore.Files.FileColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                val bucketIdIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.ImageColumns.BUCKET_ID)
                val bucketNameIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME)
                val mediaTypeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val relativeIndex = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext() && scanned < MAX_ALBUM_SCAN_ROWS) {
                    scanned++
                    val bucketId = cursor.getLong(bucketIdIndex)
                    val bucketName = cursor.getString(bucketNameIndex).orEmpty()
                    val mediaType = cursor.getInt(mediaTypeIndex)
                    val relative = if (relativeIndex >= 0) cursor.getString(relativeIndex).orEmpty() else ""
                    total++
                    if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) videoCount++
                    if (isCameraPath(relative, bucketName)) cameraCount++
                    if (isScreenshotPath(relative, bucketName)) screenshotCount++
                    if (isDownloadsPath(relative, bucketName)) downloadsCount++
                    val existing = counts[bucketId]
                    counts[bucketId] = if (existing == null) {
                        bucketName to 1
                    } else {
                        existing.first to existing.second + 1
                    }
                }
            }
        }

        val albums = mutableListOf<MediaAlbum>()
        if (total > 0) albums += MediaAlbum.recents.copy(count = total)
        if (cameraCount > 0) albums += MediaAlbum.camera.copy(count = cameraCount)
        if (videoCount > 0) albums += MediaAlbum.videos.copy(count = videoCount)
        if (screenshotCount > 0) albums += MediaAlbum.screenshots.copy(count = screenshotCount)
        if (downloadsCount > 0) albums += MediaAlbum.downloads.copy(count = downloadsCount)
        counts.entries
            .sortedByDescending { it.value.second }
            .forEach { (bucketId, value) ->
                albums += MediaAlbum.forBucket(bucketId, value.first, value.second)
            }
        albums.distinctBy { it.id }
    }

    override suspend fun loadMedia(
        albumId: String,
        limit: Int,
        offset: Int
    ): List<KindredMediaItem> = withContext(Dispatchers.IO) {
        val safeLimit = limit.coerceIn(1, MAX_PAGE_SIZE)
        val safeOffset = offset.coerceAtLeast(0)
        val projection = mediaProjection()
        val args = albumSelectionArgs(albumId)
        val selection = albumSelection(albumId)
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_ADDED} DESC LIMIT $safeLimit OFFSET $safeOffset"
        val items = mutableListOf<KindredMediaItem>()

        runCatching {
            resolver.query(collectionUri(), projection, selection, args, sortOrder)?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val typeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val durationIndex = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Files.FileColumns.DURATION)
                } else -1
                val widthIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.WIDTH)
                val heightIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.HEIGHT)
                val nameIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIndex)
                    val isVideo = cursor.getInt(typeIndex) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                    val duration = if (isVideo && durationIndex >= 0) cursor.getLong(durationIndex) else null
                    items += KindredMediaItem(
                        id = id,
                        uri = ContentUris.withAppendedId(collectionUri(), id),
                        type = if (isVideo) KindredMediaType.VIDEO else KindredMediaType.IMAGE,
                        durationMs = duration?.takeIf { it > 0L },
                        width = if (widthIndex >= 0) cursor.getInt(widthIndex) else 0,
                        height = if (heightIndex >= 0) cursor.getInt(heightIndex) else 0,
                        displayName = if (nameIndex >= 0) cursor.getString(nameIndex) else null,
                        sizeBytes = if (sizeIndex >= 0) cursor.getLong(sizeIndex).takeIf { it > 0L } else null
                    )
                }
            }
        }
        items
    }

    override suspend fun readMedia(uri: Uri): KindredMediaItem? = withContext(Dispatchers.IO) {
        val mime = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
        val isVideo = mime.startsWith("video/")
        var displayName: String? = null
        var sizeBytes: Long? = null
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIndex >= 0) displayName = cursor.getString(nameIndex)
                        if (sizeIndex >= 0) sizeBytes = cursor.getLong(sizeIndex).takeIf { it > 0L }
                    }
                }
        }

        var width = 0
        var height = 0
        var durationMs: Long? = null
        if (isVideo) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                } finally {
                    runCatching { retriever.release() }
                }
            }
        } else {
            runCatching {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                width = options.outWidth.coerceAtLeast(0)
                height = options.outHeight.coerceAtLeast(0)
            }
        }

        val id = runCatching { ContentUris.parseId(uri) }.getOrDefault(-System.currentTimeMillis())
        KindredMediaItem(
            id = id,
            uri = uri,
            type = if (isVideo) KindredMediaType.VIDEO else KindredMediaType.IMAGE,
            durationMs = durationMs?.takeIf { it > 0L },
            width = width,
            height = height,
            displayName = displayName ?: runCatching { File(uri.path.orEmpty()).name }.getOrNull(),
            sizeBytes = sizeBytes
        )
    }

    private fun collectionUri(): Uri = MediaStore.Files.getContentUri("external")

    private fun typeClause(): String =
        "(${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (" +
            "${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, " +
            "${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}))"

    private fun albumSelection(albumId: String): String {
        val type = typeClause()
        val bucketId = MediaAlbum.bucketIdOf(albumId)
        if (bucketId != null) {
            return "$type AND ${MediaStore.Images.ImageColumns.BUCKET_ID} = ?"
        }
        val hasRelativePath = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        return when (albumId) {
            MediaAlbum.VIDEOS ->
                "$type AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} = ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}"
            MediaAlbum.CAMERA -> if (hasRelativePath) {
                "$type AND (${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE 'DCIM/Camera/%' " +
                    "OR LOWER(${MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME}) = 'camera')"
            } else {
                "$type AND LOWER(${MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME}) = 'camera'"
            }
            MediaAlbum.SCREENSHOTS -> if (hasRelativePath) {
                "$type AND (${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE 'DCIM/Screenshots/%' " +
                    "OR LOWER(${MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME}) LIKE '%screenshot%')"
            } else {
                "$type AND LOWER(${MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME}) LIKE '%screenshot%'"
            }
            MediaAlbum.DOWNLOADS -> if (hasRelativePath) {
                "$type AND ${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE 'Download/%'"
            } else {
                "$type AND LOWER(${MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME}) LIKE '%download%'"
            }
            else -> type
        }
    }

    private fun albumSelectionArgs(albumId: String): Array<String>? =
        MediaAlbum.bucketIdOf(albumId)?.let { arrayOf(it.toString()) }

    private fun mediaProjection(): Array<String> = buildList {
        add(MediaStore.Files.FileColumns._ID)
        add(MediaStore.Files.FileColumns.MEDIA_TYPE)
        add(MediaStore.Files.FileColumns.DISPLAY_NAME)
        add(MediaStore.Files.FileColumns.SIZE)
        add(MediaStore.Files.FileColumns.WIDTH)
        add(MediaStore.Files.FileColumns.HEIGHT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(MediaStore.Files.FileColumns.DURATION)
        }
    }.toTypedArray()

    private fun isCameraPath(relativePath: String, bucketName: String): Boolean =
        relativePath.startsWith("DCIM/Camera", ignoreCase = true) || bucketName.equals("Camera", ignoreCase = true)

    private fun isScreenshotPath(relativePath: String, bucketName: String): Boolean =
        relativePath.contains("Screenshots", ignoreCase = true) ||
            bucketName.contains("Screenshot", ignoreCase = true)

    private fun isDownloadsPath(relativePath: String, bucketName: String): Boolean =
        relativePath.startsWith("Download", ignoreCase = true) ||
            bucketName.contains("Download", ignoreCase = true)

    companion object {
        const val MAX_PAGE_SIZE = 120
        private const val MAX_ALBUM_SCAN_ROWS = 6_000
    }
}
