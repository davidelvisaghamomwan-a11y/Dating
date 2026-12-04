package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.coroutines.resume

data class PreparedVideoUpload(
    val inlineDataUrl: String?,
    val chunkBase64List: List<String>,
    val thumbnailDataUrl: String?,
    val mimeType: String,
    val durationSec: Long,
    val sizeBytes: Long,
    val localCachedFile: File,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0
) {
    val chunkCount: Int get() = chunkBase64List.size

    // Instagram-style feed limits: portrait 4:5 through landscape 1.91:1.
    val feedAspectRatio: Float
        get() = if (videoWidth > 0 && videoHeight > 0) {
            (videoWidth.toFloat() / videoHeight.toFloat()).coerceIn(0.8f, 1.91f)
        } else {
            4f / 5f
        }
}

object VideoClipHelper {
    // Firestore doc cap is 1 MiB and chunkCount rules cap at 1000 chunks (~500 MB max).
    // 650 KB raw bytes yields ~866 KB base64, well within Firestore's 920 KB limit.
    const val CHUNK_RAW_BYTES = 650_000
    const val INLINE_MAX_RAW_BYTES = 650_000
    const val MAX_CHUNKS = 1000
    const val MAX_CLOUD_VIDEO_BYTES = 150L * 1024L * 1024L
    private const val MAX_THUMBNAIL_DATA_URL_LEN = 180_000

