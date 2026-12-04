package com.example

import com.example.model.PublicProfile
import com.example.util.ProfilePhotoAudit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the "profile picture disappears after some time" bug: a save that arrives
 * without a photo (unresolved profile on the first snapshot, transient stream/network failure)
 * must keep the canonical Cloudinary URL that is already stored, and only an explicit removal may
 * clear it.
 */
class ProfilePhotoPersistenceTest {

    private val canonicalUrl =
        "https://res.cloudinary.com/q5ytyqgf/image/upload/f_auto,q_auto,c_limit,w_1440/kindred/profile_pictures/u1/profile_1700000000"
    private val canonicalPath = "profile_pictures/u1/profile_1700000000.jpg"

    private fun savedProfile() = PublicProfile(
        userId = "u1",
        displayName = "Ava",
        photoDataUrl = canonicalUrl,
        photoStoragePath = canonicalPath,
        profilePhotos = listOf(canonicalUrl),
        photoStoragePaths = listOf(canonicalPath)
    )

    @Test
    fun photosToPersist_keepsSavedPhotoWhenSaveArrivesEmpty() {
        assertEquals(
            listOf(canonicalUrl),
            ProfilePhotoAudit.photosToPersist(emptyList(), savedProfile())
        )
    }

    @Test
    fun photosToPersist_keepsSavedPhotoWhenInputOnlyHasBlanks() {
        assertEquals(
            listOf(canonicalUrl),
            ProfilePhotoAudit.photosToPersist(listOf(" ", ""), savedProfile())
        )
    }

    @Test
    fun photosToPersist_findsPhotoInLegacyArrayShape() {
        val legacy = PublicProfile(
            userId = "u2",
            profilePhotos = listOf(canonicalUrl)
        )
        assertEquals(listOf(canonicalUrl), ProfilePhotoAudit.photosToPersist(emptyList(), legacy))
    }

    @Test
    fun photosToPersist_newPhotoWinsAndIsTrimmedDistinct() {
        val replacement =
            "https://res.cloudinary.com/q5ytyqgf/image/upload/f_auto,q_auto,c_limit,w_1440/kindred/profile_pictures/u1/profile_1800000000"
        assertEquals(
            listOf(replacement, canonicalUrl),
            ProfilePhotoAudit.photosToPersist(
                listOf("  $replacement  ", replacement),
                savedProfile()
            )
        )
    }

    @Test
    fun photosToPersist_accountWithoutPhotoStaysEmpty() {
        assertTrue(ProfilePhotoAudit.photosToPersist(emptyList(), null).isEmpty())
        assertTrue(
            ProfilePhotoAudit.photosToPersist(emptyList(), PublicProfile(userId = "u3")).isEmpty()
        )
    }

    @Test
    fun preservedSaveLeavesCanonicalUrlAndCleanAudit() {
        // Mirrors the repository write: reuse the resolved photo, never drop the URL/storage path.
        val photos = ProfilePhotoAudit.photosToPersist(emptyList(), savedProfile())
        assertEquals(listOf(canonicalUrl), photos)
        val afterSave = savedProfile().copy(
            photoDataUrl = photos.firstOrNull(),
            profilePhotos = photos
        )

        val audit = afterSave.auditProfilePhotos()
        assertEquals(canonicalUrl, audit.activePhotoUrl)
        assertEquals(canonicalPath, audit.activeStoragePath)
        assertFalse(audit.needsFirestoreCleanup)
        assertEquals(listOf(canonicalUrl), afterSave.activeProfilePhotos())
    }

    @Test
    fun eraseOnlyHappensForAnExplicitRemoval() {
        assertFalse(ProfilePhotoAudit.shouldEraseStoredPhoto(null, clearRequested = false))
        assertFalse(ProfilePhotoAudit.shouldEraseStoredPhoto(canonicalUrl, clearRequested = false))
        assertFalse(ProfilePhotoAudit.shouldEraseStoredPhoto(canonicalUrl, clearRequested = true))
        assertTrue(ProfilePhotoAudit.shouldEraseStoredPhoto(null, clearRequested = true))
    }

