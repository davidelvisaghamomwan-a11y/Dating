package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.ActiveMemberPresenceItem
import com.example.model.DiscoveryCandidate
import com.example.model.FeedComment
import com.example.model.FeedPost
import com.example.model.PublicProfile
import com.example.model.VideoPost
import com.example.ui.components.ExploreFullScreenViewerDialog
import com.example.ui.components.ExplorePostItem
import com.example.ui.components.VerifiedBadgeIcon
import com.example.ui.components.PostCommentsSheet
import com.example.ui.components.ProfileAvatarImage
import com.example.ui.theme.EmeraldMint
import com.example.util.CountryFlagHelper
import com.example.util.MediaImageHelper
import com.example.util.ProfileCompletionUtils
import com.example.util.VideoClipHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.io.File
import kotlin.random.Random

private val ExploreInstagramBlue = Color(0xFF0095F6)
private val ExploreCardBorderSubtle = Color(0xFFDBDBDB)
private val ExploreCardSurface = Color(0xFFFAFAFA)

private enum class ExploreDiscoveryFilter(val label: String, val tag: String) {
    ALL("All", "explore_filter_all"),
    PHOTOS("Photos", "explore_filter_photos"),
    REELS("Reels", "explore_filter_reels")
}

private enum class ExploreSearchTab(val label: String, val tag: String) {
    ALL("All", "explore_search_tab_all"),
    ACCOUNTS("Accounts", "explore_search_tab_accounts"),
    POSTS("Posts", "explore_search_tab_posts"),
    REELS("Reels", "explore_search_tab_reels")
}

private data class IndexedExploreItem(
    val index: Int,
    val item: ExplorePostItem
)

private sealed interface ExploreGridRowModel {
    val key: String

    data class MosaicBlock(
        override val key: String,
        val squareTiles: List<IndexedExploreItem>,
        val tallTile: IndexedExploreItem,
        val tallOnRight: Boolean
    ) : ExploreGridRowModel

