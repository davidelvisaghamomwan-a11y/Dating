package com.example.util

import com.example.model.DiscoveryCandidate

/**
 * People to follow shown on Home and other suggestion surfaces.
 *
 * Curated suggestions are preferred, but the discovery list is used as a fallback when they are
 * empty. Either way the viewer and anyone they already follow are dropped, so connecting with
 * somebody immediately removes them from "Suggested for you" instead of offering them again.
 */
fun resolvePeopleToFollow(
    suggestedProfiles: List<DiscoveryCandidate>,
    candidates: List<DiscoveryCandidate>,
    currentUserId: String,
    isFollowing: (String) -> Boolean,
    limit: Int = 20
): List<DiscoveryCandidate> {
    val source = if (suggestedProfiles.isNotEmpty()) suggestedProfiles else candidates
    return source
        .filter { candidate ->
            val uid = candidate.profile.userId
            uid.isNotBlank() && uid != currentUserId && !isFollowing(uid)
        }
        .distinctBy { it.profile.userId }
        .take(limit)
}