    @Test
    fun replacementKeepsExistingGalleryPhotoReferences() {
        val replacement =
            "https://res.cloudinary.com/q5ytyqgf/image/upload/f_auto,q_auto,c_limit,w_1440/kindred/profile_pictures/u1/profile_1800000000"
        val photos = ProfilePhotoAudit.photosToPersist(listOf(replacement), savedProfile())
        val afterReplace = savedProfile().copy(
            photoDataUrl = photos.first(),
            profilePhotos = photos,
            photoStoragePaths = listOf("profile_pictures/u1/profile_1800000000.jpg", canonicalPath),
            photoStoragePath = "profile_pictures/u1/profile_1800000000.jpg"
        )

        assertEquals(listOf(replacement, canonicalUrl), photos)
        assertEquals(replacement, afterReplace.activeProfilePhotoUrl())
        val audit = afterReplace.auditProfilePhotos()
        assertTrue(audit.needsFirestoreCleanup)
        assertFalse(ProfilePhotoAudit.canSafelyNormalizePhotoReferences(audit))
        assertEquals(listOf(canonicalUrl), audit.legacyExtraGalleryPhotos)
    }

    @Test
    fun supersededPath_deletesOnlyThePreviousImageOnReplacement() {
        val newPath = "profile_pictures/u1/profile_1800000000.jpg"
        val newUrl = "https://res.cloudinary.com/q5ytyqgf/image/upload/f_auto,q_auto,c_limit,w_1440/kindred/profile_pictures/u1/profile_1800000000"

        assertEquals(
            canonicalPath,
            ProfilePhotoAudit.supersededProfilePhotoPath(
                uid = "u1",
                previous = savedProfile(),
                newStoragePaths = listOf(newPath),
                newUrls = listOf(newUrl)
            )
        )
    }

    @Test
    fun supersededPath_neverReturnsAPathStillInUse() {
        // Re-saving the same picture (no new upload) must not delete the image it still points at.
        assertEquals(
            null,
            ProfilePhotoAudit.supersededProfilePhotoPath(
                uid = "u1",
                previous = savedProfile(),
                newStoragePaths = listOf(canonicalPath),
                newUrls = listOf(canonicalUrl)
            )
        )
        assertEquals(
            null,
            ProfilePhotoAudit.supersededProfilePhotoPath(
                uid = "u1",
                previous = savedProfile(),
                newStoragePaths = emptyList(),
                newUrls = emptyList()
            )
        )
    }

    @Test
    fun supersededPath_ignoresLegacyGalleriesAndForeignPaths() {
        val legacy = savedProfile().copy(
            profilePhotos = listOf(canonicalUrl, "https://res.cloudinary.com/q5ytyqgf/image/upload/v1/kindred/profile_pictures/u1/old"),
            photoStoragePaths = listOf(canonicalPath, "profile_pictures/u1/old.jpg")
        )
        assertEquals(
            null,
            ProfilePhotoAudit.supersededProfilePhotoPath("u1", legacy, listOf("profile_pictures/u1/new.jpg"), emptyList())
        )

        val foreign = savedProfile().copy(photoStoragePath = "profile_pictures/u2/avatar.jpg")
        assertEquals(
            null,
            ProfilePhotoAudit.supersededProfilePhotoPath("u1", foreign, listOf("profile_pictures/u1/new.jpg"), emptyList())
        )
        assertEquals(
            null,
            ProfilePhotoAudit.supersededProfilePhotoPath("u1", null, listOf("profile_pictures/u1/new.jpg"), emptyList())
        )
    }

    @Test
    fun activeStoragePath_resolvesLegacyArrayShapeForExplicitRemoval() {
        assertEquals(canonicalPath, ProfilePhotoAudit.activeStoragePath(savedProfile()))

        // photoDataUrl already gone, picture only present in the legacy array shape.
        val legacyOnly = PublicProfile(
            userId = "u1",
            profilePhotos = listOf(canonicalUrl),
            photoStoragePaths = listOf(canonicalPath)
        )
        assertEquals(canonicalPath, ProfilePhotoAudit.activeStoragePath(legacyOnly))
        assertEquals(null, ProfilePhotoAudit.activeStoragePath(PublicProfile(userId = "u1")))
        assertEquals(null, ProfilePhotoAudit.activeStoragePath(null))
    }

    @Test
    fun privateOrExpiringWorkerUrlIsNeverChosenOverCanonicalUrl() {
        val leaked = "https://kindred-media-api.example.workers.dev/media/private/users/u1/chat_media/x.jpg"
        val profile = savedProfile().copy(profilePhotos = listOf(leaked, canonicalUrl))
        assertEquals(canonicalUrl, profile.activeProfilePhotoUrl())
        assertNull(ProfilePhotoAudit.photosToPersist(emptyList(), PublicProfile(userId = "u4", photoDataUrl = leaked)).firstOrNull())
    }
}
