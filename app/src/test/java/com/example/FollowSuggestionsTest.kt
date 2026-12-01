package com.example

import com.example.model.DiscoveryCandidate
import com.example.model.PublicProfile
import com.example.util.resolvePeopleToFollow
import org.junit.Assert.assertEquals
import org.junit.Test

class FollowSuggestionsTest {

    private fun candidate(uid: String) = DiscoveryCandidate(
        profile = PublicProfile(userId = uid, displayName = uid),
        distanceKm = 1.0
    )

    @Test
    fun resolvePeopleToFollow_dropsTheViewerAndAccountsAlreadyFollowed() {
        val result = resolvePeopleToFollow(
            suggestedProfiles = listOf(candidate("already_followed"), candidate("stranger"), candidate("me")),
            candidates = emptyList(),
            currentUserId = "me",
            isFollowing = { it == "already_followed" }
        )

        assertEquals(listOf("stranger"), result.map { it.profile.userId })
    }

    @Test
    fun resolvePeopleToFollow_filtersTheDiscoveryFallbackToo() {
        val result = resolvePeopleToFollow(
            suggestedProfiles = emptyList(),
            candidates = listOf(
                candidate("already_followed"),
                candidate("new_person"),
                candidate("me")
            ),
            currentUserId = "me",
            isFollowing = { it == "already_followed" }
        )

        assertEquals(listOf("new_person"), result.map { it.profile.userId })
    }

    @Test
    fun resolvePeopleToFollow_dedupesAndRespectsTheLimit() {
        val result = resolvePeopleToFollow(
            suggestedProfiles = listOf(candidate("a"), candidate("a"), candidate("b"), candidate("c")),
            candidates = emptyList(),
            currentUserId = "me",
            isFollowing = { false },
            limit = 2
        )

        assertEquals(listOf("a", "b"), result.map { it.profile.userId })
    }
}
