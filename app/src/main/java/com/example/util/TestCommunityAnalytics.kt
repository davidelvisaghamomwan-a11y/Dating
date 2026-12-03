package com.example.util

import com.example.model.FeedPost
import com.example.model.FollowRecord
import com.example.model.GenuineAnalyticsSummary
import com.example.model.ProfileVerificationRecord
import com.example.model.PublicProfile
import com.example.model.StoryItem

object TestCommunityAnalytics {
    private const val RESERVED_TEST_EMAIL_SUFFIX = ".kindred.invalid"

    fun isTestAccountEmail(email: String?): Boolean {
        val clean = email.orEmpty().trim().lowercase()
        if (clean.isBlank()) return false
        return clean.endsWith(RESERVED_TEST_EMAIL_SUFFIX) ||
            clean.endsWith("@test.kindred.local")
    }

    fun isTestProfile(profile: PublicProfile?): Boolean =
        profile != null && (profile.isTestAccount || profile.testCommunityId.isNotBlank())

    fun filterGenuineProfiles(profiles: List<PublicProfile>): List<PublicProfile> =
        profiles.filterNot { isTestProfile(it) }

    fun filterGenuinePosts(
        posts: List<FeedPost>,
        profilesByUid: Map<String, PublicProfile>
    ): List<FeedPost> = posts.filterNot { post ->
        post.isTestAccount ||
            post.testCommunityId.isNotBlank() ||
            isTestProfile(profilesByUid[post.userId])
    }

    fun filterGenuineStories(
        stories: List<StoryItem>,
        profilesByUid: Map<String, PublicProfile>
    ): List<StoryItem> = stories.filterNot { story ->
        story.isTestAccount ||
            story.testCommunityId.isNotBlank() ||
            isTestProfile(profilesByUid[story.userId])
    }

    fun summarizeGenuineAnalytics(
        allProfiles: List<PublicProfile>,
        feedPosts: List<FeedPost>,
        stories: List<StoryItem>,
        follows: List<FollowRecord> = emptyList(),
        verifications: List<ProfileVerificationRecord> = emptyList()
    ): GenuineAnalyticsSummary {
        val profilesByUid = allProfiles.associateBy { it.userId }
        val genuineProfiles = filterGenuineProfiles(allProfiles)
        val testUids = allProfiles.filter { isTestProfile(it) }.map { it.userId }.toSet()

        val genuinePosts = filterGenuinePosts(feedPosts, profilesByUid)
        val genuineStories = filterGenuineStories(stories, profilesByUid)
        val genuineFollows = follows.filter { f ->
            f.followerUid !in testUids && f.followingUid !in testUids
        }
        val genuineLikes = genuinePosts.sumOf { post ->
            post.likedByUids.count { uid -> uid !in testUids }
        }
        val genuineVerifiedCount = genuineProfiles.count { profile ->
            profile.isVerified ||
                verifications.any { v -> v.userId == profile.userId && v.verificationStatus == "VERIFIED" }
        }

        return GenuineAnalyticsSummary(
            genuineMembersCount = genuineProfiles.size,
            testMembersExcludedCount = testUids.size,
            genuineVerifiedMembersCount = genuineVerifiedCount,
            genuineFeedPostsCount = genuinePosts.size,
            genuineStoriesCount = genuineStories.size,
            genuineFollowsCount = genuineFollows.size,
            genuinePostLikesCount = genuineLikes
        )
    }
}
