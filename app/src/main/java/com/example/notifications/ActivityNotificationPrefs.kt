package com.example.notifications

import android.content.Context

/**
 * Local persistent store for Activity notification seen & dismissed states, keyed per user ID.
 * Ensures the top-bar notification badge stays cleared and tapped/cleared items remain hidden
 * immediately across app restarts, even before Firestore listeners or offline writes settle.
 */
object ActivityNotificationPrefs {
    private const val PREFS_NAME = "kindred_activity_notifications"
    private const val KEY_SEEN_PREFIX = "seen_ids_"
    private const val KEY_DISMISSED_PREFIX = "dismissed_ids_"
    private const val MAX_STORED_IDS = 1500

    fun getSeenIds(context: Context, userId: String): Set<String> {
        val cleanUid = userId.trim()
        if (cleanUid.isBlank()) return emptySet()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet("$KEY_SEEN_PREFIX$cleanUid", null)?.toSet().orEmpty()
    }

    fun markSeen(context: Context, userId: String, activityIds: Collection<String>): Set<String> {
        val cleanUid = userId.trim()
        val cleanIds = activityIds.map { it.trim() }.filter { it.isNotBlank() }
        if (cleanUid.isBlank() || cleanIds.isEmpty()) return getSeenIds(context, cleanUid)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "$KEY_SEEN_PREFIX$cleanUid"
        val updated = mergeCapped(prefs.getStringSet(key, null), cleanIds)
        prefs.edit().putStringSet(key, updated).apply()
        return updated
    }

    fun getDismissedIds(context: Context, userId: String): Set<String> {
        val cleanUid = userId.trim()
        if (cleanUid.isBlank()) return emptySet()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet("$KEY_DISMISSED_PREFIX$cleanUid", null)?.toSet().orEmpty()
    }

    fun markDismissed(context: Context, userId: String, activityIds: Collection<String>): Set<String> {
        val cleanUid = userId.trim()
        val cleanIds = activityIds.map { it.trim() }.filter { it.isNotBlank() }
        if (cleanUid.isBlank() || cleanIds.isEmpty()) return getDismissedIds(context, cleanUid)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val dismissedKey = "$KEY_DISMISSED_PREFIX$cleanUid"
        val updatedDismissed = mergeCapped(prefs.getStringSet(dismissedKey, null), cleanIds)
        val seenKey = "$KEY_SEEN_PREFIX$cleanUid"
        val updatedSeen = mergeCapped(prefs.getStringSet(seenKey, null), cleanIds)
        prefs.edit()
            .putStringSet(dismissedKey, updatedDismissed)
            .putStringSet(seenKey, updatedSeen)
            .apply()
        return updatedDismissed
    }

    private fun mergeCapped(existing: Set<String>?, additions: Collection<String>): Set<String> {
        val merged = LinkedHashSet<String>()
        existing?.let { merged.addAll(it) }
        merged.addAll(additions)
        if (merged.size <= MAX_STORED_IDS) return merged
        return merged.toList().takeLast(MAX_STORED_IDS).toSet()
    }
}
