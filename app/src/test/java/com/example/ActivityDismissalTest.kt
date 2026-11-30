package com.example

import com.example.model.FeedPost
import com.example.model.ModerationNoticeRecord
import com.example.model.SocialActivityItem
import com.example.model.filterOutDismissedActivity
import org.junit.Assert.assertEquals
import org.junit.Test

class ActivityDismissalTest {

    private fun postLike(id: String) = SocialActivityItem.PostLike(
        id = id,
        timestampMs = 0L,
        actorUid = "liker_uid",
        actorName = "Liker",
        actorPhoto = null,
        post = FeedPost(id = "post_1")
    )

    private fun moderationRemoval(id: String) = SocialActivityItem.ModerationRemoval(
        id = id,
        timestampMs = 0L,
        actorUid = "moderator_uid",
        actorName = "Kindred Moderation",
        actorPhoto = null,
        notice = ModerationNoticeRecord(id = "notice_1", reason = "Spam")
    )

    @Test
    fun dismissedActivityIsDroppedAndOtherActivityIsRetained() {
        val items = listOf(
            postLike("postlike_post_1_uid_a"),
            postLike("postlike_post_1_uid_b"),
            moderationRemoval("modnotice_notice_1")
        )

        val visible = items.filterOutDismissedActivity(setOf("postlike_post_1_uid_a"))

        assertEquals(
            listOf("postlike_post_1_uid_b", "modnotice_notice_1"),
            visible.map { it.id }
        )
    }

    @Test
    fun nothingIsDroppedWhenNoActivityIsDismissed() {
        val items = listOf(postLike("postlike_post_1_uid_a"), moderationRemoval("modnotice_notice_1"))

        assertEquals(items.map { it.id }, items.filterOutDismissedActivity(emptySet()).map { it.id })
    }

    @Test
    fun moderationNoticesAreNeverDismissed() {
        val items = listOf(moderationRemoval("modnotice_notice_1"))

        assertEquals(
            listOf("modnotice_notice_1"),
            items.filterOutDismissedActivity(setOf("modnotice_notice_1")).map { it.id }
        )
    }
}
