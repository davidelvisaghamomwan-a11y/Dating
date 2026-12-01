package com.example

import com.example.model.FeedPost
import com.example.model.PublicProfile
import com.example.model.VideoPost
import com.example.util.buildStorageInventory
import com.example.util.formatStorageBytes
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageInventoryTest {

    private val profile = PublicProfile(userId = "u1", displayName = "Maya Lin")

    @Test
    fun buildStorageInventory_collectsMediaAndThumbnailPathsWithSizes() {
        val post = FeedPost(
            id = "post_1",
            userId = "u1",
            authorName = "Maya",
            mediaStoragePath = "users/u1/feed_posts/post_1.jpg",
            thumbnailStoragePath = "users/u1/feed_posts/post_1_thumb.jpg",
            mediaByteSize = 2L * 1024 * 1024,
            createdAt = Timestamp(100L, 0)
        )

        val inventory = buildStorageInventory(
            feedPosts = listOf(post),
            videoPosts = emptyList(),
            profilesByUid = mapOf("u1" to profile)
        )

        assertEquals(2, inventory.assets.size)
        assertEquals(2L * 1024 * 1024, inventory.trackedBytes)
        val media = inventory.assets.first { it.path.endsWith("post_1.jpg") }
        assertEquals("Maya Lin", media.ownerName)
        assertEquals("Feed post", media.source)
        // The thumbnail has no recorded size.
        assertEquals(1, inventory.unknownSizeCount)
    }

    @Test
    fun buildStorageInventory_assignsCarouselSizeToFirstFileOnly() {
        val post = FeedPost(
            id = "carousel_1",
            userId = "u1",
            authorName = "Maya",
            mediaStoragePaths = listOf("users/u1/a.jpg", "users/u1/b.jpg"),
            mediaByteSize = 900_000L,
            createdAt = Timestamp(100L, 0)
        )

        val inventory = buildStorageInventory(listOf(post), emptyList())

        assertEquals(2, inventory.assets.size)
        assertEquals(900_000L, inventory.trackedBytes)
        assertEquals(1, inventory.assets.count { it.sizeBytes > 0L })
    }

    @Test
    fun buildStorageInventory_flagsPathsReferencedByMoreThanOneDocument() {
        val feedPost = FeedPost(
            id = "post_1",
            userId = "u1",
            mediaStoragePath = "users/u1/shared.jpg",
            mediaByteSize = 10L,
            createdAt = Timestamp(100L, 0)
        )
        val reel = VideoPost(
            id = "reel_1",
            userId = "u1",
            mediaStoragePath = "users/u1/shared.jpg",
            mediaByteSize = 20L,
            createdAt = Timestamp(200L, 0)
        )

        val inventory = buildStorageInventory(listOf(feedPost), listOf(reel))

        assertEquals(2, inventory.assets.count { it.duplicateReference })
        assertEquals(2, inventory.duplicateReferences)
        assertEquals(30L, inventory.trackedBytes)
    }

    @Test
    fun buildStorageInventory_countsContentStillEmbeddedInFirestore() {
        val chunkedPost = FeedPost(
            id = "embedded_1",
            userId = "u1",
            mediaDataUrl = "data:image/jpeg;base64,AAAA",
            chunkCount = 3L,
            createdAt = Timestamp(100L, 0)
        )
        val chunkedReel = VideoPost(
            id = "embedded_reel",
            userId = "u1",
            mediaDataUrl = "data:video/mp4;base64,AAAA",
            chunkCount = 2L,
            createdAt = Timestamp(200L, 0)
        )

        val inventory = buildStorageInventory(listOf(chunkedPost), listOf(chunkedReel))

        assertTrue(inventory.assets.isEmpty())
        assertEquals(0L, inventory.trackedBytes)
        assertEquals(2, inventory.embeddedMediaCount)
    }

    @Test
    fun formatStorageBytes_handlesBytesKilobytesAndMegabytes() {
        assertEquals("0 B", formatStorageBytes(0L))
        assertEquals("512 B", formatStorageBytes(512L))
        assertEquals("1.5 KB", formatStorageBytes(1536L))
        assertEquals("2.0 MB", formatStorageBytes(2L * 1024 * 1024))
    }
}
