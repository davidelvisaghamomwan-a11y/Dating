package com.example.util

import android.content.Context
import com.example.model.SocialActivityItem

/**
 * Remembers which activity notifications each account has already seen and turns that into the
 * badge shown on the Activity tab.
 *
 * Seen ids are persisted per user because the previous counter lived only in memory: every cold
 * start reset it, so already-read notifications showed up as unread again on the next launch.
 */
object ActivityBadge {
    private const val PREFS_NAME = "kindred_activity_badge"
    private const val MAX_REMEMBERED_IDS = 500

    fun seenIds(context: Context, userId: String): Set<String> {
        if (userId.isBlank()) return emptySet()
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(prefsKey(userId), emptySet())
            ?.toSet()
            .orEmpty()
    }

    fun markSeen(context: Context, userId: String, activityIds: Collection<String>) {
        val newIds = activityIds.filter { it.isNotBlank() }
        if (userId.isBlank() || newIds.isEmpty()) return
        // Keep the most recently seen ids so the stored set cannot grow without bound.
        val bounded = (seenIds(context, userId) + newIds).toList()
            .takeLast(MAX_REMEMBERED_IDS)
            .toSet()
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(prefsKey(userId), bounded)
            .apply()
    }

    /**
     * Badge for the Activity tab: the larger of unread moderation notices (whose read flag lives
     * server-side) and social activity this account has never opened.
     */
    fun badgeCount(
        activities: List<SocialActivityItem>,
        seenIds: Set<String>,
        unreadModerationNoticeCount: Int
    ): Int {
        val unseenSocial = activities.count { item ->
            item.id !in seenIds &&
                (item !is SocialActivityItem.ModerationRemoval || !item.notice.read)
        }
        return maxOf(unreadModerationNoticeCount, unseenSocial)
    }

    private fun prefsKey(userId: String) = "seen_activity_ids_$userId"
}
