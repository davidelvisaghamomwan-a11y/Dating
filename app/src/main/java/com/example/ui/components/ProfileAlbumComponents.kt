package com.example.ui.components

import android.net.Uri
import android.view.ViewGroup
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.imageLoader
import coil.request.ImageRequest
import com.example.data.KindredMediaConfig
import com.example.model.FeedComment
import com.example.model.FeedPost
import com.example.model.ProfileVideoItem
import com.example.model.PublicProfile
import com.example.ui.screens.ProfileGridEntry
import com.example.util.MediaImageHelper
import com.example.util.VideoClipHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import java.io.File

@Composable
internal fun WarmProfileGridThumbnailsEffect(
    activeEntries: List<ProfileGridEntry>,
    listState: LazyListState,
    headerItemCount: Int
) {
    val context = LocalContext.current
    LaunchedEffect(activeEntries, listState, headerItemCount) {
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: headerItemCount
        }.distinctUntilChanged().collect { lastVisibleItemIndex ->
            val firstGridRow = (lastVisibleItemIndex - headerItemCount).coerceAtLeast(0)
            val firstEntryIndex = firstGridRow * 3
            val urlsToWarm = buildList {
                activeEntries.drop(firstEntryIndex).take(18).forEach { entry ->
                    when (entry) {
                        is ProfileGridEntry.PostEntry -> {
                            val post = entry.post
                            addAll(post.allPhotoUrls().take(2))
                            post.thumbnailDataUrl?.let(::add)
                            post.authorPhoto?.let(::add)
                        }
                        is ProfileGridEntry.ShowcaseVideoEntry -> {
                            entry.video.thumbnailDataUrl?.let(::add)
                        }
                        is ProfileGridEntry.ReelEntry -> {
                            entry.reel.thumbnailDataUrl?.let(::add)
                            entry.reel.authorPhoto?.let(::add)
                        }
                        is ProfileGridEntry.SavedReelEntry -> {
                            entry.reel.thumbnailDataUrl?.let(::add)
                            entry.reel.authorPhoto?.let(::add)
                        }
                    }
                }
            }
            MediaImageHelper.prefetchDataUrls(urlsToWarm)
            urlsToWarm.asSequence()
                .filter { it.startsWith("https://") || it.startsWith("http://") }
                .distinct()
                .take(12)
                .forEach { rawUrl ->
                    val imageModel = KindredMediaConfig.optimizedImageModel(
                        rawUrl,
                        maxWidth = 480
                    ) ?: rawUrl
                    context.imageLoader.enqueue(
                        ImageRequest.Builder(context)
                            .data(imageModel)
                            .size(480, 480)
                            .build()
                    )
                }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfilePostStreamDialog(
    title: String,
    openedPost: FeedPost,
    posts: List<FeedPost>,
    currentUserId: String,
    myProfile: PublicProfile?,
    profilesByUid: Map<String, PublicProfile>,
    fallbackAuthorProfile: PublicProfile? = null,
    isFollowingUid: (String) -> Boolean,
    onToggleFollow: (PublicProfile) -> Unit,
    resolveFeedPostVideoFile: suspend (FeedPost) -> Result<File>,
    onToggleLike: (postId: String, currentlyLiked: Boolean) -> Unit,
    onToggleSave: (postId: String, currentlySaved: Boolean) -> Unit,
    observeComments: (postId: String) -> Flow<List<FeedComment>> = { flowOf(emptyList()) },
    onAddComment: (postId: String, text: String, replyTo: FeedComment?, onDone: () -> Unit) -> Unit = { _, _, _, done -> done() },
    onDeleteComment: (postId: String, commentId: String) -> Unit = { _, _ -> },
    onToggleCommentLike: (postId: String, commentId: String, currentlyLiked: Boolean) -> Unit = { _, _, _ -> },
    onDeletePost: (postId: String) -> Unit = {},
    onOpenAuthor: (uid: String) -> Unit = {},
    onDismiss: () -> Unit
) {
    var activeCommentsPost by remember { mutableStateOf<FeedPost?>(null) }

    val selectedId = openedPost.id.ifBlank { openedPost.postId }
    val initialPostIndex = posts.indexOfFirst {
        it.id.ifBlank { it.postId } == selectedId
    }.coerceAtLeast(0)
    val postStreamState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialPostIndex
    )
    val activePostId by remember(posts, postStreamState) {
        derivedStateOf {
            posts.getOrNull(postStreamState.firstVisibleItemIndex)
                ?.let { visiblePost -> visiblePost.id.ifBlank { visiblePost.postId } }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("profile_post_stream"),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                TopAppBar(
                    title = {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("profile_post_stream_back")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
                LazyColumn(
                    state = postStreamState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("profile_post_stream_scroll"),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(
                        items = posts,
                        key = { post -> "profile_stream_${post.id.ifBlank { post.postId }}" },
                        contentType = { post -> if (post.mediaType == "VIDEO") "video_post" else "photo_post" }
                    ) { post ->
                        val resolvedPostId = post.id.ifBlank { post.postId }
                        val authorProfile = profilesByUid[post.userId]
                            ?: if (post.userId == currentUserId) myProfile
                            else fallbackAuthorProfile?.takeIf { it.userId == post.userId }
                        InstagramFeedPostCard(
                            post = post,
                            authorProfile = authorProfile,
                            currentUserId = currentUserId,
                            isFollowing = isFollowingUid(post.userId),
                            onToggleFollow = {
                                authorProfile?.let { onToggleFollow(it) }
                            },
                            resolveVideoFile = resolveFeedPostVideoFile,
                            onToggleLike = {
                                onToggleLike(
                                    resolvedPostId,
                                    currentUserId in post.likedByUids
                                )
                            },
                            onToggleSave = {
                                onToggleSave(
                                    resolvedPostId,
                                    currentUserId in post.savedByUids
                                )
                            },
                            onOpenComments = { activeCommentsPost = post },
                            onDeletePost = {
                                onDeletePost(resolvedPostId)
                            },
                            onOpenAuthor = {
                                onOpenAuthor(post.userId)
                            },
                            isVisibleForAutoPlay = activePostId == resolvedPostId,
                            observeComments = observeComments,
                            onToggleCommentLike = onToggleCommentLike
                        )
                    }
                }
            }
        }
    }

    activeCommentsPost?.let { postForComments ->
        val resolvedPostId = postForComments.id.ifBlank { postForComments.postId }
        val livePost = posts.firstOrNull {
            it.id.ifBlank { it.postId } == resolvedPostId
        } ?: postForComments
        PostCommentsSheet(
            post = livePost,
            currentUserId = currentUserId,
            myProfile = myProfile,
            profilesByUid = profilesByUid,
            observeComments = observeComments,
            onAddComment = onAddComment,
            onDeleteComment = onDeleteComment,
            onToggleCommentLike = onToggleCommentLike,
            onOpenProfile = { uid ->
                activeCommentsPost = null
                onOpenAuthor(uid)
            },
            onDismiss = { activeCommentsPost = null }
        )
    }
}

@Composable
internal fun ShowcaseVideoPlayerDialog(
    video: ProfileVideoItem,
    resolveProfileVideoFile: suspend (ProfileVideoItem) -> Result<File>,
    canDelete: Boolean = true,
    onDelete: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var resolvedFile by remember(video.id) { mutableStateOf<File?>(null) }
    var loadingError by remember(video.id) { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(video.id) {
        resolveProfileVideoFile(video)
            .onSuccess { resolvedFile = it }
            .onFailure { loadingError = it.localizedMessage ?: "Unable to play video" }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("showcase_video_player_dialog")
        ) {
            val file = resolvedFile
            when {
                file != null -> {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                setVideoURI(Uri.fromFile(file))
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    start()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                loadingError != null -> {
                    Text(
                        text = loadingError ?: "Unable to play video",
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                }

                else -> {
                    CircularProgressIndicator(
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close video",
                        tint = Color.White
                    )
                }
                if (canDelete) {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Delete video",
                            tint = Color.White
                        )
                    }
                }
            }

            if (video.caption.isNotBlank() || video.mediaDurationSec > 0L) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (video.mediaDurationSec > 0L) {
                        Text(
                            text = VideoClipHelper.formatDurationLabel(video.mediaDurationSec),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }
                    if (video.caption.isNotBlank()) {
                        Text(
                            text = video.caption,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }

    if (canDelete && confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Video?") },
            text = { Text("Remove this showcase video from your Kindred profile?") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
