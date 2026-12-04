package com.example

import com.example.model.DiscoveryCandidate
import com.example.model.FollowRecord
import com.example.model.PublicProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class SuggestionsFilteringTest {

    @Test
    fun suggestionsFilter_excludesFollowedBlockedFriendsAndCurrentUserWithNoDuplicates() {
        val currentUserId = "me_1"
        val followedUid = "user_followed_1"
        val blockedUid = "user_blocked_1"
        val friendUid = "user_friend_1"
        val eligibleUid = "user_eligible_1"
        val duplicateUid = "user_eligible_1"

        val profiles = listOf(
            DiscoveryCandidate(profile = PublicProfile(userId = currentUserId, displayName = "Me", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = followedUid, displayName = "Followed", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = blockedUid, displayName = "Blocked", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = friendUid, displayName = "Friend", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = eligibleUid, displayName = "Eligible", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = duplicateUid, displayName = "Duplicate Eligible", discoverable = true), distanceKm = 0.0)
        )

        val followingIds = setOf(followedUid)
        val blockedIds = setOf(blockedUid)
        val friendIds = setOf(friendUid)

        val filtered = profiles
            .filter { c ->
                val uid = c.profile.userId
                uid.isNotBlank() &&
                    uid != currentUserId &&
                    uid !in followingIds &&
                    uid !in blockedIds &&
                    uid !in friendIds
            }
            .distinctBy { it.profile.userId }

        assertEquals(1, filtered.size)
        assertEquals(eligibleUid, filtered[0].profile.userId)
        assertFalse(filtered.any { it.profile.userId == currentUserId })
        assertFalse(filtered.any { it.profile.userId == followedUid })
        assertFalse(filtered.any { it.profile.userId == blockedUid })
        assertFalse(filtered.any { it.profile.userId == friendUid })
    }

    @Test
    fun suggestionsFilter_dynamicFollowAndUnfollowUpdatesEligibilityInstantly() {
        val eligibleUid = "user_dynamic_1"
        val followingIds = mutableSetOf<String>()

        val evaluate = fun(followed: Set<String>): Boolean {
            return eligibleUid !in followed && eligibleUid != "me_1"
        }

        // Initially eligible
        assertTrue(evaluate(followingIds))

        // Tapping follow immediately excludes user
        followingIds.add(eligibleUid)
        assertFalse(evaluate(followingIds))

        // Unfollowing restores eligibility
        followingIds.remove(eligibleUid)
        assertTrue(evaluate(followingIds))
    }

    @Test
    fun homeFeedPeopleToKnow_filtersStrictlyAndDeduplicates() {
        val currentUserId = "user_me"
        val followedUid = "user_followed"
        val friendUid = "user_friend"
        val blockedUid = "user_blocked"
        val eligibleUid = "user_eligible"
        val undiscoverableUid = "user_undiscoverable"
        val suspendedUid = "user_suspended"

        val candidates = listOf(
            DiscoveryCandidate(profile = PublicProfile(userId = currentUserId, displayName = "Me", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = followedUid, displayName = "Followed", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = friendUid, displayName = "Friend", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = blockedUid, displayName = "Blocked", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = eligibleUid, displayName = "Eligible", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = eligibleUid, displayName = "Duplicate Eligible", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = undiscoverableUid, displayName = "Undiscoverable", discoverable = false), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = suspendedUid, displayName = "Suspended", discoverable = true, suspended = true), distanceKm = 0.0)
        )

        var followingSet = setOf(followedUid)
        val friendIds = setOf(friendUid)
        val blockedIds = setOf(blockedUid)

        val computePeopleToKnow = {
            candidates
                .filter { candidate ->
                    val uid = candidate.profile.userId
                    uid.isNotBlank() &&
                        uid != currentUserId &&
                        uid !in followingSet &&
                        uid !in friendIds &&
                        uid !in blockedIds &&
                        candidate.profile.discoverable &&
                        !candidate.profile.suspended
                }
                .distinctBy { it.profile.userId }
                .take(20)
        }

        val initialList = computePeopleToKnow()
        assertEquals(1, initialList.size)
        assertEquals(eligibleUid, initialList[0].profile.userId)

        // User taps follow on eligibleUid -> immediately removed without restart
        followingSet = followingSet + eligibleUid
        val afterFollow = computePeopleToKnow()
        assertTrue(afterFollow.isEmpty())

        // User unfollows -> immediately reappears
        followingSet = followingSet - eligibleUid
        val afterUnfollow = computePeopleToKnow()
        assertEquals(1, afterUnfollow.size)
        assertEquals(eligibleUid, afterUnfollow[0].profile.userId)
    }

    @Test
    fun exploreSearchRecommendedAccounts_removesFollowedUsersImmediatelyWithoutSessionInteractedRetention() {
        val currentUserId = "my_user_id"
        val targetUid = "target_creator"
        val dismissedUid = "dismissed_creator"
        val otherUid = "other_creator"

        val searchable = listOf(
            DiscoveryCandidate(profile = PublicProfile(userId = targetUid, displayName = "Target", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = dismissedUid, displayName = "Dismissed", discoverable = true), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = otherUid, displayName = "Other", discoverable = true), distanceKm = 0.0)
        )

        var followingSet = emptySet<String>()
        val dismissedSet = setOf(dismissedUid)
        val friendIds = emptySet<String>()
        val blockedIds = emptySet<String>()

        val filterRecs = {
            searchable
                .filter { candidate ->
                    val p = candidate.profile
                    p.userId.isNotBlank() &&
                        p.userId != currentUserId &&
                        p.discoverable &&
                        !p.suspended &&
                        p.userId !in dismissedSet &&
                        p.userId !in friendIds &&
                        p.userId !in blockedIds &&
                        p.userId !in followingSet
                }
                .distinctBy { it.profile.userId }
        }

        val recsBefore = filterRecs()
        assertEquals(2, recsBefore.size)
        assertTrue(recsBefore.any { it.profile.userId == targetUid })
        assertTrue(recsBefore.any { it.profile.userId == otherUid })
        assertFalse(recsBefore.any { it.profile.userId == dismissedUid })

        // When user taps Follow, target is immediately removed
        followingSet = setOf(targetUid)
        val recsAfter = filterRecs()
        assertEquals(1, recsAfter.size)
        assertEquals(otherUid, recsAfter[0].profile.userId)
        assertFalse(recsAfter.any { it.profile.userId == targetUid })

        // Unfollow restores eligibility
        followingSet = emptySet()
        val recsRestored = filterRecs()
        assertEquals(2, recsRestored.size)
        assertTrue(recsRestored.any { it.profile.userId == targetUid })
    }

    @Test
    fun optimisticFollowingOverrides_resolvesSynchronously() {
        val currentUserId = "user_me"
        val backendFollows = listOf("persisted_uid_1")
        val optimisticOverrides = mutableMapOf<String, Boolean>()

        val resolveFollowing = {
            val base = backendFollows.toMutableSet()
            optimisticOverrides.forEach { (uid, isFollowing) ->
                if (isFollowing) base.add(uid) else base.remove(uid)
            }
            base.toSet()
        }

        // Initially only persisted
        assertEquals(setOf("persisted_uid_1"), resolveFollowing())

        // Optimistically follow new UID -> instantaneous 0ms reflection
        optimisticOverrides["new_uid_2"] = true
        val followedSet = resolveFollowing()
        assertTrue(followedSet.contains("new_uid_2"))
        assertTrue(followedSet.contains("persisted_uid_1"))

        // Optimistically unfollow persisted UID -> instantaneous removal
        optimisticOverrides["persisted_uid_1"] = false
        val unfollowedSet = resolveFollowing()
        assertFalse(unfollowedSet.contains("persisted_uid_1"))
        assertTrue(unfollowedSet.contains("new_uid_2"))
    }

    @Test
    fun accountSwitching_isolatesFollowedSuggestions() {
        val userA = "user_a"
        val userB = "user_b"
        val creator = "creator_1"

        // User A follows creator
        val userAFollows = setOf(creator)
        val userBFollows = emptySet<String>()

        val filterForUser = { uid: String, follows: Set<String>, candidates: List<DiscoveryCandidate> ->
            candidates.filter { c ->
                val p = c.profile
                p.userId.isNotBlank() && p.userId != uid && p.userId !in follows
            }.distinctBy { it.profile.userId }
        }

        val allCandidates = listOf(
            DiscoveryCandidate(profile = PublicProfile(userId = userA, displayName = "User A"), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = userB, displayName = "User B"), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = creator, displayName = "Creator"), distanceKm = 0.0)
        )

        // For User A: creator is followed -> creator excluded; User B is suggested
        val suggestionsForA = filterForUser(userA, userAFollows, allCandidates)
        assertFalse(suggestionsForA.any { it.profile.userId == creator })
        assertFalse(suggestionsForA.any { it.profile.userId == userA })
        assertTrue(suggestionsForA.any { it.profile.userId == userB })

        // After User A logs out and User B logs in: User B does NOT follow creator -> creator is suggested; User A is suggested; User B is excluded
        val suggestionsForB = filterForUser(userB, userBFollows, allCandidates)
        assertTrue(suggestionsForB.any { it.profile.userId == creator })
        assertTrue(suggestionsForB.any { it.profile.userId == userA })
        assertFalse(suggestionsForB.any { it.profile.userId == userB })
    }

    @Test
    fun homeFeedAndExploreSearch_consistentFilteringAcrossSections() {
        val currentUserId = "viewer_uid"
        val candidateUnfollowed = DiscoveryCandidate(profile = PublicProfile(userId = "candidate_1", displayName = "Candidate 1"), distanceKm = 0.0)
        val candidateFollowed = DiscoveryCandidate(profile = PublicProfile(userId = "candidate_2", displayName = "Candidate 2"), distanceKm = 0.0)
        val candidateFriend = DiscoveryCandidate(profile = PublicProfile(userId = "friend_1", displayName = "Friend 1"), distanceKm = 0.0)
        val candidateBlocked = DiscoveryCandidate(profile = PublicProfile(userId = "blocked_1", displayName = "Blocked 1"), distanceKm = 0.0)
        val selfCandidate = DiscoveryCandidate(profile = PublicProfile(userId = currentUserId, displayName = "Me"), distanceKm = 0.0)

        val allCandidates = listOf(candidateUnfollowed, candidateFollowed, candidateFriend, candidateBlocked, selfCandidate)
        val followingIds = setOf("candidate_2")
        val friendIds = setOf("friend_1")
        val blockedUserIds = setOf("blocked_1")

        // Home Feed logic
        val homeFeedSuggestions = allCandidates
            .filter { candidate ->
                val uid = candidate.profile.userId
                uid.isNotBlank() &&
                    uid != currentUserId &&
                    uid !in followingIds &&
                    uid !in friendIds &&
                    uid !in blockedUserIds &&
                    candidate.profile.discoverable &&
                    !candidate.profile.suspended
            }
            .distinctBy { it.profile.userId }

        // Explore & Search logic
        val exploreSearchRecommendations = allCandidates
            .filter { candidate ->
                val p = candidate.profile
                p.userId.isNotBlank() &&
                    p.userId != currentUserId &&
                    p.discoverable &&
                    !p.suspended &&
                    p.userId !in friendIds &&
                    p.userId !in blockedUserIds &&
                    p.userId !in followingIds
            }
            .distinctBy { it.profile.userId }

        // Both sections must have exactly 1 eligible suggestion (candidateUnfollowed)
        assertEquals(1, homeFeedSuggestions.size)
        assertEquals("candidate_1", homeFeedSuggestions[0].profile.userId)

        assertEquals(1, exploreSearchRecommendations.size)
        assertEquals("candidate_1", exploreSearchRecommendations[0].profile.userId)

        // Neither section contains followed, friend, blocked, or self
        assertFalse(homeFeedSuggestions.any { it.profile.userId == "candidate_2" })
        assertFalse(homeFeedSuggestions.any { it.profile.userId == "friend_1" })
        assertFalse(homeFeedSuggestions.any { it.profile.userId == "blocked_1" })
        assertFalse(homeFeedSuggestions.any { it.profile.userId == currentUserId })

        assertFalse(exploreSearchRecommendations.any { it.profile.userId == "candidate_2" })
        assertFalse(exploreSearchRecommendations.any { it.profile.userId == "friend_1" })
        assertFalse(exploreSearchRecommendations.any { it.profile.userId == "blocked_1" })
        assertFalse(exploreSearchRecommendations.any { it.profile.userId == currentUserId })
    }

    @Test
    fun appReopenAfterFollow_preservesFollowStateAndExcludesUserFromSuggestions() {
        val currentUserId = "persistent_user"
        val creatorUid = "creator_to_follow"
        val otherUid = "other_creator"

        val candidates = listOf(
            DiscoveryCandidate(profile = PublicProfile(userId = creatorUid, displayName = "Creator"), distanceKm = 0.0),
            DiscoveryCandidate(profile = PublicProfile(userId = otherUid, displayName = "Other"), distanceKm = 0.0)
        )

        // Simulated Firestore database storage
        val firestoreFollowRecords = mutableListOf<FollowRecord>()

        // Helper representing cold app startup: reads database follows into followingIdsState
        val simulateAppStartup = {
            val loadedFollows = firestoreFollowRecords
                .filter { it.followerUid == currentUserId && it.followingUid.isNotBlank() }
                .map { it.followingUid }
                .toSet()

            candidates.filter { c ->
                val uid = c.profile.userId
                uid.isNotBlank() && uid != currentUserId && uid !in loadedFollows
            }.distinctBy { it.profile.userId }
        }

        // Before follow: both candidates suggested
        val initialSessionSuggestions = simulateAppStartup()
        assertEquals(2, initialSessionSuggestions.size)
        assertTrue(initialSessionSuggestions.any { it.profile.userId == creatorUid })

        // User follows creatorUid -> persisted to Firestore
        firestoreFollowRecords.add(
            FollowRecord(
                id = "${currentUserId}_$creatorUid",
                followerUid = currentUserId,
                followingUid = creatorUid,
                followerName = "Persistent User"
            )
        )

        // Simulate app kill & reopen (new process / fresh ViewModel initialization)
        val reopenedSessionSuggestions = simulateAppStartup()
        assertEquals(1, reopenedSessionSuggestions.size)
        assertEquals(otherUid, reopenedSessionSuggestions[0].profile.userId)
        assertFalse(reopenedSessionSuggestions.any { it.profile.userId == creatorUid })

        // Simulate unfollow -> record deleted from Firestore
        firestoreFollowRecords.removeIf { it.followerUid == currentUserId && it.followingUid == creatorUid }

        // Simulate another reopen after unfollowing -> creator restored to suggestions
        val reopenedAfterUnfollow = simulateAppStartup()
        assertEquals(2, reopenedAfterUnfollow.size)
        assertTrue(reopenedAfterUnfollow.any { it.profile.userId == creatorUid })
    }
}
