package com.example

import com.example.model.FeedPost
import com.example.model.FollowRecord
import com.example.model.ProfileVerificationRecord
import com.example.model.PublicProfile
import com.example.model.StoryItem
import com.example.util.TestCommunityAnalytics
import com.google.firebase.firestore.PropertyName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TestCommunityAnalyticsAndModelsTest {

    @Test
    fun publicProfileAndPostUseExplicitFirestoreIsTestAccountPropertyName() {
        val getter = PublicProfile::class.java.methods.firstOrNull { it.name == "isTestAccount" }
            ?: PublicProfile::class.java.methods.firstOrNull { it.name == "getIsTestAccount" }
        assertNotNull(getter)
        val propAnnotation = getter?.getAnnotation(PropertyName::class.java)
        assertEquals("isTestAccount", propAnnotation?.value)

        val feedGetter = FeedPost::class.java.methods.firstOrNull { it.name == "isTestAccount" }
            ?: FeedPost::class.java.methods.firstOrNull { it.name == "getIsTestAccount" }
        assertEquals("isTestAccount", feedGetter?.getAnnotation(PropertyName::class.java)?.value)
    }

    @Test
    fun reservedTestAccountEmailsAreBlockedFromNormalLogin() {
        assertTrue(TestCommunityAnalytics.isTestAccountEmail("tc_global_01@test-community.kindred.invalid"))
        assertTrue(TestCommunityAnalytics.isTestAccountEmail("CAMILA@TEST-COMMUNITY.KINDRED.INVALID "))
        assertTrue(TestCommunityAnalytics.isTestAccountEmail("bot@test.kindred.local"))
        assertFalse(TestCommunityAnalytics.isTestAccountEmail("genuine.person@gmail.com"))
        assertFalse(TestCommunityAnalytics.isTestAccountEmail(null))
    }

    @Test
    fun genuineAnalyticsExcludesTestAccountsTestPostsAndTestEngagement() {
        val genuineAlice = PublicProfile(
            userId = "alice",
            displayName = "Alice",
            isVerified = true,
            isTestAccount = false
        )
        val genuineBob = PublicProfile(
            userId = "bob",
            displayName = "Bob",
            isVerified = false,
            isTestAccount = false
        )
        val testUser = PublicProfile(
            userId = "tc_global_01",
            displayName = "Camila",
            isVerified = false,
            isTestAccount = true,
            testCommunityId = "global_test_community_v1"
        )

        val posts = listOf(
            FeedPost(
                id = "p_real",
                userId = "alice",
                authorName = "Alice",
                likedByUids = listOf("bob", "tc_global_01"),
                isTestAccount = false
            ),
            FeedPost(
                id = "p_test",
                userId = "tc_global_01",
                authorName = "Camila",
                likedByUids = listOf("alice", "tc_global_01"),
                isTestAccount = true,
                testCommunityId = "global_test_community_v1"
            )
        )
        val stories = listOf(
            StoryItem(id = "s_real", userId = "bob", isTestAccount = false),
            StoryItem(id = "s_test", userId = "tc_global_01", isTestAccount = true)
        )
        val follows = listOf(
            FollowRecord(id = "alice_bob", followerUid = "alice", followingUid = "bob"),
            FollowRecord(id = "tc_alice", followerUid = "tc_global_01", followingUid = "alice")
        )
        val verifications = listOf(
            ProfileVerificationRecord(userId = "alice", verificationStatus = "VERIFIED"),
            ProfileVerificationRecord(userId = "tc_global_01", verificationStatus = "VERIFIED")
        )

        val summary = TestCommunityAnalytics.summarizeGenuineAnalytics(
            allProfiles = listOf(genuineAlice, genuineBob, testUser),
            feedPosts = posts,
            stories = stories,
            follows = follows,
            verifications = verifications
        )

        assertEquals(2, summary.genuineMembersCount)
        assertEquals(1, summary.testMembersExcludedCount)
        assertEquals(1, summary.genuineVerifiedMembersCount)
        assertEquals(1, summary.genuineFeedPostsCount)
        assertEquals(1, summary.genuineStoriesCount)
        assertEquals(1, summary.genuineFollowsCount)
        assertEquals(1, summary.genuinePostLikesCount)
    }
}
