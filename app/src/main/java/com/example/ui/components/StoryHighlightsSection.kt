package com.example.ui.components

import android.net.Uri
import android.view.ViewGroup
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.model.StoryHighlight
import com.example.model.StoryItem
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CoralRose
import com.example.util.MediaImageHelper
import com.example.util.VideoClipHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun StoryHighlightsSection(
    highlights: List<StoryHighlight>,
    isOwner: Boolean,
    onOpenHighlight: (StoryHighlight) -> Unit,
    onOpenCreateHighlight: () -> Unit = {},
    onDeleteHighlight: (String) -> Unit = {},
    compactInstagramStyle: Boolean = false,
    modifier: Modifier = Modifier
) {
    var highlightToDelete by remember { mutableStateOf<StoryHighlight?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("story_highlights_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!compactInstagramStyle) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Story Highlights",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (isOwner && highlights.isNotEmpty()) {
                    TextButton(
                        onClick = onOpenCreateHighlight,
                        modifier = Modifier.testTag("add_highlight_text_btn")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add New", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        if (highlights.isEmpty() && !isOwner) {
            if (!compactInstagramStyle) {
                Text(
                    text = "No story highlights added yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(
                    horizontal = if (compactInstagramStyle) 16.dp else 2.dp,
                    vertical = 4.dp
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("highlights_tray_row")
            ) {
                if (!compactInstagramStyle && isOwner) {
                    item(key = "new_highlight_button_leading") {
                        HighlightNewBubble(
                            compactInstagramStyle = false,
                            onClick = onOpenCreateHighlight
                        )
                    }
                }

                itemsIndexed(
                    items = highlights,
                    key = { index, item -> "hl_${index}_${item.id}" }
                ) { _, highlight ->
                    val ringBrush = Brush.linearGradient(
                        colors = if (compactInstagramStyle) {
                            listOf(
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f),
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                            )
                        } else {
                            listOf(
                                CoralRose,
                                ChampagneGold,
                                Color(0xFFFF8A65)
                            )
                        }
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clickable { onOpenHighlight(highlight) }
                            .testTag("highlight_bubble_${highlight.id}")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(66.dp)
                                .clip(CircleShape)
                                .border(
                                    BorderStroke(if (compactInstagramStyle) 1.5.dp else 2.dp, ringBrush),
                                    CircleShape
                                )
                                .padding(3.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            val coverBitmap by produceState<ImageBitmap?>(
                                initialValue = null,
                                key1 = highlight.coverUrl
                            ) {
                                value = if (highlight.coverUrl.startsWith("data:image", ignoreCase = true)) {
                                    withContext(Dispatchers.Default) {
                                        MediaImageHelper.decodeBase64DataUrl(highlight.coverUrl)
                                    }
                                } else {
                                    null
                                }
                            }
                            val isRemoteHttpCover = highlight.coverUrl.startsWith("http://", ignoreCase = true) ||
                                highlight.coverUrl.startsWith("https://", ignoreCase = true)

                            if (coverBitmap != null) {
                                Image(
                                    bitmap = coverBitmap!!,
                                    contentDescription = highlight.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else if (isRemoteHttpCover) {
                                AsyncImage(
                                    model = highlight.coverUrl,
                                    contentDescription = highlight.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = CoralRose,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }

                        Text(
                            text = highlight.title.ifBlank { "Highlight" },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.width(68.dp)
                        )
                    }
                }

                if (compactInstagramStyle && isOwner) {
                    item(key = "new_highlight_button_trailing") {
                        HighlightNewBubble(
                            compactInstagramStyle = true,
                            onClick = onOpenCreateHighlight
                        )
                    }
                }
            }
        }
    }

    highlightToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { highlightToDelete = null },
            title = { Text("Delete Highlight") },
            text = { Text("Are you sure you want to delete '${target.title}'? The original stories will still remain in your archive.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteHighlight(target.id)
                        highlightToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { highlightToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun HighlightNewBubble(
    compactInstagramStyle: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag("create_highlight_bubble")
    ) {
        Box(
            modifier = Modifier
                .size(66.dp)
                .clip(CircleShape)
                .background(
                    if (compactInstagramStyle) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHighest
                )
                .border(
                    border = BorderStroke(
                        width = if (compactInstagramStyle) 1.2.dp else 1.5.dp,
                        color = if (compactInstagramStyle) {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    ),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = "New Highlight",
                tint = if (compactInstagramStyle) MaterialTheme.colorScheme.onSurface else CoralRose,
                modifier = Modifier.size(28.dp)
            )
        }
        Text(
            text = "New",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
            fontWeight = FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateHighlightDialog(
    archivedStories: List<StoryItem>,
    uploadProgress: Float? = null,
    onDismiss: () -> Unit,
    onSaveHighlight: (title: String, coverUrl: String, items: List<StoryItem>, onComplete: (Boolean) -> Unit) -> Unit,
    onSaveHighlightWithResult: ((title: String, coverUrl: String, items: List<StoryItem>, onComplete: (Boolean, String?) -> Unit) -> Unit)? = null,
    onCreateStoryClick: (() -> Unit)? = null
) {
    var title by remember { mutableStateOf("") }
    val selectedKeys = remember { mutableStateListOf<String>() }
    var selectedCoverUrl by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(isSaving) {
        if (isSaving) {
            delay(com.example.data.CloudMediaStorageService.UPLOAD_TIMEOUT_MS + 5_000L)
            if (isSaving) {
                isSaving = false
                errorMsg = "Saving highlight timed out. Please check your connection and try again."
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .testTag("create_highlight_dialog"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Top Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { if (!isSaving) onDismiss() },
                        enabled = !isSaving
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close")
                    }
                    Text(
                        text = "New Story Highlight",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = {
                            if (isSaving) return@Button
                            try {
                                val pickedStories = archivedStories.filterIndexed { idx, s ->
                                    val itemKey = s.id.ifBlank { "arch_idx_$idx" }
                                    itemKey in selectedKeys
                                }
                                if (pickedStories.isEmpty()) {
                                    errorMsg = "Select at least 1 story for this highlight"
                                    return@Button
                                }
                                val finalTitle = title.trim().ifBlank { "Highlights" }
                                val rawCover = selectedCoverUrl.ifBlank {
                                    pickedStories.firstOrNull()?.let { first ->
                                        if (first.mediaType == "VIDEO") {
                                            first.thumbnailDataUrl
                                        } else {
                                            first.thumbnailDataUrl ?: first.mediaDataUrl
                                        }
                                    }.orEmpty()
                                }
                                errorMsg = null
                                isSaving = true
                                val saveWithRes = onSaveHighlightWithResult
                                if (saveWithRes != null) {
                                    saveWithRes(finalTitle, rawCover, pickedStories) { success, errText ->
                                        isSaving = false
                                        if (success) {
                                            onDismiss()
                                        } else {
                                            errorMsg = errText ?: "Could not save highlight. Check your connection or try selecting fewer stories."
                                        }
                                    }
                                } else {
                                    onSaveHighlight(finalTitle, rawCover, pickedStories) { success ->
                                        isSaving = false
                                        if (success) {
                                            onDismiss()
                                        } else {
                                            errorMsg = "Could not save highlight. Check your connection or try selecting fewer stories."
                                        }
                                    }
                                }
                            } catch (t: Throwable) {
                                isSaving = false
                                errorMsg = t.localizedMessage ?: "Failed to save highlight."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CoralRose),
                        enabled = !isSaving && selectedKeys.isNotEmpty(),
                        modifier = Modifier.testTag("save_highlight_btn")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Save")
                        }
                    }
                }

                // Highlight Title Input
                OutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 30) title = it },
                    label = { Text("Highlight Name") },
                    placeholder = { Text("e.g. Trips, Summer, Memories") },
                    singleLine = true,
                    enabled = !isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("highlight_title_input")
                )

                if (isSaving) {
                    val pct = ((uploadProgress ?: 0f).coerceIn(0f, 1f) * 100).toInt()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (uploadProgress != null) {
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { uploadProgress.coerceIn(0f, 1f) },
                                color = CoralRose,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            androidx.compose.material3.LinearProgressIndicator(
                                color = CoralRose,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Text(
                            text = if (pct > 0) "Saving highlight... $pct%" else "Saving highlight...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (errorMsg != null) {
                    Text(
                        text = errorMsg.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Text(
                    text = "Select Stories from Archive (${selectedKeys.size} selected)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )

                if (archivedStories.isEmpty()) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = CoralRose, modifier = Modifier.size(36.dp))
                            Text("No Stories Available Yet", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "Share a photo or video story first so you can curate it into a profile Story Highlight.",
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (onCreateStoryClick != null) {
                                Button(
                                    onClick = onCreateStoryClick,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0095F6)),
                                    modifier = Modifier.testTag("create_highlight_empty_create_story_btn")
                                ) {
                                    Text("Create a Story")
                                }
                            }
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("archive_stories_grid")
                    ) {
                        itemsIndexed(
                            items = archivedStories,
                            key = { idx, item -> "arch_${idx}_${item.id}" }
                        ) { idx, story ->
                            val selectionKey = story.id.ifBlank { "arch_idx_$idx" }
                            val isSelected = selectionKey in selectedKeys
                            val previewSource = story.thumbnailDataUrl?.takeIf {
                                it.startsWith("data:image", ignoreCase = true) ||
                                    it.startsWith("http://", ignoreCase = true) ||
                                    it.startsWith("https://", ignoreCase = true)
                            } ?: if (story.mediaType != "VIDEO") {
                                story.mediaDataUrl?.takeIf {
                                    it.startsWith("data:image", ignoreCase = true) ||
                                        it.startsWith("http://", ignoreCase = true) ||
                                        it.startsWith("https://", ignoreCase = true)
                                }
                            } else {
                                null
                            }

                            val mediaPreview by produceState<ImageBitmap?>(
                                initialValue = null,
                                key1 = previewSource
                            ) {
                                value = if (previewSource != null && previewSource.startsWith("data:image", ignoreCase = true)) {
                                    withContext(Dispatchers.Default) {
                                        MediaImageHelper.decodeBase64DataUrl(previewSource)
                                    }
                                } else {
                                    null
                                }
                            }

                            val isRemotePreview = previewSource != null &&
                                (previewSource.startsWith("http://", ignoreCase = true) || previewSource.startsWith("https://", ignoreCase = true))

                            Box(
                                modifier = Modifier
                                    .height(130.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF201A24))
                                    .border(
                                        width = if (isSelected) 3.dp else 1.dp,
                                        color = if (isSelected) CoralRose else Color.Transparent,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable(enabled = !isSaving) {
                                        errorMsg = null
                                        if (isSelected) {
                                            selectedKeys.remove(selectionKey)
                                        } else {
                                            selectedKeys.add(selectionKey)
                                            if (selectedCoverUrl.isBlank() && previewSource != null) {
                                                selectedCoverUrl = previewSource
                                            }
                                        }
                                    }
                            ) {
                                if (mediaPreview != null) {
                                    Image(
                                        bitmap = mediaPreview!!,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else if (isRemotePreview) {
                                    AsyncImage(
                                        model = previewSource,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (story.mediaType == "VIDEO") Icons.Filled.PlayArrow else Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            tint = Color.White
                                        )
                                    }
                                }

                                if (story.mediaType == "VIDEO") {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color.Black.copy(alpha = 0.65f),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.PlayArrow,
                                                contentDescription = "Video story",
                                                tint = Color.White,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            if (story.mediaDurationSec > 0L) {
                                                Text(
                                                    text = VideoClipHelper.formatDurationLabel(story.mediaDurationSec),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White
                                                )
                                            }
                                        }
                                    }
                                }

                                if (isSelected) {
                                    val isCurrentCover = previewSource != null && previewSource == selectedCoverUrl
                                    if (previewSource != null) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isCurrentCover) CoralRose else Color.Black.copy(alpha = 0.7f),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(6.dp)
                                                .clickable(enabled = !isSaving) {
                                                    selectedCoverUrl = previewSource
                                                }
                                        ) {
                                            Text(
                                                text = if (isCurrentCover) "Cover" else "Set cover",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .clip(CircleShape)
                                            .background(CoralRose),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Color.White, modifier = Modifier.size(16.dp))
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

@Composable
fun HighlightViewerDialog(
    highlight: StoryHighlight,
    isOwner: Boolean,
    onDismiss: () -> Unit,
    onDeleteHighlight: (String) -> Unit = {},
    resolveVideoFile: (suspend (StoryItem) -> Result<File>)? = null
) {
    val stories = highlight.storyItems
    LaunchedEffect(stories.isEmpty()) {
        if (stories.isEmpty()) {
            onDismiss()
        }
    }
    if (stories.isEmpty()) {
        return
    }

    var activeIndex by remember(highlight.id, stories.size) { mutableIntStateOf(0) }
    val safeIndex = activeIndex.coerceIn(0, stories.lastIndex)
    val currentStory = stories[safeIndex]
    var isHeldPaused by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember(highlight.id) { mutableStateOf(false) }
    val isPaused = isHeldPaused || showDeleteConfirm

    var resolvedVideo by remember(highlight.id, safeIndex, currentStory.id) { mutableStateOf<File?>(null) }
    var isLoadingVideo by remember(highlight.id, safeIndex, currentStory.id) { mutableStateOf(false) }
    var activeVideoView by remember { mutableStateOf<VideoView?>(null) }
    var videoProgress by remember(highlight.id, safeIndex, currentStory.id) { mutableFloatStateOf(0f) }

    val storyDurationMs = 5_000L
    val timerStepMs = 50L
    var elapsedMs by remember(highlight.id, safeIndex, currentStory.id) { mutableLongStateOf(0L) }

    val latestSafeIndex by rememberUpdatedState(safeIndex)
    val latestLastIndex by rememberUpdatedState(stories.lastIndex)
    val latestIsPaused by rememberUpdatedState(isPaused)
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    LaunchedEffect(highlight.id, safeIndex, currentStory.id) {
        elapsedMs = 0L
        videoProgress = 0f
        if (currentStory.mediaType == "VIDEO" && resolveVideoFile != null) {
            isLoadingVideo = true
            resolvedVideo = resolveVideoFile(currentStory).getOrNull()
            isLoadingVideo = false
        } else {
            resolvedVideo = null
            isLoadingVideo = false
        }
    }

    // Smooth timer loop for photos (or video thumbnail fallback)
    LaunchedEffect(highlight.id, safeIndex, currentStory.id, isPaused, isLoadingVideo, resolvedVideo) {
        val shouldRunTimer = currentStory.mediaType != "VIDEO" || (!isLoadingVideo && resolvedVideo == null)
        if (shouldRunTimer && !isPaused) {
            while (elapsedMs < storyDurationMs) {
                delay(timerStepMs)
                if (!isPaused) {
                    elapsedMs += timerStepMs
                }
            }
            if (safeIndex < stories.lastIndex) {
                activeIndex = safeIndex + 1
            } else {
                onDismiss()
            }
        }
    }

    // Video progress ticker & pause/resume sync
    LaunchedEffect(highlight.id, safeIndex, currentStory.id, isPaused, activeVideoView) {
        val vv = activeVideoView
        if (currentStory.mediaType == "VIDEO" && vv != null) {
            if (isPaused) {
                runCatching { vv.pause() }
            } else {
                runCatching { vv.start() }
                while (!isPaused) {
                    val dur = runCatching { vv.duration }.getOrDefault(0)
                    val pos = runCatching { vv.currentPosition }.getOrDefault(0)
                    if (dur > 0) {
                        videoProgress = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    }
                    delay(50L)
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("highlight_viewer_dialog")
        ) {
            // Top Header: Segmented Progress Bars + Highlight Title + Delete/Close
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    stories.indices.forEach { index ->
                        val pVal = when {
                            index < safeIndex -> 1f
                            index == safeIndex -> {
                                if (currentStory.mediaType == "VIDEO" && resolvedVideo != null) {
                                    videoProgress
                                } else {
                                    (elapsedMs.toFloat() / storyDurationMs.toFloat()).coerceIn(0f, 1f)
                                }
                            }
                            else -> 0f
                        }
                        LinearProgressIndicator(
                            progress = { pVal },
                            modifier = Modifier
                                .weight(1f)
                                .height(2.5.dp)
                                .clip(CircleShape),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.35f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val coverBitmap by produceState<ImageBitmap?>(
                            initialValue = null,
                            key1 = highlight.coverUrl
                        ) {
                            value = if (highlight.coverUrl.startsWith("data:image", ignoreCase = true)) {
                                withContext(Dispatchers.Default) {
                                    MediaImageHelper.decodeBase64DataUrl(highlight.coverUrl)
                                }
                            } else {
                                null
                            }
                        }
                        val isRemoteCover = highlight.coverUrl.startsWith("http://", ignoreCase = true) ||
                            highlight.coverUrl.startsWith("https://", ignoreCase = true)

                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(CoralRose),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                coverBitmap != null -> Image(
                                    bitmap = coverBitmap!!,
                                    contentDescription = highlight.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                isRemoteCover -> AsyncImage(
                                    model = highlight.coverUrl,
                                    contentDescription = highlight.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                else -> Icon(
                                    Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = highlight.title,
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${safeIndex + 1} of ${stories.size}",
                                color = Color.White.copy(alpha = 0.75f),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isOwner) {
                            IconButton(
                                onClick = { showDeleteConfirm = true },
                                modifier = Modifier.testTag("delete_highlight_button")
                            ) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete Highlight", tint = Color.White)
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("close_highlight_viewer_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }
                }
            }

            // Media Area
            val displayImageSource = if (currentStory.mediaType == "VIDEO") {
                currentStory.thumbnailDataUrl
                    ?.takeIf { it.startsWith("data:image", ignoreCase = true) || it.startsWith("http", ignoreCase = true) }
            } else {
                currentStory.mediaDataUrl
                    ?.takeIf { it.startsWith("data:image", ignoreCase = true) || it.startsWith("http", ignoreCase = true) }
                    ?: currentStory.thumbnailDataUrl
                        ?.takeIf { it.startsWith("data:image", ignoreCase = true) || it.startsWith("http", ignoreCase = true) }
            }

            val imageBitmap by produceState<ImageBitmap?>(
                initialValue = null,
                key1 = displayImageSource
            ) {
                value = if (displayImageSource != null && displayImageSource.startsWith("data:image", ignoreCase = true)) {
                    withContext(Dispatchers.Default) {
                        MediaImageHelper.decodeBase64DataUrl(displayImageSource)
                    }
                } else {
                    null
                }
            }
            val isRemoteImage = displayImageSource != null &&
                (displayImageSource.startsWith("http://", ignoreCase = true) || displayImageSource.startsWith("https://", ignoreCase = true))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF14101A)),
                contentAlignment = Alignment.Center
            ) {
                val vidFile = resolvedVideo
                if (currentStory.mediaType == "VIDEO" && vidFile != null) {
                    key(highlight.id, safeIndex, vidFile.absolutePath) {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    setVideoURI(Uri.fromFile(vidFile))
                                    setOnPreparedListener { mp ->
                                        mp.isLooping = false
                                        activeVideoView = this
                                        if (!latestIsPaused) start()
                                    }
                                    setOnCompletionListener {
                                        if (latestSafeIndex < latestLastIndex) {
                                            activeIndex = latestSafeIndex + 1
                                        } else {
                                            latestOnDismiss()
                                        }
                                    }
                                }
                            },
                            onRelease = {
                                if (activeVideoView == it) activeVideoView = null
                                runCatching { it.stopPlayback() }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else if (imageBitmap != null) {
                    Image(
                        bitmap = imageBitmap!!,
                        contentDescription = currentStory.caption ?: "Highlight story",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (isLoadingVideo) {
                        CircularProgressIndicator(color = CoralRose)
                    }
                } else if (isRemoteImage) {
                    AsyncImage(
                        model = displayImageSource,
                        contentDescription = currentStory.caption ?: "Highlight story",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (isLoadingVideo) {
                        CircularProgressIndicator(color = CoralRose)
                    }
                } else if (isLoadingVideo) {
                    CircularProgressIndicator(color = CoralRose)
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (currentStory.mediaType == "VIDEO") Icons.Filled.PlayArrow else Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = CoralRose,
                            modifier = Modifier.size(54.dp)
                        )
                        if (!currentStory.caption.isNullOrBlank()) {
                            Text(
                                text = currentStory.caption,
                                color = Color.White,
                                style = MaterialTheme.typography.bodyLarge,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp)
                            )
                        }
                    }
                }

                // Touch navigation: tap left to go back, tap right to advance, hold to pause
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(highlight.id, safeIndex) {
                            detectTapGestures(
                                onPress = {
                                    isHeldPaused = true
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        isHeldPaused = false
                                    }
                                },
                                onTap = { offset ->
                                    if (offset.x < size.width * 0.35f) {
                                        if (safeIndex > 0) activeIndex = safeIndex - 1
                                    } else {
                                        if (safeIndex < stories.lastIndex) {
                                            activeIndex = safeIndex + 1
                                        } else {
                                            onDismiss()
                                        }
                                    }
                                }
                            )
                        }
                )

                if (!currentStory.caption.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(16.dp)
                            .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = currentStory.caption,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Highlight?") },
            text = { Text("Are you sure you want to delete '${highlight.title}'? The original stories will still remain in your archive.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteHighlight(highlight.id)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