    data class StandardRow(
        override val key: String,
        val tiles: List<IndexedExploreItem>,
        val tallTileRatio: Boolean = false
    ) : ExploreGridRowModel
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreSearchScreen(
    currentUserId: String,
    myProfile: PublicProfile?,
    searchableProfiles: List<DiscoveryCandidate>,
    feedPosts: List<FeedPost>,
    videoPosts: List<VideoPost> = emptyList(),
    profilesByUid: Map<String, PublicProfile>,
    activeMembers: List<ActiveMemberPresenceItem> = emptyList(),
    onOpenActiveUsers: () -> Unit = {},
    isFollowingUid: (String) -> Boolean = { false },
    onToggleFollow: (PublicProfile) -> Unit = {},
    onOpenUserProfile: (String) -> Unit,
    onToggleFeedPostLike: (postId: String, currentlyLiked: Boolean) -> Unit,
    onToggleFeedPostSave: (postId: String, currentlySaved: Boolean) -> Unit,
    onToggleVideoPostLike: (postId: String, currentlyLiked: Boolean) -> Unit = { _, _ -> },
    observeFeedComments: (postId: String) -> Flow<List<FeedComment>> = { flowOf(emptyList()) },
    onAddFeedPostComment: (postId: String, text: String, replyTo: FeedComment?, onDone: () -> Unit) -> Unit = { _, _, _, _ -> },
    onDeleteFeedPostComment: (postId: String, commentId: String) -> Unit = { _, _ -> },
    observeVideoComments: (postId: String) -> Flow<List<FeedComment>> = { flowOf(emptyList()) },
    onAddVideoComment: (postId: String, text: String, replyTo: FeedComment?, onDone: () -> Unit) -> Unit = { _, _, _, _ -> },
    onDeleteVideoComment: (postId: String, commentId: String) -> Unit = { _, _ -> },
    onDeleteFeedPost: (postId: String) -> Unit = {},
    onDeleteVideoPost: (postId: String) -> Unit = {},
    isModerator: Boolean = false,
    onModeratorDeleteFeedPost: (post: FeedPost, reason: String, details: String) -> Unit = { _, _, _ -> },
    onModeratorDeleteVideoPost: (reel: VideoPost, reason: String, details: String) -> Unit = { _, _, _ -> },
    resolveFeedPostVideoFile: suspend (FeedPost) -> Result<File>,
    resolveVideoPostFile: suspend (VideoPost) -> Result<File> = { Result.failure(IllegalStateException("Unavailable")) },
    onRefreshExplore: () -> Unit = {},
    isFollowerUid: (String) -> Boolean = { false },
    onToggleVideoPostSave: (postId: String, currentlySaved: Boolean) -> Unit = { _, _ -> },
    onToggleCommentLike: (postId: String, commentId: String, currentlyLiked: Boolean) -> Unit = { _, _, _ -> },
    onToggleVideoCommentLike: (postId: String, commentId: String, currentlyLiked: Boolean) -> Unit = { _, _, _ -> },
    onOpenReelInVideoFeed: ((reelId: String) -> Unit)? = null
) {
    var searchQuery by remember { mutableStateOf("") }
    var discoveryFilter by remember { mutableStateOf(ExploreDiscoveryFilter.ALL) }
    var searchTab by remember { mutableStateOf(ExploreSearchTab.ALL) }
    var shuffleSeed by remember { mutableIntStateOf(0) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showAllRecommendedSheet by remember { mutableStateOf(false) }
    var selectedExploreIndex by remember { mutableStateOf<Int?>(null) }
    var activeCommentsItem by remember { mutableStateOf<ExplorePostItem?>(null) }
    var dismissedRecommendedUids by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sessionInteractedRecUids by remember { mutableStateOf<Set<String>>(emptySet()) }

    val query = searchQuery.trim()
    val cleanQuery = query.removePrefix("@").trim()

    val matchingUsers = remember(searchableProfiles, cleanQuery, currentUserId) {
        if (cleanQuery.isBlank()) {
            emptyList()
        } else {
            searchableProfiles
                .filter { it.profile.userId != currentUserId && !it.profile.suspended }
                .filter { candidate ->
                    val p = candidate.profile
                    p.username.contains(cleanQuery, ignoreCase = true) ||
                        p.displayName.contains(cleanQuery, ignoreCase = true) ||
                        p.cityLabel.contains(cleanQuery, ignoreCase = true) ||
                        p.country.contains(cleanQuery, ignoreCase = true) ||
                        p.bio.contains(cleanQuery, ignoreCase = true) ||
                        p.category.contains(cleanQuery, ignoreCase = true) ||
                        p.interests.any { it.contains(cleanQuery, ignoreCase = true) }
                }
                .sortedWith(
                    compareByDescending<DiscoveryCandidate> {
                        it.profile.username.equals(cleanQuery, ignoreCase = true) ||
                            it.profile.displayName.equals(cleanQuery, ignoreCase = true)
                    }.thenByDescending {
                        it.profile.username.lowercase().startsWith(cleanQuery.lowercase()) ||
                            it.profile.displayName.lowercase().startsWith(cleanQuery.lowercase())
                    }.thenBy { it.distanceKm }
                )
        }
    }

    // Recommended accounts: discoverable creators not yet followed (kept visible during session after tapping Follow)
    val postCountByUid = remember(feedPosts, videoPosts) {
        buildMap<String, Int> {
            feedPosts.forEach { put(it.userId, (get(it.userId) ?: 0) + 1) }
            videoPosts.forEach { put(it.userId, (get(it.userId) ?: 0) + 1) }
        }
    }

    val recommendedAccounts = remember(
        searchableProfiles,
        currentUserId,
        dismissedRecommendedUids,
        sessionInteractedRecUids,
        postCountByUid,
        isFollowingUid,
        isFollowerUid
    ) {
        searchableProfiles
            .asSequence()
            .filter { candidate ->
                val p = candidate.profile
                p.userId != currentUserId &&
                    p.discoverable &&
                    !p.suspended &&
                    p.userId !in dismissedRecommendedUids &&
                    (!isFollowingUid(p.userId) || p.userId in sessionInteractedRecUids)
            }
            .sortedWith(
                compareByDescending<DiscoveryCandidate> { isFollowerUid(it.profile.userId) }
                    .thenByDescending { it.sharedInterests.size }
                    .thenByDescending { postCountByUid[it.profile.userId] ?: 0 }
                    .thenByDescending { !it.profile.photoDataUrl.isNullOrBlank() || it.profile.profilePhotos.isNotEmpty() }
                    .thenBy { it.distanceKm }
            )
            .toList()
    }

    // Discover public content: filter by author visibility, prioritize unfollowed public creators, and support shuffle
    val allExplorePosts = remember(feedPosts, videoPosts, profilesByUid, currentUserId, shuffleSeed, isFollowingUid) {
        val seenThumbnails = mutableSetOf<String>()
        val combined = mutableListOf<ExplorePostItem>()

        feedPosts.forEach { post ->
            val hasVisualMedia = post.mediaType == "VIDEO" || post.allPhotoUrls().isNotEmpty()
            val resolvedAuthor = profilesByUid[post.userId]
            val isOwner = post.userId == currentUserId
            val isFollowing = isFollowingUid(post.userId)
            val isVisible = resolvedAuthor == null || (
                !resolvedAuthor.suspended &&
                    ProfileCompletionUtils.canViewerSeeSection(
                        visibility = if (post.mediaType == "VIDEO") resolvedAuthor.videosVisibility else resolvedAuthor.photosVisibility,
                        isOwner = isOwner,
                        isFollowing = isFollowing
                    )
                )
            if (hasVisualMedia && isVisible) {
                val entry = ExplorePostItem.FeedEntry(
                    post = post,
                    resolvedAuthor = resolvedAuthor
                )
                val thumb = entry.imageUrl
                if (thumb.isNullOrBlank() || seenThumbnails.add(thumb)) {
                    combined += entry
                }
            }
        }

        videoPosts.forEach { reel ->
            val resolvedAuthor = profilesByUid[reel.userId]
            val isOwner = reel.userId == currentUserId
            val isFollowing = isFollowingUid(reel.userId)
            val isVisible = resolvedAuthor == null || (
                !resolvedAuthor.suspended &&
                    ProfileCompletionUtils.canViewerSeeSection(
                        visibility = resolvedAuthor.videosVisibility,
                        isOwner = isOwner,
                        isFollowing = isFollowing
                    )
                )
            if (isVisible) {
                val entry = ExplorePostItem.ReelEntry(
                    videoPost = reel,
                    resolvedAuthor = resolvedAuthor
                )
                val thumb = entry.imageUrl
                if (thumb.isNullOrBlank() || seenThumbnails.add(thumb)) {
                    combined += entry
                }
            }
        }

        val (publicDiscovery, followedOrOwn) = combined.partition {
            it.userId != currentUserId && !isFollowingUid(it.userId)
        }
        if (shuffleSeed == 0) {
            publicDiscovery + followedOrOwn
        } else {
            publicDiscovery.shuffled(Random(shuffleSeed)) +
                followedOrOwn.shuffled(Random(shuffleSeed + 1))
        }
    }

    val displayedExplorePosts = remember(allExplorePosts, cleanQuery, discoveryFilter, searchTab) {
        val queryFiltered = if (cleanQuery.isBlank()) {
            allExplorePosts
        } else {
            allExplorePosts.filter { item ->
                when (item) {
                    is ExplorePostItem.FeedEntry -> {
                        item.authorName.contains(cleanQuery, ignoreCase = true) ||
                            item.authorUsername.contains(cleanQuery, ignoreCase = true) ||
                            item.post.caption.contains(cleanQuery, ignoreCase = true) ||
                            item.post.location.contains(cleanQuery, ignoreCase = true) ||
                            item.post.authorCity.orEmpty().contains(cleanQuery, ignoreCase = true) ||
                            item.post.authorCountry.orEmpty().contains(cleanQuery, ignoreCase = true)
                    }
                    is ExplorePostItem.ReelEntry -> {
                        item.authorName.contains(cleanQuery, ignoreCase = true) ||
                            item.authorUsername.contains(cleanQuery, ignoreCase = true) ||
                            item.videoPost.caption.contains(cleanQuery, ignoreCase = true) ||
                            item.videoPost.authorCountry.orEmpty().contains(cleanQuery, ignoreCase = true)
                    }
                }
            }
        }

        if (cleanQuery.isBlank()) {
            when (discoveryFilter) {
                ExploreDiscoveryFilter.ALL -> queryFiltered
                ExploreDiscoveryFilter.PHOTOS -> queryFiltered.filter { !it.isVideo }
                ExploreDiscoveryFilter.REELS -> queryFiltered.filter { it.isVideo }
            }
        } else {
            when (searchTab) {
                ExploreSearchTab.ALL -> queryFiltered
                ExploreSearchTab.ACCOUNTS -> emptyList()
                ExploreSearchTab.POSTS -> queryFiltered.filter { !it.isVideo }
                ExploreSearchTab.REELS -> queryFiltered.filter { it.isVideo }
            }
        }
    }

    val isReelsOnlyMode = (cleanQuery.isBlank() && discoveryFilter == ExploreDiscoveryFilter.REELS) ||
        (cleanQuery.isNotBlank() && searchTab == ExploreSearchTab.REELS)

    val gridRowModels = remember(displayedExplorePosts, isReelsOnlyMode) {
        buildExploreGridRows(
            items = displayedExplorePosts,
            useMosaic = !isReelsOnlyMode,
            tallTileRatio = isReelsOnlyMode
        )
    }

    LaunchedEffect(displayedExplorePosts) {
        if (selectedExploreIndex != null && displayedExplorePosts.isEmpty()) {
            selectedExploreIndex = null
        }
        val urls = displayedExplorePosts.take(24).mapNotNull { it.imageUrl }
        if (urls.isNotEmpty()) {
            MediaImageHelper.prefetchDataUrls(urls)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("explore_search_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter)
        ) {
            // Instagram-Style Top Search Pill + Three-Dot Overflow Menu
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search users, @handles, posts, or cities",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { if (it.length <= 60) searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("explore_search_input")
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier
                                    .size(24.dp)
                                    .testTag("explore_search_clear")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier.testTag("explore_more_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreHoriz,
                            contentDescription = "Explore options",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Shuffle posts") },
                            leadingIcon = { Icon(Icons.Filled.Shuffle, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                shuffleSeed = Random.nextInt(1, Int.MAX_VALUE)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Refresh Explore") },
                            leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                onRefreshExplore()
                                shuffleSeed = Random.nextInt(1, Int.MAX_VALUE)
                            }
                        )
                    }
                }
            }

            // Filter Pills: Search tabs when searching, Discovery filters when browsing
            if (cleanQuery.isNotBlank()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("explore_search_tabs_row")
                ) {
                    items(ExploreSearchTab.entries, key = { it.name }) { tab ->
                        ExploreFilterChip(
                            label = tab.label,
                            selected = searchTab == tab,
                            onClick = { searchTab = tab },
                            testTag = tab.tag
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                // Active Now Strip
                if (cleanQuery.isBlank() && activeMembers.isNotEmpty()) {
                    item(key = "explore_active_now_strip") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(EmeraldMint)
                                    )
                                    Text(
                                        text = "Active now",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "See all",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ExploreInstagramBlue,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clickable(onClick = onOpenActiveUsers)
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                        .testTag("explore_active_see_all")
                                )
                            }
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.testTag("explore_active_users_row")
                            ) {
                                items(activeMembers.take(16), key = { "active_${it.profile.userId}" }) { member ->
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .width(64.dp)
                                            .clickable { onOpenUserProfile(member.profile.userId) }
                                            .testTag("explore_active_user_${member.profile.userId}")
                                    ) {
                                        Box {
                                            ProfileAvatarImage(
                                                photoDataUrl = member.profile.photoDataUrl,
                                                displayName = member.profile.displayName,
                                                seed = member.profile.avatarSeed,
                                                modifier = Modifier
                                                    .size(54.dp)
                                                    .border(
                                                        1.5.dp,
                                                        if (member.isOnline) EmeraldMint else MaterialTheme.colorScheme.outlineVariant,
                                                        CircleShape
                                                    )
                                                    .padding(2.dp),
                                                shape = CircleShape,
                                                initialsFontSizeSp = 18
                                            )
                                            if (member.isOnline) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(13.dp)
                                                        .align(Alignment.BottomEnd)
                                                        .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
                                                        .clip(CircleShape)
                                                        .background(EmeraldMint)
                                                )
                                            }
                                        }
                                        Text(
                                            text = member.profile.displayName.ifBlank { "Member" },
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Recommended Accounts Strip
                if (cleanQuery.isBlank() && recommendedAccounts.isNotEmpty()) {
                    item(key = "explore_recommended_accounts_strip") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .testTag("explore_recommended_section"),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PersonAdd,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Recommended accounts",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (recommendedAccounts.size > 3) {
                                    Text(
                                        text = "See all",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ExploreInstagramBlue,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clickable { showAllRecommendedSheet = true }
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                            .testTag("explore_recommended_see_all")
                                    )
                                }
                            }

                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.testTag("explore_recommended_accounts_row")
                            ) {
                                items(
                                    items = recommendedAccounts.take(12),
                                    key = { "rec_${it.profile.userId}" }
                                ) { candidate ->
                                    val profile = candidate.profile
                                    val isFollowing = isFollowingUid(profile.userId)
                                    val followsYou = isFollowerUid(profile.userId)
                                    ExploreRecommendedAccountCard(
                                        candidate = candidate,
                                        isFollowing = isFollowing,
                                        followsYou = followsYou,
                                        postCount = postCountByUid[profile.userId] ?: 0,
                                        onOpenProfile = { onOpenUserProfile(profile.userId) },
                                        onToggleFollow = {
                                            sessionInteractedRecUids = sessionInteractedRecUids + profile.userId
                                            onToggleFollow(profile)
                                        },
                                        onDismiss = {
                                            dismissedRecommendedUids = dismissedRecommendedUids + profile.userId
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Discovery Media Type Filter Chips (All / Photos / Reels)
                if (cleanQuery.isBlank() && allExplorePosts.isNotEmpty()) {
                    item(key = "explore_discovery_filter_chips") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .padding(bottom = 4.dp)
                                .testTag("explore_discovery_filters_row")
                        ) {
                            items(ExploreDiscoveryFilter.entries, key = { it.name }) { filter ->
                                ExploreFilterChip(
                                    label = filter.label,
                                    selected = discoveryFilter == filter,
                                    onClick = { discoveryFilter = filter },
                                    testTag = filter.tag
                                )
                            }
                        }
                    }
                }

                // Search Accounts Results
                val showAccountsSection = cleanQuery.isNotBlank() &&
                    (searchTab == ExploreSearchTab.ALL || searchTab == ExploreSearchTab.ACCOUNTS) &&
                    matchingUsers.isNotEmpty()
                if (showAccountsSection) {
                    item(key = "matching_users_header") {
                        Text(
                            text = "Accounts",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                    items(
                        items = matchingUsers.take(if (searchTab == ExploreSearchTab.ACCOUNTS) 30 else 10),
                        key = { "search_person_${it.profile.userId}" }
                    ) { candidate ->
                        ExploreSearchUserRow(
                            candidate = candidate,
                            isFollowing = isFollowingUid(candidate.profile.userId),
                            followsYou = isFollowerUid(candidate.profile.userId),
                            onToggleFollow = { onToggleFollow(candidate.profile) },
                            onClick = { onOpenUserProfile(candidate.profile.userId) }
                        )
                    }
                    if (displayedExplorePosts.isNotEmpty() && searchTab == ExploreSearchTab.ALL) {
                        item(key = "matching_photos_divider") {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                            Text(
                                text = "Posts & Reels",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Empty State vs Explore Mosaic Grid
                val hasNoResults = if (cleanQuery.isBlank()) {
                    displayedExplorePosts.isEmpty()
                } else {
                    !showAccountsSection && displayedExplorePosts.isEmpty()
                }

                if (hasNoResults) {
                    item(key = "explore_empty_state") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 56.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = if (cleanQuery.isBlank()) "No public posts yet" else "No matching results",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (cleanQuery.isBlank()) {
                                    "Public photos and Reels shared across Kindred will appear here."
                                } else {
                                    "Try searching another name, @username, city, or caption keyword."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    items(
                        items = gridRowModels,
                        key = { it.key }
                    ) { rowModel ->
                        when (rowModel) {
                            is ExploreGridRowModel.MosaicBlock -> {
                                ExploreMosaicBlock(
                                    block = rowModel,
                                    onTileClick = { index -> selectedExploreIndex = index }
                                )
                            }
                            is ExploreGridRowModel.StandardRow -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 1.5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(1.5.dp)
                                ) {
                                    val ratio = if (rowModel.tallTileRatio) 0.64f else 0.88f
                                    for (col in 0 until 3) {
                                        val entry = rowModel.tiles.getOrNull(col)
                                        if (entry == null) {
                                            Spacer(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .aspectRatio(ratio)
                                            )
                                        } else {
                                            ExplorePostGridTile(
                                                item = entry.item,
                                                onClick = { selectedExploreIndex = entry.index },
                                                isTallReelTile = rowModel.tallTileRatio,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .aspectRatio(ratio)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // See-all Recommended Accounts Sheet
    if (showAllRecommendedSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAllRecommendedSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = "Recommended accounts",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = recommendedAccounts,
                        key = { "sheet_rec_${it.profile.userId}" }
                    ) { candidate ->
                        ExploreSearchUserRow(
                            candidate = candidate,
                            isFollowing = isFollowingUid(candidate.profile.userId),
                            followsYou = isFollowerUid(candidate.profile.userId),
                            onToggleFollow = {
                                sessionInteractedRecUids = sessionInteractedRecUids + candidate.profile.userId
                                onToggleFollow(candidate.profile)
                            },
                            onClick = {
                                showAllRecommendedSheet = false
                                onOpenUserProfile(candidate.profile.userId)
                            }
                        )
                    }
                }
            }
        }
    }

    // Full-Screen Immersive Explore Viewer (photos, carousels, and 9:16 Media3 ExoPlayer Reels/videos)
    selectedExploreIndex?.let { startIndex ->
        if (displayedExplorePosts.isNotEmpty()) {
            ExploreFullScreenViewerDialog(
                items = displayedExplorePosts,
                initialIndex = startIndex,
                feedPosts = feedPosts,
                videoPosts = videoPosts,
                profilesByUid = profilesByUid,
                currentUserId = currentUserId,
                isFollowingUid = isFollowingUid,
                isModerator = isModerator,
                hasActiveCommentsModal = activeCommentsItem != null,
                resolveFeedPostVideoFile = resolveFeedPostVideoFile,
                resolveVideoPostFile = resolveVideoPostFile,
                onToggleFeedPostLike = onToggleFeedPostLike,
                onToggleFeedPostSave = onToggleFeedPostSave,
                onToggleVideoPostLike = onToggleVideoPostLike,
                onToggleVideoPostSave = onToggleVideoPostSave,
                onToggleFollow = onToggleFollow,
                onOpenAuthorProfile = onOpenUserProfile,
                onOpenComments = { item -> activeCommentsItem = item },
                onDeleteFeedPost = onDeleteFeedPost,
                onDeleteVideoPost = onDeleteVideoPost,
                onModeratorDeleteFeedPost = onModeratorDeleteFeedPost,
                onModeratorDeleteVideoPost = onModeratorDeleteVideoPost,
                onDismiss = { selectedExploreIndex = null }
            )
        }
    }

    activeCommentsItem?.let { commentTarget ->
        val postForComments = when (commentTarget) {
            is ExplorePostItem.FeedEntry -> {
                feedPosts.firstOrNull { it.id == commentTarget.post.id } ?: commentTarget.post
            }
            is ExplorePostItem.ReelEntry -> {
                val liveReel = videoPosts.firstOrNull { it.id == commentTarget.videoPost.id }
                    ?: commentTarget.videoPost
                FeedPost(
                    id = liveReel.id,
                    userId = liveReel.userId,
                    authorName = liveReel.authorName,
                    authorPhoto = liveReel.authorPhoto,
                    authorCountry = liveReel.authorCountry,
                    caption = liveReel.caption,
                    mediaType = "VIDEO",
                    mediaDataUrl = liveReel.mediaDataUrl,
                    thumbnailDataUrl = liveReel.thumbnailDataUrl,
                    likedByUids = liveReel.likedByUids,
                    savedByUids = liveReel.savedByUids,
                    commentCount = liveReel.commentCount,
                    createdAt = liveReel.createdAt
                )
            }
        }
        val isVideoReel = commentTarget is ExplorePostItem.ReelEntry
        PostCommentsSheet(
            post = postForComments,
            currentUserId = currentUserId,
            myProfile = myProfile,
            profilesByUid = profilesByUid,
            observeComments = if (isVideoReel) observeVideoComments else observeFeedComments,
            onAddComment = if (isVideoReel) onAddVideoComment else onAddFeedPostComment,
            onDeleteComment = if (isVideoReel) onDeleteVideoComment else onDeleteFeedPostComment,
            onToggleCommentLike = if (isVideoReel) onToggleVideoCommentLike else onToggleCommentLike,
            onOpenProfile = { uid ->
                activeCommentsItem = null
                selectedExploreIndex = null
                onOpenUserProfile(uid)
            },
            onDismiss = { activeCommentsItem = null }
        )
    }
}

private fun buildExploreGridRows(
    items: List<ExplorePostItem>,
    useMosaic: Boolean,
    tallTileRatio: Boolean
): List<ExploreGridRowModel> {
    if (items.isEmpty()) return emptyList()
    val indexed = items.mapIndexed { idx, item -> IndexedExploreItem(idx, item) }
    val rows = mutableListOf<ExploreGridRowModel>()
    var cursor = 0
    var mosaicIdx = 0
    var rowIdx = 0

    while (cursor < indexed.size) {
        val remaining = indexed.size - cursor
        if (useMosaic && remaining >= 5) {
            val slice = indexed.subList(cursor, cursor + 5)
            val tallCandidate = slice.firstOrNull { it.item.isVideo }
            if (tallCandidate != null) {
                val squares = slice.filter { it.index != tallCandidate.index }
                rows += ExploreGridRowModel.MosaicBlock(
                    key = "mosaic_${tallCandidate.item.key}_$mosaicIdx",
                    squareTiles = squares,
                    tallTile = tallCandidate,
                    tallOnRight = mosaicIdx % 2 == 0
                )
                mosaicIdx++
                cursor += 5
                // Follow each mosaic block with a clean 3-item standard row when enough items remain
                if (indexed.size - cursor >= 3) {
                    val rowTiles = indexed.subList(cursor, cursor + 3)
                    rows += ExploreGridRowModel.StandardRow(
                        key = "row_${rowTiles.first().item.key}_$rowIdx",
                        tiles = rowTiles,
                        tallTileRatio = false
                    )
                    rowIdx++
                    cursor += 3
                }
                continue
            }
        }
        val takeCount = minOf(3, remaining)
        val rowTiles = indexed.subList(cursor, cursor + takeCount)
        rows += ExploreGridRowModel.StandardRow(
            key = "row_${rowTiles.first().item.key}_$rowIdx",
            tiles = rowTiles,
            tallTileRatio = tallTileRatio
        )
        rowIdx++
        cursor += takeCount
    }
    return rows
}

@Composable
private fun ExploreFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.onBackground
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) {
                MaterialTheme.colorScheme.background
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ExploreRecommendedAccountCard(
    candidate: DiscoveryCandidate,
    isFollowing: Boolean,
    followsYou: Boolean,
    postCount: Int,
    onOpenProfile: () -> Unit,
    onToggleFollow: () -> Unit,
    onDismiss: () -> Unit
) {
    val profile = candidate.profile
    val flag = CountryFlagHelper.flagEmojiForCountry(profile.country)
    val subtitle = when {
        profile.username.isNotBlank() -> "@${profile.username.trim()}"
        else -> profile.formattedLocation()
    }
    val reasonLabel = when {
        followsYou && !isFollowing -> "Follows you"
        candidate.sharedInterests.isNotEmpty() -> "Likes ${candidate.sharedInterests.first()}"
        postCount > 0 -> "$postCount public ${if (postCount == 1) "post" else "posts"}"
        else -> "Suggested for you"
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ExploreCardSurface),
        border = BorderStroke(0.8.dp, ExploreCardBorderSubtle),
        modifier = Modifier
            .width(152.dp)
            .clickable(onClick = onOpenProfile)
            .testTag("explore_recommended_card_${profile.userId}")
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(30.dp)
                    .testTag("explore_recommended_dismiss_${profile.userId}")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Dismiss recommendation",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                ProfileAvatarImage(
                    photoDataUrl = profile.photoDataUrl,
                    displayName = profile.displayName,
                    seed = profile.avatarSeed,
                    modifier = Modifier.size(58.dp),
                    shape = CircleShape,
                    initialsFontSizeSp = 19
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = buildString {
                            append(profile.displayName.ifBlank { "Member" })
                            if (flag.isNotBlank()) append(" $flag")
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (profile.isVerified) {
                        VerifiedBadgeIcon(size = 14.dp)
                    }
                }

                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = reasonLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(2.dp))

                if (isFollowing) {
                    OutlinedButton(
                        onClick = onToggleFollow,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ExploreCardBorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("explore_recommended_follow_${profile.userId}")
                    ) {
                        Text(
                            text = "Following",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                } else {
                    Button(
                        onClick = onToggleFollow,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ExploreInstagramBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("explore_recommended_follow_${profile.userId}")
                    ) {
                        Text(
                            text = if (followsYou) "Follow back" else "Follow",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExploreSearchUserRow(
    candidate: DiscoveryCandidate,
    isFollowing: Boolean,
    followsYou: Boolean,
    onToggleFollow: () -> Unit,
    onClick: () -> Unit
) {
    val profile = candidate.profile
    val flag = CountryFlagHelper.flagEmojiForCountry(profile.country)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
            .testTag("explore_user_row_${profile.userId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ProfileAvatarImage(
            photoDataUrl = profile.photoDataUrl,
            displayName = profile.displayName,
            seed = profile.avatarSeed,
            modifier = Modifier.size(50.dp),
            shape = CircleShape,
            initialsFontSizeSp = 18
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = profile.displayName.ifBlank { "Kindred Member" },
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (profile.isVerified) {
                    VerifiedBadgeIcon(size = 15.dp)
                }
                if (flag.isNotBlank()) {
                    Text(text = flag, style = MaterialTheme.typography.bodySmall)
                }
            }
            val locationPart = listOfNotNull(
                profile.cityLabel.takeIf { it.isNotBlank() },
                profile.country.takeIf { it.isNotBlank() }
            ).joinToString(", ")
            val subtitle = listOfNotNull(
                profile.username.trim().takeIf { it.isNotBlank() }?.let { "@$it" },
                locationPart.takeIf { it.isNotBlank() }
            ).joinToString(" • ")
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        TextButton(
            onClick = onToggleFollow,
            modifier = Modifier.testTag("explore_user_follow_${profile.userId}")
        ) {
            Text(
                text = when {
                    isFollowing -> "Following"
                    followsYou -> "Follow back"
                    else -> "Follow"
                },
                color = if (isFollowing) MaterialTheme.colorScheme.onSurfaceVariant else ExploreInstagramBlue,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun ExploreMosaicBlock(
    block: ExploreGridRowModel.MosaicBlock,
    onTileClick: (Int) -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 1.5.dp)
            .testTag("explore_mosaic_block_${block.key}")
    ) {
        val gap = 1.5.dp
        val colWidth = ((maxWidth - gap * 2) / 3f).coerceAtLeast(1.dp)
        val smallHeight = colWidth
        val tallHeight = colWidth * 2f + gap

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            if (!block.tallOnRight) {
                ExplorePostGridTile(
                    item = block.tallTile.item,
                    onClick = { onTileClick(block.tallTile.index) },
                    isTallReelTile = true,
                    modifier = Modifier
                        .width(colWidth)
                        .height(tallHeight)
                )
            }

            Column(
                modifier = Modifier.width(colWidth * 2f + gap),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap)
                ) {
                    block.squareTiles.getOrNull(0)?.let { entry ->
                        ExplorePostGridTile(
                            item = entry.item,
                            onClick = { onTileClick(entry.index) },
                            modifier = Modifier
                                .width(colWidth)
                                .height(smallHeight)
                        )
                    }
                    block.squareTiles.getOrNull(1)?.let { entry ->
                        ExplorePostGridTile(
                            item = entry.item,
                            onClick = { onTileClick(entry.index) },
                            modifier = Modifier
                                .width(colWidth)
                                .height(smallHeight)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap)
                ) {
                    block.squareTiles.getOrNull(2)?.let { entry ->
                        ExplorePostGridTile(
                            item = entry.item,
                            onClick = { onTileClick(entry.index) },
                            modifier = Modifier
                                .width(colWidth)
                                .height(smallHeight)
                        )
                    }
                    block.squareTiles.getOrNull(3)?.let { entry ->
                        ExplorePostGridTile(
                            item = entry.item,
                            onClick = { onTileClick(entry.index) },
                            modifier = Modifier
                                .width(colWidth)
                                .height(smallHeight)
                        )
                    }
                }
            }

            if (block.tallOnRight) {
                ExplorePostGridTile(
                    item = block.tallTile.item,
                    onClick = { onTileClick(block.tallTile.index) },
                    isTallReelTile = true,
                    modifier = Modifier
                        .width(colWidth)
                        .height(tallHeight)
                )
            }
        }
    }
}

@Composable
private fun ExplorePostGridTile(
    item: ExplorePostItem,
    onClick: () -> Unit,
    isTallReelTile: Boolean = false,
    modifier: Modifier = Modifier
) {
    val url = item.imageUrl
    val bitmap = remember(url) {
        if (!url.isNullOrBlank() && url.startsWith("data:image")) {
            MediaImageHelper.decodeBase64DataUrl(url)
        } else null
    }

    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .testTag("explore_grid_tile_${item.key}")
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "Post by ${item.authorName}",
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize()
            )
        } else if (!url.isNullOrBlank()) {
            val optimizedTileModel = remember(url) {
                com.example.data.KindredMediaConfig.optimizedImageModel(url, maxWidth = 480) ?: url
            }
            AsyncImage(
                model = optimizedTileModel,
                contentDescription = "Post by ${item.authorName}",
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize()
            )
        } else if (item.isVideo) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF18181D)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Video",
                    tint = Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        if (item.isVideo) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (item.durationSec > 0L) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color.Black.copy(alpha = 0.55f)
                    ) {
                        Text(
                            text = VideoClipHelper.formatDurationLabel(item.durationSec),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Filled.Movie,
                    contentDescription = "Reel",
                    tint = Color.White.copy(alpha = 0.94f),
                    modifier = Modifier.size(19.dp)
                )
            }
            if (isTallReelTile) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))
                            )
                        )
                )
                Text(
                    text = if (item.authorUsername.isNotBlank()) "@${item.authorUsername}" else item.authorName,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                )
            }
        } else if (item.isCarousel) {
            Icon(
                imageVector = Icons.Filled.FilterNone,
                contentDescription = "Multiple photos",
                tint = Color.White.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(18.dp)
            )
        }
    }
}
