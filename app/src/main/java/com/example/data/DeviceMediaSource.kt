package com.example.data

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.example.model.KindredMediaItem
import com.example.model.KindredMediaType
import com.example.model.MediaAlbum
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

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

    /** Drops cached metadata so the next load re-queries MediaStore (permission/config changes). */
    suspend fun refresh() {}

    /** Keeps read access to a URI returned by the system photo picker, when the provider allows it. */
    fun persistSelectionAccess(uri: Uri) {}
}

/** Thrown when every MediaStore query for the requested album failed. */
class MediaQueryException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

/** Runtime media permissions required to browse the gallery on this OS version. */
interface MediaAccessChecker {
    fun requiredPermissions(): Array<String>
    fun hasFullAccess(): Boolean
    fun hasPartialAccess(): Boolean
    fun hasImageAccess(): Boolean = hasFullAccess() || hasPartialAccess()
    fun hasVideoAccess(): Boolean = hasFullAccess() || hasPartialAccess()
    fun canReadMedia(): Boolean = hasFullAccess() || hasPartialAccess() || hasImageAccess() || hasVideoAccess()
}

/** What the user actually granted: everything, only the picked subset, or nothing. */
enum class MediaAccessState { FULL, PARTIAL, DENIED }

class AndroidMediaAccessChecker(private val context: Context) : MediaAccessChecker {

    override fun requiredPermissions(): Array<String> = companionPermissions()

    override fun hasFullAccess(): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            granted(Manifest.permission.READ_MEDIA_IMAGES) && granted(Manifest.permission.READ_MEDIA_VIDEO)
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    override fun hasPartialAccess(): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
            granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) && !hasFullAccess()
        else -> false
    }

    override fun hasImageAccess(): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            granted(Manifest.permission.READ_MEDIA_IMAGES) || hasPartialAccess()
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    override fun hasVideoAccess(): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            granted(Manifest.permission.READ_MEDIA_VIDEO) || hasPartialAccess()
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun accessState(): MediaAccessState = resolveAccessState(
        hasImages = hasImageAccess(),
        hasVideos = hasVideoAccess(),
        hasUserSelected = hasPartialAccess(),
        hasFull = hasFullAccess()
    )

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

        /**
         * Pure access resolution so the Android 13 / 14 permission matrix is unit-testable.
         * Android 14 "Select photos and videos" leaves READ_MEDIA_IMAGES denied and grants
         * READ_MEDIA_VISUAL_USER_SELECTED: that is partial access, never "granted".
         */
        fun resolveAccessState(
            hasImages: Boolean,
            hasVideos: Boolean,
            hasUserSelected: Boolean,
            hasFull: Boolean
        ): MediaAccessState = when {
            hasFull || (hasImages && hasVideos) -> MediaAccessState.FULL
            hasUserSelected || hasImages || hasVideos -> MediaAccessState.PARTIAL
            else -> MediaAccessState.DENIED
        }
    }
}

/* --------------------------------------------------------------------------------------------- */
/* MediaStore query planning                                                                     */
/* --------------------------------------------------------------------------------------------- */

enum class MediaQueryKind { IMAGE, VIDEO }

/**
 * One MediaStore query: a single media type on a single external volume. Images and videos are
 * queried separately because Android 13+ grants their permissions separately and Samsung's
 * provider rejects/limits combined `MediaStore.Files` projections.
 */
data class MediaQuerySpec(
    val kind: MediaQueryKind,
    val volume: String,
    val collectionUri: Uri,
    val projection: Array<String>,
    val selection: String,
    val selectionArgs: Array<String>?,
    val sortOrder: String
)

/**
 * Builds the MediaStore queries the picker runs. Kept free of Android runtime state (only the
 * volume list and SDK level are passed in) so the exact SQL can be asserted by unit tests.
 */
object MediaStoreQueryPlanner {

    const val COLUMN_ID = MediaStore.MediaColumns._ID
    const val COLUMN_DATE_ADDED = MediaStore.MediaColumns.DATE_ADDED
    const val COLUMN_DATE_TAKEN = MediaStore.MediaColumns.DATE_TAKEN
    const val COLUMN_DISPLAY_NAME = MediaStore.MediaColumns.DISPLAY_NAME
    const val COLUMN_SIZE = MediaStore.MediaColumns.SIZE
    const val COLUMN_WIDTH = MediaStore.MediaColumns.WIDTH
    const val COLUMN_HEIGHT = MediaStore.MediaColumns.HEIGHT
    const val COLUMN_MIME_TYPE = MediaStore.MediaColumns.MIME_TYPE
    const val COLUMN_BUCKET_ID = MediaStore.MediaColumns.BUCKET_ID
    const val COLUMN_BUCKET_NAME = MediaStore.MediaColumns.BUCKET_DISPLAY_NAME
    const val COLUMN_RELATIVE_PATH = MediaStore.MediaColumns.RELATIVE_PATH
    const val COLUMN_IS_PENDING = MediaStore.MediaColumns.IS_PENDING
    const val COLUMN_IS_TRASHED = MediaStore.MediaColumns.IS_TRASHED
    const val COLUMN_DURATION = MediaStore.MediaColumns.DURATION

