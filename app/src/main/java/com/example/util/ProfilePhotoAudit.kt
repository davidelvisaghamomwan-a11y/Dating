package com.example.util

import com.example.data.KindredMediaConfig
import com.example.model.PublicProfile
import org.json.JSONArray
import org.json.JSONObject

data class ProfilePhotoAuditReport(
    val userId: String,
    val rawPhotoDataUrl: String?,
    val rawPhotoStoragePath: String?,
    val rawProfilePhotosCount: Int,
    val rawPhotoStoragePathsCount: Int,
    val activePhotoUrl: String?,
    val activeStoragePath: String?,
    val legacyExtraGalleryPhotos: List<String>,
    val staleFirebaseStorageUrls: List<String>,
    val privateLeakedUrls: List<String>,
    val malformedOrBlankEntries: List<String>,
    val duplicateUrls: List<String>,
    val orphanedStoragePaths: List<String>,
    val safeToRemoveFromFirestoreArrays: List<String>,
    val needsFirestoreCleanup: Boolean
) {
    fun toBackupJson(timestampIso: String): String {
        val root = JSONObject()
        root.put("backedUpAt", timestampIso)
        root.put("userId", userId)
        root.put("photoDataUrl", rawPhotoDataUrl ?: JSONObject.NULL)
        root.put("photoStoragePath", rawPhotoStoragePath ?: JSONObject.NULL)
        root.put("activePhotoUrl", activePhotoUrl ?: JSONObject.NULL)
        root.put("activeStoragePath", activeStoragePath ?: JSONObject.NULL)
        root.put("rawProfilePhotosCount", rawProfilePhotosCount)
        root.put("rawPhotoStoragePathsCount", rawPhotoStoragePathsCount)
        root.put("legacyExtraGalleryPhotos", JSONArray(legacyExtraGalleryPhotos))
        root.put("staleFirebaseStorageUrls", JSONArray(staleFirebaseStorageUrls))
        root.put("privateLeakedUrls", JSONArray(privateLeakedUrls))
        root.put("malformedOrBlankEntries", JSONArray(malformedOrBlankEntries))
        root.put("duplicateUrls", JSONArray(duplicateUrls))
        root.put("orphanedStoragePaths", JSONArray(orphanedStoragePaths))
        root.put("safeToRemoveFromFirestoreArrays", JSONArray(safeToRemoveFromFirestoreArrays))
        return root.toString(2)
    }
}

/**
 * Auditing and active-photo resolution utilities for migrating Kindred off
 * the legacy multi-photo dating-app model (up to 12 photos in `profilePhotos`)
 * to Kindred's single active profile picture social model.
 */
object ProfilePhotoAudit {

    private val DATA_IMAGE_REGEX = Regex(
        pattern = "^data:image/[a-zA-Z0-9+.-]+;base64,[A-Za-z0-9+/=\\r\\n]+$",
        option = RegexOption.IGNORE_CASE
    )

    fun isLegacyFirebaseStorageUrl(raw: String?): Boolean {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return false
        return clean.startsWith("gs://", ignoreCase = true) ||
            clean.contains("firebasestorage.googleapis.com", ignoreCase = true) ||
            clean.contains(".firebasestorage.app", ignoreCase = true)
    }

    fun isMalformedOrUnusablePhotoRef(raw: String?): Boolean {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return true
        if (clean.startsWith("gs://", ignoreCase = true)) return true
        if (KindredMediaConfig.isPrivateMediaUrl(clean)) return true
        if (clean.startsWith("http://", ignoreCase = true) ||
            clean.startsWith("https://", ignoreCase = true)
        ) {
            val host = clean.substringAfter("://").substringBefore("/").substringBefore(":")
            return host.isBlank() || !host.contains(".")
        }
        if (clean.startsWith("data:", ignoreCase = true)) {
            val base64 = clean.substringAfter("base64,", "")
            return !DATA_IMAGE_REGEX.matches(clean) || base64.length < 16
        }
        return true
    }

    fun isRenderablePublicProfilePhoto(raw: String?): Boolean {
        return !isMalformedOrUnusablePhotoRef(raw)
    }

    /**
     * Resolves the single currently active profile photo for [profile].
     * Prefers [PublicProfile.photoDataUrl] when valid, preferring non-Firebase-Storage
     * URLs first and never rejecting an otherwise valid user avatar if it is the only photo.
     */
    fun resolveActiveProfilePhoto(profile: PublicProfile): String? {
        val primary = profile.photoDataUrl?.trim()?.takeIf { isRenderablePublicProfilePhoto(it) }
        if (primary != null && !isLegacyFirebaseStorageUrl(primary)) {
            return primary
        }
        val preferredFromList = profile.profilePhotos
            .asSequence()
            .map { it.trim() }
            .firstOrNull { isRenderablePublicProfilePhoto(it) && !isLegacyFirebaseStorageUrl(it) }
        if (preferredFromList != null) {
            return preferredFromList
        }
        if (primary != null) return primary
        return profile.profilePhotos
            .asSequence()
            .map { it.trim() }
            .firstOrNull { isRenderablePublicProfilePhoto(it) }
    }

