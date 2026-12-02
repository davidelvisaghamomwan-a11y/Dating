package com.example.util

import android.content.Context
import com.example.model.KindredMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Converts locally picked media into the inputs the existing Story and Post editors already use.
 *
 * The picker itself never uploads or encodes anything; this bridge reuses the project's existing
 * media preparation (feed-photo compression and video prep) so the Cloudflare Worker / Cloudinary
 * upload path stays untouched.
 */
/** Result of preparing picked photos; [failed] is surfaced to the user, never dropped silently. */
data class LocalPhotoPreparation(
    val dataUrls: List<String>,
    val failed: List<KindredMediaItem>
) {
    val failedCount: Int get() = failed.size
}

object LocalMediaBridge {

    private const val POST_PHOTO_BUDGET_BYTES = 460_000

    suspend fun photoDataUrl(context: Context, item: KindredMediaItem): String? =
        withContext(Dispatchers.IO) {
            MediaImageHelper.compressUriForFeedPostDataUrl(
                context = context,
                uri = item.uri,
                maxDim = 1280,
                maxRawBytes = 340_000
            )
        }

    suspend fun photoDataUrls(
        context: Context,
        items: List<KindredMediaItem>
    ): LocalPhotoPreparation = withContext(Dispatchers.IO) {
        val photos = items.filterNot { it.isVideo }
        if (photos.isEmpty()) return@withContext LocalPhotoPreparation(emptyList(), emptyList())
        val count = photos.size
        val perPhotoMaxBytes = if (count == 1) {
            340_000
        } else {
            (POST_PHOTO_BUDGET_BYTES / count).coerceIn(72_000, 128_000)
        }
        val maxDim = if (count == 1) 1280 else 1080
        val attempted = photos.map { item ->
            item to MediaImageHelper.compressUriForFeedPostDataUrl(
                context = context,
                uri = item.uri,
                maxDim = maxDim,
                maxRawBytes = perPhotoMaxBytes
            )
        }
        LocalPhotoPreparation(
            dataUrls = attempted.mapNotNull { (_, dataUrl) -> dataUrl },
            failed = attempted.filter { (_, dataUrl) -> dataUrl == null }.map { (item, _) -> item }
        )
    }

    suspend fun prepareVideo(context: Context, item: KindredMediaItem): Result<PreparedVideoUpload> =
        VideoClipHelper.prepareVideoForUpload(
            context = context,
            uri = item.uri,
            cacheKey = "picked_${item.id}_${System.currentTimeMillis()}"
        )
}