    const val SORT_NEWEST_FIRST = "$COLUMN_DATE_ADDED DESC, $COLUMN_ID DESC"

    /** External volumes that can hold media. Includes SD cards, not just the primary volume. */
    fun volumes(context: Context, sdkInt: Int = Build.VERSION.SDK_INT): List<String> = when {
        // The injected sdkInt keeps this planner unit-testable; the runtime check keeps the
        // API-29 call legal on older devices if a caller passes a simulated level.
        sdkInt >= Build.VERSION_CODES.Q && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
            val names = runCatching { getExternalVolumeNames(context) }
                .getOrDefault(emptySet())
                .filter { it.isNotBlank() }
                .sorted()
            names.ifEmpty { listOf(MediaStore.VOLUME_EXTERNAL_PRIMARY) }
        }
        else -> listOf("external")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun getExternalVolumeNames(context: Context): Set<String> =
        MediaStore.getExternalVolumeNames(context)

    fun mediaKindsFor(albumId: String?): List<MediaQueryKind> = when (albumId) {
        MediaAlbum.VIDEOS -> listOf(MediaQueryKind.VIDEO)
        MediaAlbum.PHOTOS -> listOf(MediaQueryKind.IMAGE)
        else -> listOf(MediaQueryKind.IMAGE, MediaQueryKind.VIDEO)
    }

    fun collectionUri(kind: MediaQueryKind, volume: String, sdkInt: Int = Build.VERSION.SDK_INT): Uri =
        if (sdkInt >= Build.VERSION_CODES.Q) {
            when (kind) {
                MediaQueryKind.IMAGE -> MediaStore.Images.Media.getContentUri(volume)
                MediaQueryKind.VIDEO -> MediaStore.Video.Media.getContentUri(volume)
            }
        } else {
            when (kind) {
                MediaQueryKind.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                MediaQueryKind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
        }

    fun projection(kind: MediaQueryKind, sdkInt: Int): Array<String> = buildList {
        add(COLUMN_ID)
        add(COLUMN_DATE_ADDED)
        add(COLUMN_DISPLAY_NAME)
        add(COLUMN_SIZE)
        add(COLUMN_WIDTH)
        add(COLUMN_HEIGHT)
        add(COLUMN_MIME_TYPE)
        add(COLUMN_BUCKET_ID)
        add(COLUMN_BUCKET_NAME)
        if (sdkInt >= Build.VERSION_CODES.Q) {
            add(COLUMN_RELATIVE_PATH)
            add(COLUMN_DATE_TAKEN)
        }
        if (kind == MediaQueryKind.VIDEO) {
            add(COLUMN_DURATION)
        }
    }.toTypedArray()

    /**
     * Pending (still-being-written) and trashed rows are never shown: they would render as broken
     * thumbnails and cannot be uploaded.
     */
    fun selection(kind: MediaQueryKind, sdkInt: Int): String {
        val clauses = mutableListOf<String>()
        if (sdkInt >= Build.VERSION_CODES.Q) clauses += "$COLUMN_IS_PENDING = 0"
        if (sdkInt >= Build.VERSION_CODES.R) clauses += "$COLUMN_IS_TRASHED = 0"
        // Images and videos live in separate tables, but some providers still surface both through
        // a cross-type projection; the type guard keeps each query honest.
        if (kind == MediaQueryKind.VIDEO) {
            clauses += "$COLUMN_MIME_TYPE LIKE 'video/%'"
        } else {
            clauses += "$COLUMN_MIME_TYPE LIKE 'image/%'"
        }
        return clauses.joinToString(" AND ")
    }

    fun specs(
        albumsToLoad: Collection<String>,
        sdkInt: Int,
        volumes: List<String>
    ): List<MediaQuerySpec> {
        val kinds = albumsToLoad.flatMap { mediaKindsFor(it) }.distinct()
        val safeVolumes = volumes.ifEmpty { listOf(if (sdkInt >= Build.VERSION_CODES.Q) MediaStore.VOLUME_EXTERNAL_PRIMARY else "external") }
        return safeVolumes.flatMap { volume ->
            kinds.map { kind ->
                MediaQuerySpec(
                    kind = kind,
                    volume = volume,
                    collectionUri = collectionUri(kind, volume, sdkInt),
                    projection = projection(kind, sdkInt),
                    selection = selection(kind, sdkInt),
                    selectionArgs = null,
                    sortOrder = SORT_NEWEST_FIRST
                )
            }
        }
    }
}

/** Parses MediaStore cursors defensively: OEM providers omit or rename columns. */
object MediaCursorReader {

