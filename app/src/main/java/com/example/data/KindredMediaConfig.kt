package com.example.data

import com.example.BuildConfig

/**
 * Non-secret configuration and URL classification helpers for Kindred's hybrid
 * Cloudflare Worker + R2 + Cloudinary media architecture.
 *
 * No Cloudflare API tokens, R2 credentials, signing keys, or Cloudinary secrets
 * are ever stored in the Android application.
 */
object KindredMediaConfig {

    const val PLACEHOLDER_WORKER_BASE_URL = "https://kindred-media-api.YOUR_SUBDOMAIN.workers.dev"

    /**
     * Returns the configured Cloudflare Worker base URL without trailing slash.
     * Configured at build time via `KINDRED_MEDIA_API_BASE_URL` in `gradle.properties`
     * or `-PKINDRED_MEDIA_API_BASE_URL=...`.
     */
    fun defaultBaseUrl(): String =
        BuildConfig.MEDIA_API_BASE_URL.trim().trimEnd('/')

    /**
     * Returns true only when [rawBaseUrl] is a valid HTTP(S) URL that has replaced
     * the placeholder subdomain.
     */
    fun isConfiguredWorkerUrl(rawBaseUrl: String = defaultBaseUrl()): Boolean {
        val clean = rawBaseUrl.trim().trimEnd('/')
        if (clean.isBlank()) return false
        if (!clean.startsWith("https://", ignoreCase = true) &&
            !clean.startsWith("http://", ignoreCase = true)
        ) {
            return false
        }
        if (clean.contains("YOUR_SUBDOMAIN", ignoreCase = true) ||
            clean.contains("PLACEHOLDER", ignoreCase = true) ||
            clean.contains("<") ||
            clean.contains(">")
        ) {
            return false
        }
        val host = clean.substringAfter("://").substringBefore("/").substringBefore(":")
        return host.isNotBlank() && host.contains(".")
    }

    fun buildEndpoint(baseUrl: String, relativePath: String): String {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val cleanPath = relativePath.trim().trimStart('/')
        return "$cleanBase/$cleanPath"
    }

    fun isPrivateMediaUrl(url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        return clean.contains("/media/private/", ignoreCase = true)
    }

    fun isWorkerPublicMediaUrl(url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        return clean.contains("/media/public/", ignoreCase = true)
    }

    fun isCloudinaryDeliveryUrl(url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        return clean.startsWith("https://res.cloudinary.com/", ignoreCase = true) ||
            clean.startsWith("http://res.cloudinary.com/", ignoreCase = true)
    }

    fun isValidStoragePath(path: String?): Boolean {
        val clean = path?.trim()?.trimStart('/').orEmpty()
        return clean.startsWith("users/") || clean.startsWith("profile_pictures/")
    }

    fun isOwnedStoragePath(uid: String, path: String?): Boolean {
        val cleanUid = uid.trim()
        val cleanPath = path?.trim()?.trimStart('/').orEmpty()
        if (cleanUid.isBlank() || cleanPath.isBlank()) return false
        return cleanPath.startsWith("users/$cleanUid/") ||
            cleanPath.startsWith("profile_pictures/$cleanUid/")
    }

    /**
     * Derives a smaller responsive image variant for an already-public Cloudinary image URL.
     * Private media URLs and non-Cloudinary URLs are returned completely untouched.
     */
    fun deriveCloudinaryImageVariant(url: String?, maxWidth: Int = 480): String? {
        val clean = url?.trim().orEmpty()
        if (clean.isBlank() || isPrivateMediaUrl(clean) || !isCloudinaryDeliveryUrl(clean)) {
            return null
        }
        val marker = "/image/upload/"
        val idx = clean.indexOf(marker, ignoreCase = true)
        if (idx < 0) return clean
        val prefix = clean.substring(0, idx + marker.length)
        val remainder = clean.substring(idx + marker.length)
        val segments = remainder.split("/").toMutableList()
        val targetTransform = "f_auto,q_auto,c_limit,w_${maxWidth.coerceIn(120, 1440)}"
        if (segments.isNotEmpty() && segments.first().contains(",") && !segments.first().startsWith("v")) {
            segments[0] = targetTransform
        } else {
            segments.add(0, targetTransform)
        }
        return prefix + segments.joinToString("/")
    }

    /**
     * Returns an optimized Cloudinary delivery URL for public images, while leaving
     * private Worker URLs, inline data URLs, and non-Cloudinary URLs untouched.
     */
    fun optimizedImageModel(url: String?, maxWidth: Int = 720): String? {
        val clean = url?.trim().orEmpty()
        if (clean.isBlank()) return null
        if (isPrivateMediaUrl(clean) || !isCloudinaryDeliveryUrl(clean)) {
            return clean
        }
        return deriveCloudinaryImageVariant(clean, maxWidth = maxWidth) ?: clean
    }
}
