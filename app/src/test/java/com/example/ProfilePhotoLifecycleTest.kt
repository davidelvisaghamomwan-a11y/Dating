package com.example

import com.example.model.PublicProfile
import com.example.util.ProfilePhotoAudit
import com.example.util.ProfilePhotoPersistence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Regression tests for "profile picture disappears": only a permanent Cloudinary delivery URL is
 * ever persisted, the picture survives restart / logout / re-login, and cleanup can never delete the
 * currently active image.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProfilePhotoLifecycleTest {

    private val cloudinary =
        "https://res.cloudinary.com/q5ytyqgf/image/upload/f_auto,q_auto,c_limit,w_1440/kindred/profile_pictures/u1/profile_1700000000"
    private val storagePath = "profile_pictures/u1/profile_1700000000.jpg"

    private fun savedProfile(uid: String = "u1") = PublicProfile(
        userId = uid,
        displayName = "Ava",
        photoDataUrl = cloudinary,
        photoStoragePath = storagePath,
        profilePhotos = listOf(cloudinary),
        photoStoragePaths = listOf(storagePath)
    )

    // --- Permanence rules ----------------------------------------------------------------------

    @Test
    fun onlyPermanentHttpUrlsAreAccepted() {
        assertTrue(ProfilePhotoPersistence.isPermanentRemoteUrl(cloudinary))
        assertFalse(ProfilePhotoPersistence.isPermanentRemoteUrl("content://media/external/images/media/42"))
        assertFalse(ProfilePhotoPersistence.isPermanentRemoteUrl("file:///data/user/0/com.example/cache/pic.jpg"))
        assertFalse(ProfilePhotoPersistence.isPermanentRemoteUrl("/data/user/0/com.example/cache/pic.jpg"))
        assertFalse(ProfilePhotoPersistence.isPermanentRemoteUrl("blob:https://example.com/1"))
        assertFalse(ProfilePhotoPersistence.isPermanentRemoteUrl("gs://kindred.appspot.com/profile_pictures/u1/a.jpg"))
        assertFalse(ProfilePhotoPersistence.isPermanentRemoteUrl("data:image/jpeg;base64,AAAA"))
        assertFalse(ProfilePhotoPersistence.isPermanentRemoteUrl(" "))
        assertFalse(ProfilePhotoPersistence.isPermanentRemoteUrl(null))
    }

    @Test
    fun expiringPrivateWorkerUrlsAreNotPermanent() {
        val privateUrl = "https://kindred-media-api.example.workers.dev/media/private/users/u1/profile.jpg"
        assertFalse(ProfilePhotoPersistence.isPermanentRemoteUrl(privateUrl))
        assertNull(ProfilePhotoPersistence.permanentOrNull(privateUrl))
    }

    @Test
    fun blankOrTemporaryObservationNeverReplacesAConfirmedUrl() {
        assertEquals(cloudinary, ProfilePhotoPersistence.resolveObservedPhoto(null, cloudinary))
        assertEquals(cloudinary, ProfilePhotoPersistence.resolveObservedPhoto("", cloudinary))
        assertEquals(
            cloudinary,
            ProfilePhotoPersistence.resolveObservedPhoto("content://media/external/images/media/7", cloudinary)
        )
        assertEquals(cloudinary, ProfilePhotoPersistence.resolveObservedPhoto(cloudinary, "content://old"))
        assertNull(ProfilePhotoPersistence.resolveObservedPhoto(null, null))
    }

    @Test
    fun legacyArrayOnlyProfileStillResolvesItsPicture() {
        val legacy = PublicProfile(
            userId = "u1",
            profilePhotos = listOf(cloudinary),
            photoStoragePaths = listOf(storagePath)
        )
        assertEquals(cloudinary, ProfilePhotoPersistence.resolvePersistedUrl(legacy))
        assertEquals(cloudinary, ProfilePhotoPersistence.resolvePersistedUrl(legacy, null))
    }

    // --- Firestore persistence -----------------------------------------------------------------

    @Test
    fun persistedFieldsContainOnlyThePermanentUrlAndOwnedPath() {
        val fields = ProfilePhotoPersistence.firestorePhotoFields(cloudinary, storagePath)

        assertEquals(cloudinary, fields[ProfilePhotoPersistence.FIELD_PHOTO_URL])
        assertEquals(listOf(cloudinary), fields[ProfilePhotoPersistence.FIELD_PROFILE_PHOTOS])
        assertEquals(storagePath, fields[ProfilePhotoPersistence.FIELD_STORAGE_PATH])
        assertEquals(listOf(storagePath), fields[ProfilePhotoPersistence.FIELD_STORAGE_PATHS])
        assertEquals(4, fields.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun persistingATemporaryReferenceIsRejected() {
        ProfilePhotoPersistence.firestorePhotoFields(
            "content://media/external/images/media/42",
            storagePath
        )
    }

    @Test
    fun uploadedPictureIsRestoredAfterAppRestart() {
        // What a successful upload leaves in Firestore, rebuilt on a cold start.
        val fields = ProfilePhotoPersistence.firestorePhotoFields(cloudinary, storagePath)
        val restored = PublicProfile(
            userId = "u1",
            displayName = "Ava",
            photoDataUrl = fields[ProfilePhotoPersistence.FIELD_PHOTO_URL] as String,
            photoStoragePath = fields[ProfilePhotoPersistence.FIELD_STORAGE_PATH] as String,
            profilePhotos = fields[ProfilePhotoPersistence.FIELD_PROFILE_PHOTOS] as List<String>,
            photoStoragePaths = fields[ProfilePhotoPersistence.FIELD_STORAGE_PATHS] as List<String>
        )

        assertEquals(cloudinary, ProfilePhotoPersistence.resolvePersistedUrl(restored))
        assertEquals(cloudinary, restored.activeProfilePhotoUrl())
        assertFalse(restored.auditProfilePhotos().needsFirestoreCleanup)
    }

    @Test
    fun lastKnownPhotoCacheSurvivesRestartAndIsPerAccount() {
        val firstSession = ProfilePhotoPersistence.Cache(RuntimeEnvironment.getApplication())
        firstSession.remember("u1", cloudinary)

        // A new ViewModel/process reads the same store.
        val secondSession = ProfilePhotoPersistence.Cache(RuntimeEnvironment.getApplication())
        assertEquals(cloudinary, secondSession.lastKnown("u1"))
        // Logout then login as another account never inherits the previous avatar.
        assertNull(secondSession.lastKnown("u2"))

        secondSession.forget("u1")
        assertNull(secondSession.lastKnown("u1"))
    }

    @Test
    fun cacheNeverStoresATemporaryReference() {
        val session = ProfilePhotoPersistence.Cache(RuntimeEnvironment.getApplication())
        session.remember("u1", cloudinary)
        session.remember("u1", "content://media/external/images/media/9")
        session.remember("u1", "file:///tmp/local.jpg")

        assertEquals(cloudinary, session.lastKnown("u1"))
    }

    @Test
    fun slowFirstSnapshotFallsBackToTheCachedPermanentUrl() {
        val cached = ProfilePhotoPersistence.permanentOrNull(cloudinary)
        val emptySnapshot = PublicProfile(userId = "u1", photoDataUrl = null)

        assertEquals(
            cloudinary,
            ProfilePhotoPersistence.resolvePersistedUrl(emptySnapshot, cached)
        )
    }

    // --- Cleanup safety ------------------------------------------------------------------------

    @Test
    fun activeProfileImageIsNeverDeletable() {
        val profile = savedProfile()
        assertFalse(ProfilePhotoPersistence.isSafeToDeletePath("u1", storagePath, profile))
        assertFalse(ProfilePhotoPersistence.isSafeToDeletePath("u2", storagePath, profile))
        assertFalse(ProfilePhotoPersistence.isSafeToDeletePath("u1", storagePath, null))
        assertFalse(ProfilePhotoPersistence.isSafeToDeletePath("u1", " ", profile))
    }

    @Test
    fun replacementDeletesOnlyTheSupersededImage() {
        val newUrl =
            "https://res.cloudinary.com/q5ytyqgf/image/upload/f_auto,q_auto,c_limit,w_1440/kindred/profile_pictures/u1/profile_1800000000"
        val newPath = "profile_pictures/u1/profile_1800000000.jpg"

        assertEquals(
            storagePath,
            ProfilePhotoAudit.supersededProfilePhotoPath(
                uid = "u1",
                previous = savedProfile(),
                newStoragePaths = listOf(newPath),
                newUrls = listOf(newUrl)
            )
        )

        val afterReplace = savedProfile().copy(
            photoDataUrl = newUrl,
            photoStoragePath = newPath,
            profilePhotos = listOf(newUrl),
            photoStoragePaths = listOf(newPath)
        )
        // The old object is safe to delete, the new active one is not.
        assertTrue(ProfilePhotoPersistence.isSafeToDeletePath("u1", storagePath, afterReplace))
        assertFalse(ProfilePhotoPersistence.isSafeToDeletePath("u1", newPath, afterReplace))
        assertEquals(listOf(newUrl), afterReplace.activeProfilePhotos())
    }

    @Test
    fun reSavingTheSamePictureNeverAuthorisesADelete() {
        assertNull(
            ProfilePhotoAudit.supersededProfilePhotoPath(
                uid = "u1",
                previous = savedProfile(),
                newStoragePaths = listOf(storagePath),
                newUrls = listOf(cloudinary)
            )
        )
        assertFalse(ProfilePhotoPersistence.isSafeToDeletePath("u1", storagePath, savedProfile()))
    }

    @Test
    fun aSaveWithoutANewPhotoKeepsTheStoredPictureAndDeletesNothing() {
        val photos = ProfilePhotoAudit.photosToPersist(emptyList(), savedProfile())
        assertEquals(listOf(cloudinary), photos)
        assertNull(
            ProfilePhotoAudit.supersededProfilePhotoPath(
                uid = "u1",
                previous = savedProfile(),
                newStoragePaths = emptyList(),
                newUrls = emptyList()
            )
        )
    }
}