    suspend fun prepareVideoForUpload(
        context: Context,
        uri: Uri,
        cacheKey: String = "upload_${System.currentTimeMillis()}"
    ): Result<PreparedVideoUpload> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "chat_videos").apply { mkdirs() }
        val safeId = cacheKey.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "clip" }
        val cachedFile = File(dir, "video_$safeId.mp4")
        runCatching {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"

            // Step 1: Stream content:// URI directly to app cache file so Firebase Storage can
            // upload it directly as a binary File without Base64 memory bloat or Firestore limits.
            var totalBytes = 0L
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(cachedFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_CLOUD_VIDEO_BYTES) {
                            throw IllegalArgumentException("Video exceeds the 150 MB upload limit.")
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: throw IllegalArgumentException("Unable to read selected video.")

            if (totalBytes <= 0L || !cachedFile.exists() || cachedFile.length() <= 0L) {
                com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(cachedFile)
                throw IllegalArgumentException("Selected video is empty.")
            }

            // Step 2: Safely extract duration and JPEG thumbnail from local cached file.
            var durationMs = 0L
            var videoWidth = 0
            var videoHeight = 0
            var thumbnailDataUrl: String? = null
            val retriever = MediaMetadataRetriever()
            try {
                runCatching { retriever.setDataSource(cachedFile.absolutePath) }
                    .onFailure {
                        retriever.setDataSource(context, uri)
                    }
                durationMs = runCatching {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                }.getOrDefault(0L)
                videoWidth = runCatching {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                        ?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                }.getOrDefault(0)
                videoHeight = runCatching {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                        ?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                }.getOrDefault(0)
                val rotation = runCatching {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                        ?.toIntOrNull() ?: 0
                }.getOrDefault(0)
                if (rotation == 90 || rotation == 270) {
                    val originalWidth = videoWidth
                    videoWidth = videoHeight
                    videoHeight = originalWidth
                }
                val frame = runCatching {
                    retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.frameAtTime
                }.getOrNull()
                if (frame != null) {
                    thumbnailDataUrl = encodeThumbnailDataUrl(frame)
                    if (!frame.isRecycled) frame.recycle()
                }
            } catch (_: Throwable) {
                // Non-fatal: still allow uploading valid video bytes
            } finally {
                runCatching { retriever.release() }
            }

            val durationSec = if (durationMs > 0L) {
                ((durationMs + 500L) / 1000L).coerceAtLeast(1L)
            } else {
                1L
            }

            PreparedVideoUpload(
                inlineDataUrl = null,
                chunkBase64List = emptyList(),
                thumbnailDataUrl = thumbnailDataUrl,
                mimeType = mimeType,
                durationSec = durationSec,
                sizeBytes = totalBytes,
                localCachedFile = cachedFile,
                videoWidth = videoWidth,
                videoHeight = videoHeight
            )
        }.onFailure {
            com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(cachedFile)
        }
    }

    fun cleanupPreparedUpload(prepared: PreparedVideoUpload?) {
        com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(prepared?.localCachedFile)
    }

    /**
     * Transcodes and compresses a Story video to 1080x1920 H.264/AAC MP4 using Jetpack Media3
     * Transformer (with optional static overlay bitmap for baked stickers/text/card chrome).
     * Falls back safely to the original prepared clip if hardware encoding is unavailable (e.g. JVM tests).
     */
    @OptIn(UnstableApi::class)
    suspend fun compressStoryVideoMp4(
        context: Context,
        source: PreparedVideoUpload,
        overlayBitmap: Bitmap? = null,
        targetWidth: Int = 1080,
        targetHeight: Int = 1920,
        targetBitrateBps: Int = 2_400_000,
        timeoutMs: Long = 35_000L
    ): PreparedVideoUpload {
        if (!source.localCachedFile.exists() || source.localCachedFile.length() <= 0L) {
            return source
        }
        val dir = File(context.cacheDir, "chat_videos").apply { mkdirs() }
        val outputFile = File(dir, "story_export_${System.currentTimeMillis()}.mp4")
        val exportedFile = withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<File?> { cont ->
                    runCatching {
                        val videoEffects = buildList {
                            add(
                                Presentation.createForWidthAndHeight(
                                    targetWidth,
                                    targetHeight,
                                    Presentation.LAYOUT_SCALE_TO_FIT
                                )
                            )
                            if (overlayBitmap != null && !overlayBitmap.isRecycled) {
                                val overlay = BitmapOverlay.createStaticBitmapOverlay(overlayBitmap)
                                add(OverlayEffect(listOf(overlay)))
                            }
                        }
                        val editedMediaItem = EditedMediaItem.Builder(
                            MediaItem.fromUri(Uri.fromFile(source.localCachedFile))
                        )
                            .setEffects(Effects(emptyList(), videoEffects))
                            .build()

                        val encoderFactory = DefaultEncoderFactory.Builder(context.applicationContext)
                            .setRequestedVideoEncoderSettings(
                                VideoEncoderSettings.Builder()
                                    .setBitrate(targetBitrateBps)
                                    .build()
                            )
                            .build()

                        val mainHandler = Handler(Looper.getMainLooper())
                        val listener = object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (cont.isActive) cont.resume(outputFile.takeIf { it.exists() && it.length() > 0L })
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException
                            ) {
                                if (cont.isActive) cont.resume(null)
                            }
                        }

                        val transformer = Transformer.Builder(context.applicationContext)
                            .setVideoMimeType(MimeTypes.VIDEO_H264)
                            .setAudioMimeType(MimeTypes.AUDIO_AAC)
                            .setEncoderFactory(encoderFactory)
                            .setLooper(mainHandler.looper)
                            .addListener(listener)
                            .build()

                        cont.invokeOnCancellation {
                            runCatching { mainHandler.post { transformer.cancel() } }
                            com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(outputFile)
                        }
                        transformer.start(editedMediaItem, outputFile.absolutePath)
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }

        if (exportedFile != null && exportedFile.exists() && exportedFile.length() > 0L) {
            val useExported = overlayBitmap != null ||
                exportedFile.length() <= source.sizeBytes ||
                source.sizeBytes > 6L * 1024L * 1024L
            if (useExported) {
                com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(source.localCachedFile)
                return source.copy(
                    sizeBytes = exportedFile.length(),
                    localCachedFile = exportedFile,
                    mimeType = "video/mp4",
                    videoWidth = targetWidth,
                    videoHeight = targetHeight
                )
            }
        }
        com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(outputFile)
        return source
    }

    fun streamFileIntoBase64Chunks(file: File, chunkSize: Int = CHUNK_RAW_BYTES): List<String> {
        val len = file.length()
        if (len <= 0L) return emptyList()
        val expected = ((len + chunkSize - 1L) / chunkSize).toInt().coerceAtLeast(1)
        val result = ArrayList<String>(expected)
        val buffer = ByteArray(chunkSize)
        FileInputStream(file).use { input ->
            while (true) {
                var filled = 0
                while (filled < chunkSize) {
                    val read = input.read(buffer, filled, chunkSize - filled)
                    if (read <= 0) break
                    filled += read
                }
                if (filled <= 0) break
                result += Base64.encodeToString(buffer, 0, filled, Base64.NO_WRAP)
            }
        }
        return result
    }

    fun splitBytesIntoBase64Chunks(bytes: ByteArray, chunkSize: Int = CHUNK_RAW_BYTES): List<String> {
        if (bytes.isEmpty()) return emptyList()
        val result = ArrayList<String>((bytes.size + chunkSize - 1) / chunkSize)
        var offset = 0
        while (offset < bytes.size) {
            val len = minOf(chunkSize, bytes.size - offset)
            result += Base64.encodeToString(bytes, offset, len, Base64.NO_WRAP)
            offset += len
        }
        return result
    }

    fun reassembleChunksToFile(
        context: Context,
        cacheKey: String,
        orderedBase64Chunks: List<String>
    ): File? {
        if (orderedBase64Chunks.isEmpty()) return null
        return runCatching {
            val dir = File(context.cacheDir, "chat_videos").apply { mkdirs() }
            val safeId = cacheKey.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "clip" }
            val target = File(dir, "video_$safeId.mp4")
            FileOutputStream(target).use { out ->
                orderedBase64Chunks.forEach { chunk ->
                    val decoded = Base64.decode(chunk.substringAfter("base64,", chunk), Base64.DEFAULT)
                    out.write(decoded)
                }
            }
            target
        }.getOrNull()
    }

    fun writeBytesToCacheFile(context: Context, cacheKey: String, bytes: ByteArray): File {
        val dir = File(context.cacheDir, "chat_videos").apply { mkdirs() }
        val safeId = cacheKey.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "clip" }
        val target = File(dir, "video_$safeId.mp4")
        if (!target.exists() || target.length() != bytes.size.toLong()) {
            FileOutputStream(target).use { it.write(bytes) }
        }
        return target
    }

    fun decodeVideoDataUrl(mediaDataUrl: String?): ByteArray? {
        val raw = mediaDataUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (com.example.data.CloudMediaStorageService.isRemoteHttpUrl(raw)) return null
        return runCatching {
            val payload = raw.substringAfter("base64,", raw)
            Base64.decode(payload, Base64.DEFAULT)
        }.getOrNull()
    }

    fun cacheTargetFile(context: Context, cacheKey: String): File {
        val dir = File(context.cacheDir, "chat_videos").apply { mkdirs() }
        val safeId = cacheKey.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "clip" }
        return File(dir, "video_$safeId.mp4")
    }

    fun materializeVideoFile(
        context: Context,
        messageId: String,
        mediaDataUrl: String?
    ): File? {
        val raw = mediaDataUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (com.example.data.CloudMediaStorageService.isRemoteHttpUrl(raw)) {
            val cached = cacheTargetFile(context, messageId)
            return cached.takeIf { it.exists() && it.length() > 0L }
        }
        val bytes = decodeVideoDataUrl(raw) ?: return null
        return runCatching { writeBytesToCacheFile(context, messageId, bytes) }.getOrNull()
    }

    suspend fun downloadOrMaterializeVideoFile(
        context: Context,
        cacheKey: String,
        mediaDataUrl: String?
    ): File? = withContext(Dispatchers.IO) {
        val raw = mediaDataUrl?.trim()?.takeIf { it.isNotBlank() } ?: return@withContext null
        val target = cacheTargetFile(context, cacheKey)
        if (target.exists() && target.length() > 0L) return@withContext target
        if (com.example.data.CloudMediaStorageService.isRemoteHttpUrl(raw)) {
            return@withContext com.example.data.CloudMediaStorageService
                .downloadUrlToFile(raw, target)
                .getOrNull()
        }
        materializeVideoFile(context, cacheKey, raw)
    }

    suspend fun extractVideoThumbnail(
        context: Context,
        messageId: String,
        mediaDataUrl: String?
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = downloadOrMaterializeVideoFile(context, messageId, mediaDataUrl) ?: return@withContext null
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun encodeThumbnailDataUrl(bitmap: Bitmap): String? {
        val qualities = intArrayOf(84, 70, 52)
        val maxDims = intArrayOf(720, 480, 360)
        for (maxDim in maxDims) {
            val w = bitmap.width
            val h = bitmap.height
            val scale = minOf(maxDim.toFloat() / w.coerceAtLeast(1), maxDim.toFloat() / h.coerceAtLeast(1), 1f)
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bitmap
            }
            for (q in qualities) {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, q, out)
                val encoded = "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                if (encoded.length <= MAX_THUMBNAIL_DATA_URL_LEN) {
                    if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
                    return encoded
                }
            }
            if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
        }
        return null
    }

    fun formatDurationLabel(durationSec: Long): String {
        val safe = durationSec.coerceAtLeast(0L)
        val hrs = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hrs > 0L) "%d:%02d:%02d".format(hrs, mins, secs) else "%d:%02d".format(mins, secs)
    }

    fun createCaptureVideoUri(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "chat_video_capture").apply { mkdirs() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.mp4")
        val authority = "${context.packageName}.fileprovider"
        val uri = androidx.core.content.FileProvider.getUriForFile(context, authority, file)
        return file to uri
    }

    fun createCaptureStoryPhotoUri(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "story_media_capture").apply { mkdirs() }
        val file = File(dir, "story_photo_${System.currentTimeMillis()}.jpg")
        val authority = "${context.packageName}.fileprovider"
        val uri = androidx.core.content.FileProvider.getUriForFile(context, authority, file)
        return file to uri
    }

    fun createCaptureStoryVideoUri(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "story_media_capture").apply { mkdirs() }
        val file = File(dir, "story_video_${System.currentTimeMillis()}.mp4")
        val authority = "${context.packageName}.fileprovider"
        val uri = androidx.core.content.FileProvider.getUriForFile(context, authority, file)
        return file to uri
    }
}
