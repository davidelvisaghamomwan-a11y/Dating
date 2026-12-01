package com.example

import com.example.model.FeedPost
import com.example.model.ModerationNoticeRecord
import com.example.model.SocialActivityItem
import com.example.util.ActivityBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ActivityBadgeTest {

    private fun postLike(id: String, actorUid: String = "actor_1") = SocialActivityItem.PostLike(
        id = id,
        timestampMs = 1_000L,
        actorUid = actorUid,
        actorName = "Actor",
        actorPhoto = null,
        post = FeedPost(id = "post_1")
    )

    private fun moderationRemoval(id: String, read: Boolean) = SocialActivityItem.ModerationRemoval(
        id = id,
        timestampMs = 2_000L,
        actorUid = "mod_1",
        actorName = "Kindred Moderation",
        actorPhoto = null,
        notice = ModerationNoticeRecord(id = "notice_1", read = read)
    )

    @Test
    fun badgeCount_ignoresActivityTheMemberHasAlreadySeen() {
        val activities = listOf(postLike("postlike_1"), postLike("postlike_2"))

        assertEquals(2, ActivityBadge.badgeCount(activities, emptySet(), 0))
        assertEquals(1, ActivityBadge.badgeCount(activities, setOf("postlike_1"), 0))
        assertEquals(0, ActivityBadge.badgeCount(activities, setOf("postlike_1", "postlike_2"), 0))
    }

    @Test
    fun badgeCount_showsOnlyActivityThatArrivesAfterTheLastVisit() {
        val previouslySeen = setOf("postlike_1")

        val afterReopen = listOf(postLike("postlike_1"), postLike("postlike_2"))

        assertEquals(1, ActivityBadge.badgeCount(afterReopen, previouslySeen, 0))
    }

    @Test
    fun badgeCount_neverDropsBelowUnreadModerationNoticesAndIgnoresReadOnes() {
        val activities = listOf(
            postLike("postlike_1"),
            moderationRemoval("modnotice_1", read = false),
            moderationRemoval("modnotice_2", read = true)
        )

        // Unread notice counts even though the social row is unseen.
        assertEquals(2, ActivityBadge.badgeCount(activities, emptySet(), 1))
        // With everything seen, only the server-side unread notice keeps the badge alive.
        assertEquals(
            1,
            ActivityBadge.badgeCount(
                activities,
                setOf("postlike_1", "modnotice_1", "modnotice_2"),
                1
            )
        )
        // A read notice must not bring the badge back.
        assertEquals(
            0,
            ActivityBadge.badgeCount(listOf(moderationRemoval("modnotice_2", read = true)), emptySet(), 0)
        )
    }

    @Test
    fun markSeen_remembersEveryIdPresentBeyondFiveHundredItems() {
        val context = RuntimeEnvironment.getApplication()
        val ids = (1..600).map { "postlike_$it" }

        ActivityBadge.markSeen(context, "heavy_user", ids)

        val seen = ActivityBadge.seenIds(context, "heavy_user")
        assertEquals(600, seen.size)
        assertTrue("postlike_1" in seen)
        assertTrue("postlike_600" in seen)
        assertEquals(0, ActivityBadge.badgeCount(ids.map { postLike(it) }, seen, 0))

        // Activity that arrives after the visit is still unread, including item 601.
        assertEquals(
            1,
            ActivityBadge.badgeCount(ids.map { postLike(it) } + postLike("postlike_601"), seen, 0)
        )
    }

    @Test
    fun markSeen_replacesThePreviousVisitInsteadOfMergingIntoIt() {
        val context = RuntimeEnvironment.getApplication()

        ActivityBadge.markSeen(context, "visit_user", listOf("postlike_1", "postlike_2"))
        ActivityBadge.markSeen(context, "visit_user", listOf("postlike_2", "postlike_3"))

        val seen = ActivityBadge.seenIds(context, "visit_user")
        assertEquals(setOf("postlike_2", "postlike_3"), seen)
    }

    @Test
    fun markSeen_persistsAcrossReadsAndIsScopedPerAccount() {
        val context = RuntimeEnvironment.getApplication()

        ActivityBadge.markSeen(context, "user_a", listOf("postlike_1", "postlike_2"))

        assertTrue(ActivityBadge.seenIds(context, "user_a").containsAll(listOf("postlike_1", "postlike_2")))
        assertTrue(ActivityBadge.seenIds(context, "user_b").isEmpty())

        // Simulates the next app launch: a fresh read of the same persisted set.
        assertTrue("postlike_1" in ActivityBadge.seenIds(context, "user_a"))
        assertEquals(
            0,
            ActivityBadge.badgeCount(
                listOf(postLike("postlike_1"), postLike("postlike_2")),
                ActivityBadge.seenIds(context, "user_a"),
                0
            )
        )
    }
}