    fun read(
        cursor: Cursor,
        kind: MediaQueryKind,
        collectionUri: Uri
    ): List<KindredMediaItem> {
        val idIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_ID)
        if (idIndex < 0) return emptyList()
        val dateAddedIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_DATE_ADDED)
        val dateTakenIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_DATE_TAKEN)
        val nameIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_DISPLAY_NAME)
        val sizeIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_SIZE)
        val widthIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_WIDTH)
        val heightIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_HEIGHT)
        val mimeIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_MIME_TYPE)
        val bucketIdIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_BUCKET_ID)
        val bucketNameIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_BUCKET_NAME)
        val relativeIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_RELATIVE_PATH)
        val durationIndex = cursor.getColumnIndex(MediaStoreQueryPlanner.COLUMN_DURATION)

        val items = mutableListOf<KindredMediaItem>()
        while (cursor.moveToNext()) {
            val id = cursor.getLong(idIndex)
            if (id <= 0L) continue
            val mime = mimeIndex.takeIf { it >= 0 }?.let { runCatching { cursor.getString(it) }.getOrNull() }
            val isVideo = kind == MediaQueryKind.VIDEO || mime?.startsWith("video/") == true
            val dateAddedSeconds = dateAddedIndex.takeIf { it >= 0 }
                ?.let { runCatching { cursor.getLong(it) }.getOrNull() } ?: 0L
            val dateTakenSeconds = dateTakenIndex.takeIf { it >= 0 }
                ?.let { runCatching { cursor.getLong(it) }.getOrNull() } ?: 0L
            val duration = if (isVideo && durationIndex >= 0) {
                runCatching { cursor.getLong(durationIndex) }.getOrNull()?.takeIf { it > 0L }
            } else {
                null
            }
            items += KindredMediaItem(
                id = id,
                uri = ContentUris.withAppendedId(collectionUri, id),
                type = if (isVideo) KindredMediaType.VIDEO else KindredMediaType.IMAGE,
                durationMs = duration,
                width = widthIndex.takeIf { it >= 0 }?.let { runCatching { cursor.getInt(it) }.getOrDefault(0) } ?: 0,
                height = heightIndex.takeIf { it >= 0 }?.let { runCatching { cursor.getInt(it) }.getOrDefault(0) } ?: 0,
                displayName = nameIndex.takeIf { it >= 0 }
                    ?.let { runCatching { cursor.getString(it) }.getOrNull() }
                    ?.takeIf { it.isNotBlank() },
                sizeBytes = sizeIndex.takeIf { it >= 0 }
                    ?.let { runCatching { cursor.getLong(it) }.getOrNull() }
                    ?.takeIf { it > 0L },
                dateAddedSeconds = dateAddedSeconds.takeIf { it > 0L } ?: dateTakenSeconds,
                bucketId = bucketIdIndex.takeIf { it >= 0 }
                    ?.let { runCatching { cursor.getLong(it) }.getOrNull() }
                    ?.takeIf { it != 0L },
                bucketName = bucketNameIndex.takeIf { it >= 0 }
                    ?.let { runCatching { cursor.getString(it) }.getOrNull() }
                    ?.takeIf { it.isNotBlank() },
                relativePath = relativeIndex.takeIf { it >= 0 }
                    ?.let { runCatching { cursor.getString(it) }.getOrNull() }
                    ?.takeIf { it.isNotBlank() }
            )
        }
        return items
    }

    /** Newest first, deduplicated across volumes. */
    fun mergeNewestFirst(batches: List<List<KindredMediaItem>>): List<KindredMediaItem> =
        batches.flatten()
            .distinctBy { it.uri }
            .sortedWith(
                compareByDescending<KindredMediaItem> { it.dateAddedSeconds }
                    .thenByDescending { it.id }
            )
}

/* --------------------------------------------------------------------------------------------- */
/* Albums derived from real rows                                                                 */
/* --------------------------------------------------------------------------------------------- */

