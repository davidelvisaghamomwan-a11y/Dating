package com.example.util

import android.content.Context
import com.example.data.KindredMediaConfig
import com.example.model.PublicProfile

/**
 * Rules that keep the active profile picture alive across selection, upload, Firestore writes,
 * observation, cleanup and restart.
 *
 * The permanent picture is always the Cloudinary delivery URL stored on `publicProfiles/{uid}`.
 * Temporary references (content://, file://, blob://) belong to a single picker session and must
 * never become the saved avatar, and a transient empty snapshot must never erase a picture that is
 * still saved.
 */
object ProfilePhotoPersistence {

    private const val PREFS_NAME = "kindred_profile_photo_cache"

    /** Picker-session references that die with the process or the grant. */
    fun isTemporaryLocalUri(raw: String?): Boolean {
        val clean = raw?.trim()?.lowercase().orEmpty()
        if (clean.isBlank()) return false
        return clean.startsWith("content://") ||
            clean.startsWith("file://") ||
            clean.startsWith("blob:") ||
            clean.startsWith("/data/") ||
            clean.startsWith("/storage/")
    }

    /** A URL that will still resolve after restart, logout and re-authentication. */
    fun isPermanentRemoteUrl(raw: String?): Boolean {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return false
        if (isTemporaryLocalUri(clean)) return false
        if (clean.startsWith("gs://", ignoreCase = true)) return false
        if (KindredMediaConfig.isPrivateMediaUrl(clean)) return false
        if (!clean.startsWith("https://", ignoreCase = true) &&
            !clean.startsWith("http://", ignoreCase = true)
        ) {
            return false
        }
        val host = clean.substringAfter("://").substringBefore("/").substringBefore(":")
        return host.isNotBlank() && host.contains(".")
    }

    fun permanentOrNull(raw: String?): String? =
        raw?.trim()?.takeIf { isPermanentRemoteUrl(it) }

    /**
     * Chooses the picture to render. A blank or temporary value never wins over a previously
     * confirmed permanent URL, so a slow/failed snapshot cannot blank the avatar.
     */
    fun resolveObservedPhoto(persisted: String?, lastKnownGood: String?): String? =
        permanentOrNull(persisted) ?: permanentOrNull(lastKnownGood)

    /** The permanent URL a profile currently represents (including the legacy array shape). */
    fun resolvePersistedUrl(profile: PublicProfile?, lastKnownGood: String? = null): String? {
        if (profile == null) return permanentOrNull(lastKnownGood)
        val active = ProfilePhotoAudit.resolveActiveProfilePhoto(profile)
        return resolveObservedPhoto(active, lastKnownGood)
    }

    /**
     * True only when deleting [candidatePath] cannot remove the picture the profile is using.
     * Used as the last gate before any cleanup deletes an uploaded object.
     */
    fun isSafeToDeletePath(
        uid: String,
        candidatePath: String?,
        current: PublicProfile?
    ): Boolean {
        val cleanUid = uid.trim()
        val candidate = candidatePath?.trim()?.trimStart('/').orEmpty()
        if (cleanUid.isBlank() || candidate.isBlank()) return false
        if (!KindredMediaConfig.isOwnedStoragePath(cleanUid, candidate)) return false
        if (current == null) return false

        val audit = ProfilePhotoAudit.audit(current)
        val activePath = audit.activeStoragePath?.trim()?.trimStart('/')
        if (!activePath.isNullOrBlank() && activePath == candidate) return false

        val referencedPaths = buildSet {
            current.photoStoragePath?.trim()?.takeIf { it.isNotBlank() }?.let { add(it.trimStart('/')) }
            current.photoStoragePaths.map { it.trim() }.filter { it.isNotBlank() }.forEach { add(it.trimStart('/')) }
        }
        if (candidate in referencedPaths) return false

        // The active photo URL may be mapped to this path only through the storage path arrays, but
        // an unresolvable audit (e.g. legacy shapes) must never authorise a delete.
        if (audit.activePhotoUrl == null) return false
        return true
    }

    const val FIELD_PHOTO_URL = "photoDataUrl"
    const val FIELD_STORAGE_PATH = "photoStoragePath"
    const val FIELD_PROFILE_PHOTOS = "profilePhotos"
    const val FIELD_STORAGE_PATHS = "photoStoragePaths"

    /**
     * The exact Firestore fields a successful profile-picture upload persists. Only a permanent
     * delivery URL and its owned storage path are ever written here — never a local URI or data URL.
     */
    fun firestorePhotoFields(
        downloadUrl: String,
        storagePath: String,
        galleryUrls: List<String>? = null,
        galleryStoragePaths: List<String>? = null
    ): Map<String, Any> {
        val permanent = permanentOrNull(downloadUrl)
            ?: throw IllegalArgumentException("Profile photo must be a permanent http(s) URL.")
        val path = storagePath.trim().trimStart('/')
        if (path.isNotBlank() && !KindredMediaConfig.isValidStoragePath(path)) {
            throw IllegalArgumentException("Profile photo storage path is not a media path.")
        }
        val galleryEntries = galleryUrls.orEmpty().mapIndexedNotNull { index, rawUrl ->
            permanentOrNull(rawUrl)?.let { url ->
                val galleryPath = galleryStoragePaths?.getOrNull(index)?.trim()?.trimStart('/')
                    ?.takeIf { it.isNotBlank() && KindredMediaConfig.isValidStoragePath(it) }.orEmpty()
                url to galleryPath
            }
        }
        val entries = (listOf(permanent to path) + galleryEntries)
            .distinctBy { it.first }
            .take(com.example.model.KindredConstants.MAX_PROFILE_PHOTOS)
        val urls = entries.map { it.first }
        val paths = entries.map { it.second }
        return buildMap {
            put(FIELD_PHOTO_URL, permanent)
            put(FIELD_PROFILE_PHOTOS, urls)
            put(FIELD_STORAGE_PATHS, paths)
            if (path.isNotBlank()) put(FIELD_STORAGE_PATH, path)
        }
    }

    /** Last confirmed permanent URL per account, used only until Firestore delivers its own. */
    class Cache(context: Context) {
        private val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        fun remember(userId: String, url: String?) {
            val uid = userId.trim()
            if (uid.isBlank()) return
            val permanent = permanentOrNull(url)
            if (permanent == null) {
                // Never overwrite a known-good URL with a temporary one.
                return
            }
            prefs.edit().putString(key(uid), permanent).apply()
        }

        fun lastKnown(userId: String): String? {
            val uid = userId.trim()
            if (uid.isBlank()) return null
            return permanentOrNull(prefs.getString(key(uid), null))
        }

        fun forget(userId: String) {
            val uid = userId.trim()
            if (uid.isBlank()) return
            prefs.edit().remove(key(uid)).apply()
        }

        private fun key(uid: String): String = "photo_$uid"
    }
}
