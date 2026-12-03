package com.example

import com.example.model.KindredConstants
import com.example.model.PublicProfile
import com.example.ui.screens.profileGalleryPhotos
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileGalleryPhotosTest {

    /** A data URL that passes the photo-validity check. [n] makes each one distinct. */
    private fun img(n: Int) = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAA$n"

    @Test
    fun galleryShowsEveryUploadedPhotoWithPrimaryFirst() {
        val profile = PublicProfile(
            userId = "u_other",
            photoDataUrl = img(1),
            profilePhotos = listOf(img(2), img(3))
        )

        assertEquals(listOf(img(1), img(2), img(3)), profileGalleryPhotos(profile))
    }

    @Test
    fun galleryIncludesAdditionalPhotosWhenThereIsNoSeparatePrimary() {
        val profile = PublicProfile(userId = "u_other", profilePhotos = listOf(img(4), img(5)))

        assertEquals(listOf(img(4), img(5)), profileGalleryPhotos(profile))
    }

    @Test
    fun galleryDropsMalformedAndUnusableReferences() {
        val profile = PublicProfile(
            userId = "u_other",
            photoDataUrl = img(1),
            profilePhotos = listOf(
                "not a url",
                "data:image/png;base64,short",
                "https://nodot/photo.jpg",
                img(2)
            )
        )

        assertEquals(listOf(img(1), img(2)), profileGalleryPhotos(profile))
    }

    @Test
    fun galleryRemovesDuplicatePhotos() {
        val profile = PublicProfile(
            userId = "u_other",
            photoDataUrl = img(1),
            profilePhotos = listOf(img(1), img(2), img(2))
        )

        assertEquals(listOf(img(1), img(2)), profileGalleryPhotos(profile))
    }

    @Test
    fun galleryIsCappedAtTheMaximumProfilePhotoCount() {
        val many = (1..KindredConstants.MAX_PROFILE_PHOTOS + 5).map { img(it) }
        val profile = PublicProfile(userId = "u_other", photoDataUrl = many.first(), profilePhotos = many.drop(1))

        assertEquals(KindredConstants.MAX_PROFILE_PHOTOS, profileGalleryPhotos(profile).size)
    }

    private val cloudinary = "https://res.cloudinary.com/demo-cloud/image/upload/v1700000000/kindred/photo-a.jpg"
    private val cloudinaryTwo = "https://res.cloudinary.com/demo-cloud/image/upload/v1700000001/kindred/photo-b.jpg"
    private val workerPublic = "https://kindred-media-api.example.workers.dev/media/public/abc123.jpg"
    private val workerPublicTwo = "https://kindred-media-api.example.workers.dev/media/public/def456.jpg"
    private val firebaseStorage =
        "https://firebasestorage.googleapis.com/v0/b/kindred.appspot.com/o/users%2Fu_other%2Fphoto.jpg?alt=media"
    private val firebaseStorageApp =
        "https://kindred-app.firebasestorage.app/users/u_other/photo.jpg"
    private val gsReference = "gs://kindred-app.appspot.com/users/u_other/photo.jpg"
    private val workerPrivate = "https://kindred-media-api.example.workers.dev/media/private/secret.jpg"

    @Test
    fun cloudinaryDeliveryUrlsAreIncluded() {
        val profile = PublicProfile(userId = "u_other", photoDataUrl = cloudinary, profilePhotos = listOf(cloudinaryTwo))

        assertEquals(listOf(cloudinary, cloudinaryTwo), profileGalleryPhotos(profile))
    }

    @Test
    fun cloudflarePublicMediaUrlsAreIncluded() {
        val profile = PublicProfile(userId = "u_other", photoDataUrl = workerPublic, profilePhotos = listOf(workerPublicTwo))

        assertEquals(listOf(workerPublic, workerPublicTwo), profileGalleryPhotos(profile))
    }

    @Test
    fun legacyFirebaseStorageGoogleapisUrlsAreExcluded() {
        val profile = PublicProfile(userId = "u_other", profilePhotos = listOf(firebaseStorage, cloudinary))

        assertEquals(listOf(cloudinary), profileGalleryPhotos(profile))
    }

    @Test
    fun legacyFirebaseStorageAppUrlsAreExcluded() {
        val profile = PublicProfile(userId = "u_other", profilePhotos = listOf(firebaseStorageApp, workerPublic))

        assertEquals(listOf(workerPublic), profileGalleryPhotos(profile))
    }

    @Test
    fun gsReferencesAreExcluded() {
        val profile = PublicProfile(userId = "u_other", photoDataUrl = gsReference, profilePhotos = listOf(cloudinary))

        assertEquals(listOf(cloudinary), profileGalleryPhotos(profile))
    }

    @Test
    fun privateWorkerMediaIsExcluded() {
        val profile = PublicProfile(userId = "u_other", profilePhotos = listOf(workerPrivate, workerPublic))

        assertEquals(listOf(workerPublic), profileGalleryPhotos(profile))
    }

    @Test
    fun mixedListKeepsOnlySupportedFormatsInOrder() {
        val profile = PublicProfile(
            userId = "u_other",
            photoDataUrl = firebaseStorage,
            profilePhotos = listOf(img(1), gsReference, cloudinary, firebaseStorageApp, workerPublic, workerPrivate, cloudinaryTwo)
        )

        assertEquals(listOf(img(1), cloudinary, workerPublic, cloudinaryTwo), profileGalleryPhotos(profile))
    }

    @Test
    fun activeAvatarCountIsUnchangedByTheGalleryFix() {
        // Profile-photo counts and stats still use the single active avatar; only the gallery changed.
        val profile = PublicProfile(
            userId = "u_other",
            photoDataUrl = img(1),
            profilePhotos = listOf(img(2), img(3))
        )

        assertEquals(1, profile.activeProfilePhotos().size)
    }
}