/**
 * Builds the album menu from the media that actually exists, so an album can never be shown while
 * being empty. `Recents` is the "All" view (photos and videos), `Photos` and `Videos` filter by
 * type, and every MediaStore bucket becomes an album.
 */
object DeviceMediaAlbums {

    private const val CAMERA = "Camera"
    private const val SCREENSHOTS = "Screenshots"
    private const val DOWNLOADS = "Download"
    private val REDUNDANT_BUCKET_NAMES = setOf("Videos", "Video", "Photos", "Images", "Recents")

    fun build(items: List<KindredMediaItem>): List<MediaAlbum> {
        if (items.isEmpty()) return emptyList()
        val photos = items.count { !it.isVideo }
        val videos = items.count { it.isVideo }

        val albums = mutableListOf<MediaAlbum>()
        albums += MediaAlbum.recents.copy(count = items.size)
        val cameraCount = items.count { isCamera(it) }
        if (cameraCount > 0) albums += MediaAlbum.camera.copy(count = cameraCount)
        if (photos > 0) albums += MediaAlbum.photos.copy(count = photos)
        if (videos > 0) albums += MediaAlbum.videos.copy(count = videos)
        val screenshots = items.count { isScreenshot(it) }
        if (screenshots > 0) albums += MediaAlbum.screenshots.copy(count = screenshots)
        val downloads = items.count { isDownload(it) }
        if (downloads > 0) albums += MediaAlbum.downloads.copy(count = downloads)

        items.groupBy { it.bucketId }
            .entries
            .filter { (bucketId, rows) -> bucketId != null && rows.isNotEmpty() }
            .filterNot { (_, rows) -> rows.all { isCamera(it) || isScreenshot(it) || isDownload(it) } }
            // Buckets literally named "Videos"/"Photos" would duplicate the type filters above.
            .filterNot { (_, rows) -> bucketNameOf(rows) in REDUNDANT_BUCKET_NAMES }
            .sortedByDescending { it.value.size }
            .forEach { (bucketId, rows) ->
                albums += MediaAlbum.forBucket(
                    bucketId = bucketId!!,
                    name = bucketNameOf(rows),
                    count = rows.size
                )
            }
        return albums.distinctBy { it.id }
    }

    fun filter(items: List<KindredMediaItem>, albumId: String?): List<KindredMediaItem> {
        if (albumId == null) return items
        MediaAlbum.bucketIdOf(albumId)?.let { bucketId ->
            return items.filter { it.bucketId == bucketId }
        }
        return when (albumId) {
            MediaAlbum.VIDEOS -> items.filter { it.isVideo }
            MediaAlbum.PHOTOS -> items.filter { !it.isVideo }
            MediaAlbum.CAMERA -> items.filter { isCamera(it) }
            MediaAlbum.SCREENSHOTS -> items.filter { isScreenshot(it) }
            MediaAlbum.DOWNLOADS -> items.filter { isDownload(it) }
            MediaAlbum.RECENTS -> items
            else -> items
        }
    }

    private fun bucketNameOf(rows: List<KindredMediaItem>): String {
        rows.firstNotNullOfOrNull { it.bucketName?.takeIf { name -> name.isNotBlank() } }?.let { return it }
        val relative = rows.firstNotNullOfOrNull { it.relativePath?.takeIf { path -> path.isNotBlank() } }
        return relative?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Album"
    }

    private fun isCamera(item: KindredMediaItem): Boolean {
        val relative = item.relativePath.orEmpty()
        if (relative.startsWith("DCIM/Camera", ignoreCase = true)) return true
        return item.bucketName?.equals(CAMERA, ignoreCase = true) == true
    }

    private fun isScreenshot(item: KindredMediaItem): Boolean {
        val relative = item.relativePath.orEmpty()
        if (relative.contains("Screenshot", ignoreCase = true)) return true
        return item.bucketName?.contains("Screenshot", ignoreCase = true) == true
    }

    private fun isDownload(item: KindredMediaItem): Boolean {
        val relative = item.relativePath.orEmpty()
        if (relative.startsWith(DOWNLOADS, ignoreCase = true)) return true
        return item.bucketName?.contains(DOWNLOADS, ignoreCase = true) == true
    }
}

/* --------------------------------------------------------------------------------------------- */
/* MediaStore-backed implementation                                                              */
/* --------------------------------------------------------------------------------------------- */

/**
 * MediaStore-backed source. Queries image and video tables separately on every external volume,
 * caches the merged result briefly, and pages albums from that cache so album counts, the grid and
 * `Next` always agree.
 */
