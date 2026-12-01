package com.example.util

import com.example.model.FeedPost
import com.example.model.PublicProfile
import com.example.model.VideoPost
import java.util.Locale

enum class StorageAssetKind { MEDIA, THUMBNAIL }

/** One Firebase Storage object still referenced by a post or reel. */
data class StorageAsset(
    val path: String,
    val ownerUid: String,
    val ownerName: String,
    val source: String,
    val sourceId: String,
    val kind: StorageAssetKind,
    val sizeBytes: Long,
    val createdAtMs: Long,
    val duplicateReference: Boolean = false
)

/**
 * What moderator tooling can see about Firebase Storage without a backend: the objects still
 * referenced by loaded posts and reels, plus content that never left Firestore.
 *
 * The Storage SDK cannot list a bucket from the app, so files that no post or reel points at are
 * not discoverable here. That limitation is surfaced on the screen rather than hidden.
 */
data class StorageInventory(
    val assets: List<StorageAsset>,
    val embeddedMediaCount: Int
) {
    val trackedBytes: Long get() = assets.sumOf { it.sizeBytes }
    val duplicateReferences: Int get() = assets.count { it.duplicateReference }
    val unknownSizeCount: Int get() = assets.count { it.sizeBytes <= 0L }
}

fun buildStorageInventory(
    feedPosts: List<FeedPost>,
    videoPosts: List<VideoPost>,
    profilesByUid: Map<String, PublicProfile> = emptyMap()
): StorageInventory {
    val entries = mutableListOf<StorageAsset>()
    var embeddedMediaCount = 0

    fun resolvedName(uid: String, fallback: String): String =
        profilesByUid[uid]?.displayName?.takeIf { it.isNotBlank() }
            ?: fallback.ifBlank { uid }

    fun addAsset(
        path: String?,
        ownerUid: String,
        ownerName: String,
        source: String,
        sourceId: String,
        kind: StorageAssetKind,
        sizeBytes: Long,
        createdAtMs: Long
    ) {
        val cleanPath = path?.trim().orEmpty()
        if (cleanPath.isBlank()) return
        entries += StorageAsset(
            path = cleanPath,
            ownerUid = ownerUid,
            ownerName = ownerName,
            source = source,
            sourceId = sourceId,
            kind = kind,
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            createdAtMs = createdAtMs
        )
    }

    feedPosts.forEach { post ->
        val createdAt = post.createdAt?.toDate()?.time ?: 0L
        val contentId = post.id.ifBlank { post.postId }
        val owner = resolvedName(post.userId, post.authorName)
        val mediaPaths = (listOfNotNull(post.mediaStoragePath) + post.mediaStoragePaths)
            .filter { it.isNotBlank() }
            .distinct()
        mediaPaths.forEachIndexed { index, path ->
            addAsset(
                path = path,
                ownerUid = post.userId,
                ownerName = owner,
                source = "Feed post",
                sourceId = contentId,
                kind = StorageAssetKind.MEDIA,
                // The document only records one total size, so attribute it to the first file.
                sizeBytes = if (index == 0) post.mediaByteSize else 0L,
                createdAtMs = createdAt
            )
        }
        addAsset(
            path = post.thumbnailStoragePath,
            ownerUid = post.userId,
            ownerName = owner,
            source = "Feed post",
            sourceId = contentId,
            kind = StorageAssetKind.THUMBNAIL,
            sizeBytes = 0L,
            createdAtMs = createdAt
        )
        val embedsInFirestore = mediaPaths.isEmpty() && (
            post.chunkCount > 0L ||
                post.mediaDataUrl?.startsWith("data:") == true ||
                post.mediaUrls.any { it.startsWith("data:") }
            )
        if (embedsInFirestore) embeddedMediaCount++
    }

    videoPosts.forEach { reel ->
        val createdAt = reel.createdAt?.toDate()?.time ?: 0L
        val owner = resolvedName(reel.userId, reel.authorName)
        addAsset(
            path = reel.mediaStoragePath,
            ownerUid = reel.userId,
            ownerName = owner,
            source = "Reel",
            sourceId = reel.id,
            kind = StorageAssetKind.MEDIA,
            sizeBytes = reel.mediaByteSize,
            createdAtMs = createdAt
        )
        addAsset(
            path = reel.thumbnailStoragePath,
            ownerUid = reel.userId,
            ownerName = owner,
            source = "Reel",
            sourceId = reel.id,
            kind = StorageAssetKind.THUMBNAIL,
            sizeBytes = 0L,
            createdAtMs = createdAt
        )
        val embedsInFirestore = reel.mediaStoragePath.isNullOrBlank() && (
            reel.chunkCount > 0L ||
                reel.mediaDataUrl?.startsWith("data:") == true
            )
        if (embedsInFirestore) embeddedMediaCount++
    }

    val referenceCounts = entries.groupingBy { it.path }.eachCount()
    val assets = entries
        .map { asset ->
            if ((referenceCounts[asset.path] ?: 0) > 1) {
                asset.copy(duplicateReference = true)
            } else {
                asset
            }
        }
        .sortedWith(
            compareByDescending<StorageAsset> { it.sizeBytes }
                .thenByDescending { it.createdAtMs }
        )

    return StorageInventory(assets = assets, embeddedMediaCount = embeddedMediaCount)
}

fun formatStorageBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    return if (unitIndex == 0) {
        "$bytes B"
    } else {
        String.format(Locale.US, "%.1f %s", value, units[unitIndex])
    }
}