    /**
     * Returns either 0 or 1 active, valid profile photo URL.
     * Prevents legacy dating-app gallery arrays from inflating photo/post counts.
     */
    fun activeProfilePhotos(profile: PublicProfile): List<String> =
        listOfNotNull(resolveActiveProfilePhoto(profile))

    /**
     * Resolves the photo list to persist for a profile save.
     *
     * A save that supplies no photo must never erase a photo the account already has: screens can
     * briefly hold an unresolved/empty profile (first snapshot, transient stream error, refresh),
     * and an empty list from such a state is not a user decision to remove the picture. Only an
     * explicit removal ([shouldEraseStoredPhoto]) may clear the stored photo.
     */
    fun photosToPersist(incoming: List<String>, existing: PublicProfile?): List<String> {
        val cleaned = incoming
            .map { it.trim() }
            .filter { it.isNotBlank() && isRenderablePublicProfilePhoto(it) }
            .distinct()
        if (cleaned.isNotEmpty()) {
            // Single-photo editors update the avatar; they are not an instruction to erase
            // the rest of the user's legacy album.
            if (cleaned.size == 1 && existing != null) {
                return (cleaned + existing.galleryProfilePhotosForAudit().filterNot { it == cleaned.first() })
                    .distinct()
                    .take(com.example.model.KindredConstants.MAX_PROFILE_PHOTOS)
            }
            return cleaned.take(com.example.model.KindredConstants.MAX_PROFILE_PHOTOS)
        }
        val active = existing?.let { resolveActiveProfilePhoto(it) } ?: return emptyList()
        return (listOf(active) + existing.galleryProfilePhotosForAudit().filterNot { it == active })
            .distinct()
            .take(com.example.model.KindredConstants.MAX_PROFILE_PHOTOS)
    }

    private fun PublicProfile.galleryProfilePhotosForAudit(): List<String> =
        (listOfNotNull(photoDataUrl) + profilePhotos)
            .map { it.trim() }
            .filter { isRenderablePublicProfilePhoto(it) }
            .distinct()
            .take(com.example.model.KindredConstants.MAX_PROFILE_PHOTOS)

    /**
     * True only when the user explicitly removed the picture and no replacement was supplied.
     * Transient failures, empty lists and unresolved profiles never satisfy this.
     */
    fun shouldEraseStoredPhoto(resolvedNewPhoto: String?, clearRequested: Boolean): Boolean =
        resolvedNewPhoto == null && clearRequested

    /**
     * Storage path of the previous active picture that may be deleted after a successful save.
     *
     * Returns null when nothing may be deleted: no previous profile, a legacy multi-photo gallery,
     * no owned path, or a path still referenced by the newly saved set. The newly saved paths are
     * never returned, so a replacement can only remove the image it superseded.
     */
    fun supersededProfilePhotoPath(
        uid: String,
        previous: PublicProfile?,
        newStoragePaths: List<String>,
        newUrls: List<String>
    ): String? {
        if (previous == null) return null
        if (previous.profilePhotos.size > 1 || previous.photoStoragePaths.size > 1) return null
        val previousPath = previous.photoStoragePath?.trim()?.takeIf { it.isNotBlank() }
            ?: previous.photoStoragePaths.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        if (!KindredMediaConfig.isOwnedStoragePath(uid, previousPath)) return null
        val keepPaths = newStoragePaths.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val keepUrls = newUrls.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        // A save that stored no picture at all is not a replacement: never treat it as permission
        // to delete the image that is still referenced.
        if (keepPaths.isEmpty() && keepUrls.isEmpty()) return null
        if (previousPath in keepPaths || previousPath in keepUrls) return null
        return previousPath
    }

    /** Storage path that backs the currently active picture (used when the user removes it). */
    fun activeStoragePath(profile: PublicProfile?): String? =
        profile?.let { audit(it).activeStoragePath?.trim()?.takeIf { path -> path.isNotBlank() } }

    /**
     * Automatic cleanup is safe only when there are no additional renderable gallery images.
     * A valid non-active URL is an album photo, not an obsolete avatar, and must remain stored.
     */
    fun canSafelyNormalizePhotoReferences(report: ProfilePhotoAuditReport): Boolean =
        report.activePhotoUrl != null &&
            report.legacyExtraGalleryPhotos.isEmpty() &&
            report.staleFirebaseStorageUrls.isEmpty()