class MediaStoreDeviceMediaSource(
    private val context: Context,
    private val sdkInt: Int = Build.VERSION.SDK_INT
) : DeviceMediaSource {

    private val resolver: ContentResolver get() = context.contentResolver
    private val cacheMutex = Mutex()

    @Volatile
    private var cachedItems: List<KindredMediaItem>? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    @Volatile
    private var lastQueryFailed: Boolean = false

    private var cachedVolumes: List<String> = emptyList()

    override suspend fun loadAlbums(): List<MediaAlbum> {
        val items = loadAllItems()
        return DeviceMediaAlbums.build(items)
    }

    override suspend fun loadMedia(
        albumId: String,
        limit: Int,
        offset: Int
    ): List<KindredMediaItem> {
        val safeLimit = limit.coerceIn(1, MAX_PAGE_SIZE)
        val safeOffset = offset.coerceAtLeast(0)
        val items = DeviceMediaAlbums.filter(loadAllItems(), albumId)
        if (items.isEmpty()) return emptyList()
        return items.drop(safeOffset).take(safeLimit)
    }

    /** True when the last load failed entirely (used by the UI to offer a retry). */
    fun lastQueryFailed(): Boolean = lastQueryFailed

    override suspend fun refresh() {
        cacheMutex.withLock {
            cachedItems = null
            cachedAtMs = 0L
            // A volume can be mounted/unmounted while the grant changes; re-resolve it too.
            cachedVolumes = emptyList()
        }
    }

    override fun persistSelectionAccess(uri: Uri) {
        runCatching {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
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

        KindredMediaItem(
            id = stableIdFor(uri),
            uri = uri,
            type = if (isVideo) KindredMediaType.VIDEO else KindredMediaType.IMAGE,
            durationMs = durationMs?.takeIf { it > 0L },
            width = width,
            height = height,
            displayName = displayName ?: runCatching { File(uri.path.orEmpty()).name }.getOrNull(),
            sizeBytes = sizeBytes
        )
    }

    private suspend fun loadAllItems(): List<KindredMediaItem> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        cachedItems?.takeIf { now - cachedAtMs <= CACHE_TTL_MS }?.let { return@withContext it }

        cacheMutex.withLock {
            cachedItems?.takeIf { System.currentTimeMillis() - cachedAtMs <= CACHE_TTL_MS }
                ?.let { return@withLock it }

            val volumes = if (cachedVolumes.isEmpty()) {
                MediaStoreQueryPlanner.volumes(context, sdkInt).also { cachedVolumes = it }
            } else {
                cachedVolumes
            }
            val specs = MediaStoreQueryPlanner.specs(
                albumsToLoad = listOf(MediaAlbum.RECENTS),
                sdkInt = sdkInt,
                volumes = volumes
            )
            val batches = mutableListOf<List<KindredMediaItem>>()
            val errors = mutableListOf<Throwable>()
            specs.forEach { spec ->
                val rows = runCatching {
                    resolver.query(
                        spec.collectionUri,
                        spec.projection,
                        spec.selection,
                        spec.selectionArgs,
                        spec.sortOrder
                    )?.use { cursor -> MediaCursorReader.read(cursor, spec.kind, spec.collectionUri) }
                        ?: throw IllegalStateException("MediaStore returned no cursor for ${spec.kind} on ${spec.volume} (uri=${spec.collectionUri})")
                }.getOrElse { err ->
                    android.util.Log.e("MediaStoreDeviceMediaSource", "MediaStore query failed for kind=${spec.kind}, volume=${spec.volume}, uri=${spec.collectionUri}, projection=${spec.projection.contentToString()}", err)
                    errors += err
                    emptyList()
                }
                if (rows.isNotEmpty()) batches += rows
            }

            val merged = MediaCursorReader.mergeNewestFirst(batches)
            // Only report a hard failure when nothing at all could be read; a single broken volume
            // must never blank a gallery that another volume answered for.
            lastQueryFailed = merged.isEmpty() && errors.isNotEmpty()
            if (merged.isEmpty() && errors.isNotEmpty()) {
                throw MediaQueryException(
                    "Could not read your photo library (${errors.first().message ?: "MediaStore error"}).",
                    errors.first()
                )
            }
            cachedItems = merged
            cachedAtMs = System.currentTimeMillis()
            merged
        }
    }

    private fun stableIdFor(uri: Uri): Long {
        val parsed = runCatching { ContentUris.parseId(uri) }.getOrNull()
        if (parsed != null && parsed > 0L) return parsed
        return abs(uri.toString().hashCode()).toLong().coerceAtLeast(1L)
    }

    companion object {
        const val MAX_PAGE_SIZE = 120
        private const val CACHE_TTL_MS = 20_000L
    }
}
