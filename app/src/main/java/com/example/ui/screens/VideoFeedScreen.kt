package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.ChatBubble
import com.example.model.FeedComment
import com.example.model.FeedPost
import com.example.ui.components.PostCommentsSheet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.model.PublicProfile
import com.example.model.VideoPost
import com.example.ui.components.LoopingVideoPlayer
import com.example.ui.components.ModeratorDeletePostDialog
import com.example.ui.components.ProfileAvatarImage
import com.example.ui.theme.CoralRose
import com.example.util.CountryFlagHelper
import com.example.util.PreparedVideoUpload
import com.example.util.MediaImageHelper
import com.example.util.VideoClipHelper
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoFeedScreen(
    videoPosts: List<VideoPost>,
    currentUserId: String,
    profilesByUid: Map<String, PublicProfile> = emptyMap(),
    resolveVideoFile: suspend (VideoPost) -> Result<File>,
    onPublishVideoPost: (caption: String, prepared: PreparedVideoUpload) -> Unit,
    onPublishVideoPostWithResult: ((caption: String, prepared: PreparedVideoUpload, onComplete: (Boolean, String?) -> Unit) -> Unit)? = null,
    onToggleLike: (postId: String, currentlyLiked: Boolean) -> Unit,
    onDeletePost: (postId: String) -> Unit,
    onOpenAuthorProfile: (String) -> Unit,
    onBack: () -> Unit,
    onStatusMessage: (String) -> Unit = {},
    isFollowingUid: (String) -> Boolean = { false },
    onToggleFollow: (String) -> Unit = {},
    myProfile: PublicProfile? = null,
    observeComments: (String) -> Flow<List<FeedComment>> = { flowOf(emptyList()) },
    onAddComment: (String, String, com.example.model.FeedComment?) -> Unit = { _, _, _ -> },
    onDeleteComment: (String, String) -> Unit = { _, _ -> },
    isModerator: Boolean = false,
    onModeratorDeletePost: ((post: VideoPost, reason: String, details: String) -> Unit)? = null,
    initialPostId: String? = null,
    uploadProgress: Float? = null
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingUpload by remember { mutableStateOf<PreparedVideoUpload?>(null) }
    var captionDraft by remember { mutableStateOf("") }
    var isPreparing by remember { mutableStateOf(false) }
    var isPublishing by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var isMuted by remember { mutableStateOf(false) }
    var activeCommentsVideoPost by remember { mutableStateOf<VideoPost?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            VideoClipHelper.cleanupPreparedUpload(pendingUpload)
        }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isPreparing = true
                val res = VideoClipHelper.prepareVideoForUpload(context, uri)
                isPreparing = false
                res.onSuccess { clip ->
                    VideoClipHelper.cleanupPreparedUpload(pendingUpload)
                    pendingUpload = clip
                }.onFailure { err ->
                    onStatusMessage(err.localizedMessage ?: "Unable to prepare video")
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0A0E))
            .testTag("video_feed_screen")
    ) {
        when {
            isPreparing -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(color = CoralRose)
                    Text(
                        text = "Preparing Reel...",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            videoPosts.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Movie,
                        contentDescription = null,
                        tint = CoralRose,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = "No Reels Yet",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Be the first to share a short video clip on Kindred Reels.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = {
                            videoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CoralRose)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Create Reel")
                    }
                }
            }

            else -> {
                val targetIndex = remember(initialPostId, videoPosts) {
                    if (initialPostId.isNullOrBlank()) 0
                    else videoPosts.indexOfFirst { it.id == initialPostId }.coerceAtLeast(0)
                }
                val pagerState = rememberPagerState(
                    initialPage = targetIndex,
                    pageCount = { videoPosts.size }
                )
                LaunchedEffect(initialPostId, videoPosts.size) {
                    if (!initialPostId.isNullOrBlank()) {
                        val idx = videoPosts.indexOfFirst { it.id == initialPostId }
                        if (idx >= 0 && idx != pagerState.currentPage) {
                            pagerState.scrollToPage(idx)
                        }
                    }
                }
                VerticalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    key = { index -> videoPosts[index].id },
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("reels_vertical_pager")
                ) { page ->
                    val post = videoPosts[page]
                    val isCurrentActive = pagerState.currentPage == page
                    val shouldPreload = abs(page - pagerState.currentPage) <= 1
                    ReelPageItem(
                        post = post,
                        authorProfile = profilesByUid[post.userId],
                        isActive = isCurrentActive,
                        shouldPreload = shouldPreload,
                        isMuted = isMuted,
                        currentUserId = currentUserId,
                        isFollowing = isFollowingUid(post.userId),
                        resolveVideoFile = resolveVideoFile,
                        onToggleMute = { isMuted = !isMuted },
                        onToggleLike = { onToggleLike(post.id, currentUserId in post.likedByUids) },
                        onDelete = { onDeletePost(post.id) },
                        onOpenAuthor = { onOpenAuthorProfile(post.userId) },
                        onToggleFollow = { onToggleFollow(post.userId) },
                        onOpenComments = { activeCommentsVideoPost = post },
                        isModerator = isModerator,
                        onModeratorDelete = onModeratorDeletePost?.let { cb ->
                            { reason, details -> cb(post, reason, details) }
                        }
                    )
                }
            }
        }

        // Top Gradient Scrim for header readability
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                    )
                )
        )

        // Floating Overlay Top Bar (Reels title, Back / Upload)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                        .testTag("video_feed_back_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
                Text(
                    text = "Reels",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black,
                    color = Color.White
                )
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = CoralRose,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        videoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        )
                    }
                    .testTag("video_feed_upload_fab")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Post Reel", tint = Color.White, modifier = Modifier.size(18.dp))
                    Text("New Reel", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    pendingUpload?.let { upload ->
        AlertDialog(
            onDismissRequest = {
                if (!isPublishing) {
                    VideoClipHelper.cleanupPreparedUpload(pendingUpload)
                    pendingUpload = null
                    captionDraft = ""
                    uploadError = null
                }
            },
            title = { Text("Publish Reel") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Duration: ${VideoClipHelper.formatDurationLabel(upload.durationSec)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = captionDraft,
                        onValueChange = { if (it.length <= 240) captionDraft = it },
                        label = { Text("Caption & #hashtags") },
                        maxLines = 3,
                        enabled = !isPublishing,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isPublishing) {
                        val pct = ((uploadProgress ?: 0f).coerceIn(0f, 1f) * 100).toInt()
                        if (uploadProgress != null) {
                            LinearProgressIndicator(
                                progress = { uploadProgress.coerceIn(0f, 1f) },
                                color = CoralRose,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(
                                color = CoralRose,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Text(
                            text = if (pct > 0) "Uploading Reel... $pct%" else "Uploading Reel...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (uploadError != null) {
                        Text(
                            text = uploadError.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isPublishing) return@Button
                        isPublishing = true
                        uploadError = null
                        val cap = captionDraft.trim()
                        scope.launch {
                            try {
                                kotlinx.coroutines.withTimeout(com.example.data.CloudMediaStorageService.UPLOAD_TIMEOUT_MS + 5_000L) {
                                    val pubRes = onPublishVideoPostWithResult
                                    if (pubRes != null) {
                                        var done = false
                                        pubRes(cap, upload) { success, errMsg ->
                                            done = true
                                            isPublishing = false
                                            if (success) {
                                                pendingUpload = null
                                                captionDraft = ""
                                                uploadError = null
                                            } else {
                                                if (!upload.localCachedFile.exists()) {
                                                    pendingUpload = null
                                                }
                                                uploadError = errMsg ?: "Publish failed"
                                            }
                                        }
                                        while (!done) { kotlinx.coroutines.delay(100L) }
                                    } else {
                                        onPublishVideoPost(cap, upload)
                                        isPublishing = false
                                        pendingUpload = null
                                        captionDraft = ""
                                    }
                                }
                            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                                android.util.Log.e("VideoFeed", "Reel publish timed out", e)
                                if (!upload.localCachedFile.exists()) pendingUpload = null
                                uploadError = "Upload timed out. Check network connection."
                                isPublishing = false
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                isPublishing = false
                                throw e
                            } catch (e: Exception) {
                                android.util.Log.e("VideoFeed", "Reel publish error", e)
                                if (!upload.localCachedFile.exists()) pendingUpload = null
                                uploadError = e.localizedMessage ?: "Publish failed"
                                isPublishing = false
                            } finally {
                                isPublishing = false
                            }
                        }
                    },
                    enabled = !isPublishing,
                    colors = ButtonDefaults.buttonColors(containerColor = CoralRose)
                ) {
                    if (isPublishing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Text("Post Reel")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (!isPublishing) {
                            VideoClipHelper.cleanupPreparedUpload(pendingUpload)
                            pendingUpload = null
                            captionDraft = ""
                            uploadError = null
                        }
                    },
                    enabled = !isPublishing
                ) { Text("Cancel") }
            }
        )
    }

    activeCommentsVideoPost?.let { vidPost ->
        PostCommentsSheet(
            post = FeedPost(
                id = vidPost.id,
                userId = vidPost.userId,
                authorName = vidPost.authorName,
                authorPhoto = vidPost.authorPhoto,
                authorCountry = vidPost.authorCountry,
                caption = vidPost.caption,
                mediaType = "VIDEO",
                mediaDataUrl = vidPost.mediaDataUrl,
                thumbnailDataUrl = vidPost.thumbnailDataUrl,
                likedByUids = vidPost.likedByUids,
                createdAt = vidPost.createdAt
            ),
            currentUserId = currentUserId,
            myProfile = myProfile,
            profilesByUid = profilesByUid,
            observeComments = observeComments,
            onAddComment = { postId, text, replyTo, onDone ->
                onAddComment(postId, text, replyTo)
                onDone()
            },
            onDeleteComment = onDeleteComment,
            onOpenProfile = { uid ->
                activeCommentsVideoPost = null
                onOpenAuthorProfile(uid)
            },
            onDismiss = { activeCommentsVideoPost = null }
        )
    }
}

@Composable
private fun ReelPageItem(
    post: VideoPost,
    authorProfile: PublicProfile? = null,
    isActive: Boolean,
    shouldPreload: Boolean = isActive,
    isMuted: Boolean,
    currentUserId: String,
    isFollowing: Boolean,
    resolveVideoFile: suspend (VideoPost) -> Result<File>,
    onToggleMute: () -> Unit,
    onToggleLike: () -> Unit,
    onDelete: () -> Unit,
    onOpenAuthor: () -> Unit,
    onToggleFollow: () -> Unit,
    onOpenComments: () -> Unit,
    isModerator: Boolean = false,
    onModeratorDelete: ((reason: String, details: String) -> Unit)? = null
) {
    val context = LocalContext.current
    var resolvedFile by remember(post.id) { mutableStateOf<File?>(null) }
    var isLoading by remember(post.id) { mutableStateOf(false) }
    var userPaused by remember(post.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(post.id) { mutableStateOf(false) }
    var showModeratorDeleteDialog by remember(post.id) { mutableStateOf(false) }
    var isFirstFrameRendered by remember(post.id) { mutableStateOf(false) }
    var playbackProgress by remember(post.id) { mutableFloatStateOf(0f) }

    val shouldPlay = isActive && !userPaused && !showDeleteConfirm && !showModeratorDeleteDialog

    LaunchedEffect(post.id, shouldPreload) {
        if (shouldPreload && resolvedFile == null && !isLoading) {
            isLoading = true
            resolvedFile = resolveVideoFile(post).getOrNull()
            isLoading = false
        }
    }

    LaunchedEffect(isActive) {
        if (!isActive) {
            userPaused = false
        }
    }

    val isLiked = currentUserId in post.likedByUids
    val isOwner = post.userId == currentUserId
    val displayAuthorName = authorProfile?.displayName?.takeIf { it.isNotBlank() }
        ?: post.authorName.ifBlank { "Member" }
    val displayAuthorPhoto = authorProfile?.allProfilePhotos()?.firstOrNull() ?: post.authorPhoto
    val flag = CountryFlagHelper.flagEmojiForCountry(
        authorProfile?.country?.takeIf { it.isNotBlank() } ?: post.authorCountry.orEmpty()
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0A0E))
            .pointerInput(post.id) {
                detectTapGestures(
                    onDoubleTap = {
                        if (!isLiked) onToggleLike()
                    },
                    onTap = {
                        userPaused = !userPaused
                    }
                )
            }
    ) {
        val file = resolvedFile
        if (file != null) {
            LoopingVideoPlayer(
                videoFile = file,
                shouldPlay = shouldPlay,
                isMuted = isMuted,
                resetToStartWhenPausedOutOfView = true,
                isActiveInViewport = isActive,
                onFirstFrameRendered = { isFirstFrameRendered = true },
                onProgress = { playbackProgress = it },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (file == null || !isFirstFrameRendered) {
            val thumb = remember(post.thumbnailDataUrl) {
                post.thumbnailDataUrl?.let { MediaImageHelper.decodeBase64DataUrl(it) }
            }
            val isRemoteThumb = post.thumbnailDataUrl?.startsWith("http://", ignoreCase = true) == true ||
                post.thumbnailDataUrl?.startsWith("https://", ignoreCase = true) == true
            if (thumb != null) {
                Image(
                    bitmap = thumb,
                    contentDescription = "Reel thumbnail",
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (isRemoteThumb) {
                AsyncImage(
                    model = post.thumbnailDataUrl,
                    contentDescription = "Reel thumbnail",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (isLoading && file == null) {
                CircularProgressIndicator(color = CoralRose, modifier = Modifier.align(Alignment.Center))
            }
        }

        // Play/Pause indicator overlay
        AnimatedVisibility(
            visible = userPaused && !isLoading,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.55f),
                modifier = Modifier.size(68.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Paused",
                        tint = Color.White,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
        }

        // Bottom Gradient Scrim for text readability
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.40f),
                            Color.Black.copy(alpha = 0.86f)
                        )
                    )
                )
        )

        // Bottom Left: Author profile, follow button, caption, audio pill
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.76f)
                .navigationBarsPadding()
                .padding(start = 14.dp, bottom = 22.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.clickable(onClick = onOpenAuthor)
                ) {
                    ProfileAvatarImage(
                        photoDataUrl = displayAuthorPhoto,
                        displayName = displayAuthorName,
                        seed = post.userId,
                        modifier = Modifier.size(40.dp),
                        shape = CircleShape,
                        initialsFontSizeSp = 15
                    )
                    Text(
                        text = buildString {
                            append(displayAuthorName)
                            if (flag.isNotBlank()) append(" $flag")
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!isOwner) {
                    val label = if (isFollowing) "Following" else "Follow"
                    OutlinedButton(
                        onClick = onToggleFollow,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.8f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier
                            .height(30.dp)
                            .testTag("reel_follow_btn_${post.id}")
                    ) {
                        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (post.caption.isNotBlank()) {
                Text(
                    text = post.caption,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.94f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.38f))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.MusicNote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = "$displayAuthorName • Original audio",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Bottom Right Action Column: Like, Share, Mute/Unmute, Pause/Play, Delete
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 14.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onToggleLike,
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Like reel",
                        tint = if (isLiked) CoralRose else Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = "${post.likedByUids.size}",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onOpenComments,
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ChatBubble,
                        contentDescription = "Comments",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Text(
                    text = "Comments",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            IconButton(
                onClick = {
                    val sendIntent = Intent().apply {
                        action = Intent.ACTION_SEND
                        putExtra(Intent.EXTRA_TEXT, "Watch ${post.authorName}'s Reel on Kindred: ${post.caption}")
                        type = "text/plain"
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "Share Reel"))
                },
                modifier = Modifier
                    .size(48.dp)
                    .background(Color.Black.copy(alpha = 0.35f), CircleShape)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Share reel",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }

            IconButton(
                onClick = onToggleMute,
                modifier = Modifier
                    .size(48.dp)
                    .background(Color.Black.copy(alpha = 0.35f), CircleShape)
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                    contentDescription = if (isMuted) "Unmute" else "Mute",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }

            IconButton(
                onClick = { userPaused = !userPaused },
                modifier = Modifier
                    .size(48.dp)
                    .background(Color.Black.copy(alpha = 0.35f), CircleShape)
            ) {
                Icon(
                    imageVector = if (userPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    contentDescription = if (userPaused) "Play" else "Pause",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }

            if (isOwner) {
                IconButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                        .testTag("delete_video_reel_button_${post.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Delete reel",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            } else if (isModerator && onModeratorDelete != null) {
                IconButton(
                    onClick = { showModeratorDeleteDialog = true },
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                        .testTag("moderator_delete_video_reel_button_${post.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = "Remove reel (Moderator)",
                        tint = Color(0xFFFF6B6B),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        // Thin playback progress bar at the very bottom inside safe area
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .fillMaxWidth()
                .padding(bottom = 6.dp, start = 14.dp, end = 14.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.28f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(playbackProgress.coerceIn(0f, 1f))
                    .background(Color.White)
            )
        }

        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                title = { Text("Delete Video?") },
                text = { Text("Are you sure you want to delete this video? This action cannot be undone.") },
                confirmButton = {
                    Button(
                        onClick = {
                            showDeleteConfirm = false
                            onDelete()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("confirm_delete_video_reel_${post.id}")
                    ) {
                        Text("Delete")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showDeleteConfirm = false },
                        modifier = Modifier.testTag("cancel_delete_video_reel_${post.id}")
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showModeratorDeleteDialog && onModeratorDelete != null) {
            ModeratorDeletePostDialog(
                targetAuthorName = displayAuthorName,
                contentTypeLabel = "reel",
                contentPreview = post.caption,
                onDismiss = { showModeratorDeleteDialog = false },
                onConfirmDelete = { reason, details ->
                    showModeratorDeleteDialog = false
                    onModeratorDelete(reason, details)
                }
            )
        }
    }
}