    fun audit(profile: PublicProfile): ProfilePhotoAuditReport {
        val activeUrl = resolveActiveProfilePhoto(profile)

        val urlToPath = linkedMapOf<String, String>()
        val rawPrimaryUrl = profile.photoDataUrl?.trim().orEmpty()
        val rawPrimaryPath = profile.photoStoragePath?.trim().orEmpty()
        if (rawPrimaryUrl.isNotBlank() && KindredMediaConfig.isValidStoragePath(rawPrimaryPath)) {
            urlToPath[rawPrimaryUrl] = rawPrimaryPath
        }
        profile.profilePhotos.forEachIndexed { idx, raw ->
            val url = raw.trim()
            val path = profile.photoStoragePaths.getOrNull(idx)?.trim().orEmpty()
            if (url.isNotBlank() && KindredMediaConfig.isValidStoragePath(path) && url !in urlToPath) {
                urlToPath[url] = path
            }
        }

        val activePath = activeUrl?.let { urlToPath[it] }
            ?: rawPrimaryPath.takeIf { KindredMediaConfig.isValidStoragePath(it) }

        val seenUrls = linkedSetOf<String>()
        val duplicates = mutableListOf<String>()
        val staleFirebase = mutableListOf<String>()
        val privateLeaked = mutableListOf<String>()
        val malformed = mutableListOf<String>()
        val legacyExtra = mutableListOf<String>()
        val safeToRemove = mutableListOf<String>()

        val orderedRefs = buildList {
            profile.photoDataUrl?.let { add(it) }
            addAll(profile.profilePhotos)
        }

        orderedRefs.forEach { raw ->
            val clean = raw.trim()
            val isDuplicate = clean.isNotBlank() && !seenUrls.add(clean)
            if (isDuplicate) {
                duplicates += clean
                if (clean != activeUrl) safeToRemove += clean
                return@forEach
            }
            when {
                clean.isBlank() || clean.startsWith("gs://", ignoreCase = true) -> {
                    malformed += raw
                    safeToRemove += raw
                }
                KindredMediaConfig.isPrivateMediaUrl(clean) -> {
                    privateLeaked += clean
                    safeToRemove += clean
                }
                isMalformedOrUnusablePhotoRef(clean) -> {
                    malformed += raw
                    safeToRemove += raw
                }
                clean != activeUrl && isLegacyFirebaseStorageUrl(clean) -> {
                    // A legacy Firebase URL may still be a live album image. Preserve its reference.
                    staleFirebase += clean
                }
                clean != activeUrl -> {
                    // Valid additional URLs are gallery photos, not cleanup candidates.
                    legacyExtra += clean
                }
            }
        }

        val orphanedPaths = buildList {
            profile.photoStoragePath?.trim()?.takeIf {
                it.isNotBlank() && it != activePath
            }?.let { add(it) }
            profile.photoStoragePaths.forEach { rawPath ->
                val p = rawPath.trim()
                if (p.isNotBlank() && p != activePath) {
                    add(p)
                } else if (p.isBlank() && profile.photoStoragePaths.size > 1) {
                    add(p)
                }
            }
        }.distinct()

        val expectedPhotos = listOfNotNull(activeUrl)
        val expectedPaths = listOfNotNull(activePath)
        val trimmedStoredPhotos = profile.profilePhotos.map { it.trim() }
        val trimmedStoredPaths = profile.photoStoragePaths.map { it.trim() }

        val needsCleanup = safeToRemove.isNotEmpty() ||
            orphanedPaths.isNotEmpty() ||
            trimmedStoredPhotos != expectedPhotos ||
            trimmedStoredPaths != expectedPaths ||
            (activeUrl != null && rawPrimaryUrl != activeUrl) ||
            (activePath != null && rawPrimaryPath != activePath)

        return ProfilePhotoAuditReport(
            userId = profile.userId,
            rawPhotoDataUrl = profile.photoDataUrl,
            rawPhotoStoragePath = profile.photoStoragePath,
            rawProfilePhotosCount = profile.profilePhotos.size,
            rawPhotoStoragePathsCount = profile.photoStoragePaths.size,
            activePhotoUrl = activeUrl,
            activeStoragePath = activePath,
            legacyExtraGalleryPhotos = legacyExtra,
            staleFirebaseStorageUrls = staleFirebase,
            privateLeakedUrls = privateLeaked,
            malformedOrBlankEntries = malformed,
            duplicateUrls = duplicates,
            orphanedStoragePaths = orphanedPaths,
            safeToRemoveFromFirestoreArrays = safeToRemove.distinct(),
            needsFirestoreCleanup = needsCleanup
        )
    }
}
