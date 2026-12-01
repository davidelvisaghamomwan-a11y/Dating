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

    fun seenIds(context: Context, userId: String): Set<String> {
        if (userId.isBlank()) return emptySet()
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(prefsKey(userId), emptySet())
            ?.toSet()
            .orEmpty()
    }

    /**
     * Records exactly the activity ids present on the last Activity visit. The stored set is
     * replaced rather than merged so it always mirrors the list the member actually saw: a cap
     * would eventually evict ids that are still listed and make read notifications unread again.
     */
    fun markSeen(context: Context, userId: String, activityIds: Collection<String>) {
        if (userId.isBlank()) return
        val idsPresent = activityIds.filter { it.isNotBlank() }.toSet()
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(prefsKey(userId), idsPresent)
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
