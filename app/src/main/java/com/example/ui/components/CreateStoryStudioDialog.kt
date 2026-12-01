package com.example.ui.components

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Size
import android.view.ViewGroup
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.model.PublicProfile
import com.example.util.PreparedVideoUpload
import com.example.util.StoryAudioMuxer
import com.example.util.StoryEmojiPlacement
import com.example.util.StoryMusicTrack
import com.example.util.StoryOverlayCompositor
import com.example.util.MediaImageHelper
import com.example.util.VideoClipHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private const val MAX_STORY_VIDEO_SECONDS = 30
private val StoryInstagramBlue = Color(0xFF0095F6)

private enum class StoryCaptureMode {
    PHOTO,
    VIDEO
}

/** Which screen the composer opens on: the camera roll grid or the live camera. */
private enum class StoryStartScreen {
    GALLERY,
    CAMERA
}

private data class StoryGalleryItem(
    val uri: Uri,
    val isVideo: Boolean,
    val durationMs: Long,
    val dateAddedSeconds: Long
)

private const val MAX_STORY_FRAMES = 10

/** Story editor tools, mirroring the rail Instagram shows above the caption field. */
private enum class StoryEditorTool {
    NONE,
    FILTERS,
    EMOJI,
    MUSIC
}

/** One emoji sticker placed on the story frame, positioned as a fraction of the canvas. */
private data class StoryEmojiSticker(
    val emoji: String,
    val x: Float,
    val y: Float
)

private val storyEmojiPalette = listOf(
    "😀", "😍", "😂", "🥳", "😎", "🤩",
    "😭", "😮", "😴", "🔥", "✨", "💯",
    "❤️", "💔", "🎉", "🎵", "🌈", "☀️",
    "🌙", "⭐", "🍕", "☕", "🐶", "👑"
)

/** Fictional tracks for the music sticker; no licensed audio is bundled. */
private val storyMusicCatalog = listOf(
    StoryMusicTrack("Golden Hour", "Kindred Sessions"),
    StoryMusicTrack("Late Drive", "Neon Coast"),
    StoryMusicTrack("Soft Focus", "Mellow Fields"),
    StoryMusicTrack("City Lights", "Avenue 12"),
    StoryMusicTrack("Sunday Morning", "Paper Planes"),
    StoryMusicTrack("Afterglow", "Harbour Line")
)

private fun storyMediaPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

/** True when the user shared the whole camera roll rather than only picked items (Android 14+). */
private fun hasFullStoryMediaAccess(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val imagesGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_MEDIA_IMAGES
        ) == PackageManager.PERMISSION_GRANTED
        val videosGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_MEDIA_VIDEO
        ) == PackageManager.PERMISSION_GRANTED
        return imagesGranted || videosGranted
    }
    return ContextCompat.checkSelfPermission(
        context, Manifest.permission.READ_EXTERNAL_STORAGE
    ) == PackageManager.PERMISSION_GRANTED
}

private fun hasStoryMediaPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val imagesGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_MEDIA_IMAGES
        ) == PackageManager.PERMISSION_GRANTED
        val videosGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_MEDIA_VIDEO
        ) == PackageManager.PERMISSION_GRANTED
        // Android 14+ lets the user share only selected items; that still gives us a grid.
        val partialGranted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ) == PackageManager.PERMISSION_GRANTED
        // Either grant is enough: the grid simply shows the media types the user allowed.
        return imagesGranted || videosGranted || partialGranted
    }
    return ContextCompat.checkSelfPermission(
        context, Manifest.permission.READ_EXTERNAL_STORAGE
    ) == PackageManager.PERMISSION_GRANTED
}

/** Recent camera-roll photos and videos, newest first, for the story gallery grid. */
private fun loadRecentStoryMedia(context: Context, limit: Int): List<StoryGalleryItem> {
    val items = ArrayList<StoryGalleryItem>(limit)
    runCatching {
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED),
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            while (items.size < limit && cursor.moveToNext()) {
                val id = cursor.getLong(0)
                items += StoryGalleryItem(
                    uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                    isVideo = false,
                    durationMs = 0L,
                    dateAddedSeconds = cursor.getLong(1)
                )
            }
        }
    }
    runCatching {
        context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.DURATION
            ),
            null,
            null,
            "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            while (items.size < limit * 2 && cursor.moveToNext()) {
                val id = cursor.getLong(0)
                items += StoryGalleryItem(
                    uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                    isVideo = true,
                    durationMs = cursor.getLong(2),
                    dateAddedSeconds = cursor.getLong(1)
                )
            }
        }
    }
    // Some devices keep duplicate MediaStore rows for one file, and a duplicated key would
    // crash the lazy grid ("Key was already used") rather than just repeat a tile.
    return items
        .distinctBy { it.uri }
        .sortedByDescending { it.dateAddedSeconds }
        .take(limit)
}

private fun formatStoryDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1_000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private class CaptureStoryVideoContract : ActivityResultContracts.CaptureVideo() {
    override fun createIntent(context: Context, input: Uri): Intent {
        return super.createIntent(context, input).apply {
            putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1)
            putExtra(MediaStore.EXTRA_DURATION_LIMIT, MAX_STORY_VIDEO_SECONDS)
        }
    }
}

/** Instagram-style segmented control for the capture mode. */
@Composable
private fun StoryModePill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = when {
            selected -> Color.Black
            enabled -> Color.White.copy(alpha = 0.85f)
            else -> Color.White.copy(alpha = 0.4f)
        },
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Color.White else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp)
            .testTag("story_mode_${label.lowercase()}")
    )
}

/** Camera-roll first screen: recent photos/videos, a Camera tile and multi-frame selection. */
@Composable
private fun StoryGalleryScreen(
    items: List<StoryGalleryItem>,
    isLoading: Boolean,
    hasAccess: Boolean,
    selectionMode: Boolean,
    selected: List<StoryGalleryItem>,
    onClose: () -> Unit,
    onToggleSelectionMode: () -> Unit,
    onCamera: () -> Unit,
    onItemClick: (StoryGalleryItem) -> Unit,
    onToggleItem: (StoryGalleryItem) -> Unit,
    onRequestAccess: () -> Unit,
    onOpenSystemPicker: () -> Unit,
    onPostSelected: () -> Unit,
    errorMessage: String?,
    noticeMessage: String?,
    onDismissError: () -> Unit,
    onDismissNotice: () -> Unit,
    partialAccess: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Close story composer", tint = Color.White)
            }
            Text(
                text = "New story",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            if (hasAccess && !isLoading) {
                Text(
                    text = if (selectionMode) "Cancel" else "Select",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable(onClick = onToggleSelectionMode)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("story_select_toggle")
                )
            } else {
                // Keeps "New story" centred while the grid has nothing to select.
                Spacer(modifier = Modifier.width(64.dp))
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            errorMessage?.let { message ->
                StoryGalleryBanner(text = message, isError = true, onDismiss = onDismissError)
            }
            noticeMessage?.let { message ->
                StoryGalleryBanner(text = message, isError = false, onDismiss = onDismissNotice)
            }
        }

        when {
            !hasAccess -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Allow access to your photos and videos to pick a story frame",
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onRequestAccess,
                        colors = ButtonDefaults.buttonColors(containerColor = StoryInstagramBlue)
                    ) {
                        Text("Allow access")
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(onClick = onOpenSystemPicker) {
                        Text("Choose from Gallery", color = Color.White)
                    }
                }
            }

            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = StoryInstagramBlue)
                }
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        // Without this the last row sits under a 3-button navigation bar.
                        .windowInsetsPadding(WindowInsets.navigationBars),
                    contentPadding = PaddingValues(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    item(key = "camera_tile") {
                        StoryCameraTile(onClick = onCamera)
                    }
                    items(items, key = { it.uri.toString() }) { item ->
                        val selectedIndex = selected.indexOfFirst { it.uri == item.uri }
                        StoryGalleryTile(
                            item = item,
                            selectionIndex = if (selectedIndex >= 0) selectedIndex + 1 else null,
                            selectionMode = selectionMode,
                            onClick = { if (selectionMode) onToggleItem(item) else onItemClick(item) }
                        )
                    }
                    if (items.isEmpty()) {
                        item(key = "empty_camera_roll", span = { GridItemSpan(maxLineSpan) }) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = if (partialAccess) "You've shared only some items" else "No photos or videos yet",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = if (partialAccess) {
                                        "Kindred can only see the items you picked. Choose more from your gallery, or tap Camera to take a new one."
                                    } else {
                                        "Tap Camera above to take a photo or video for your story."
                                    },
                                    color = Color.White.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center
                                )
                                if (partialAccess) {
                                    Button(
                                        onClick = onRequestAccess,
                                        colors = ButtonDefaults.buttonColors(containerColor = StoryInstagramBlue)
                                    ) {
                                        Text("Choose photos")
                                    }
                                    OutlinedButton(onClick = onOpenSystemPicker) {
                                        Text("Choose from Gallery", color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (selectionMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (selected.isEmpty()) {
                        "Select frames"
                    } else {
                        "${selected.size} of $MAX_STORY_FRAMES selected"
                    },
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onPostSelected,
                    enabled = selected.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = StoryInstagramBlue, contentColor = Color.White)
                ) {
                    Text(
                        text = if (selected.isEmpty()) "Add to story" else "Add to story (${selected.size})",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/** Inline message strip used by the gallery screen for upload errors and selection notices. */
@Composable
private fun StoryGalleryBanner(text: String, isError: Boolean, onDismiss: () -> Unit) {
    val container = if (isError) MaterialTheme.colorScheme.errorContainer else Color(0xFF262626)
    val content = if (isError) MaterialTheme.colorScheme.onErrorContainer else Color.White
    Surface(
        color = container,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .testTag(if (isError) "story_gallery_error_banner" else "story_gallery_notice_banner")
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = text,
                color = content,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Dismiss message",
                    tint = content,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun StoryCameraTile(onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .aspectRatio(1f)
            .background(Color(0xFF262626))
            .clickable(onClick = onClick)
            .testTag("story_camera_tile"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.PhotoCamera,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(30.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Camera",
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun StoryGalleryTile(
    item: StoryGalleryItem,
    selectionIndex: Int?,
    selectionMode: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .background(Color(0xFF1C1C1E))
            .clickable(onClick = onClick)
    ) {
        StoryMediaThumbnail(
            uri = item.uri,
            isVideo = item.isVideo,
            modifier = Modifier.fillMaxSize()
        )
        if (item.isVideo && item.durationMs > 0L) {
            Text(
                text = formatStoryDuration(item.durationMs),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
        if (selectionMode) {
            if (selectionIndex != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.25f))
                        .border(3.dp, StoryInstagramBlue)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (selectionIndex != null) StoryInstagramBlue else Color.Black.copy(alpha = 0.35f))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selectionIndex != null) {
                    Text(
                        text = selectionIndex.toString(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryMediaThumbnail(uri: Uri, isVideo: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (isVideo) {
        val frame by produceState<android.graphics.Bitmap?>(initialValue = null, uri) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching {
                        context.contentResolver.loadThumbnail(uri, Size(240, 240), null)
                    }.getOrNull()
                } else {
                    null
                }
            }
        }
        val bitmap = frame
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        } else {
            Box(
                modifier = modifier.background(Color(0xFF2A2A2A)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Videocam,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    } else {
        AsyncImage(
            model = uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    }
}

/** Draggable emoji sticker on the story frame; tapping it removes it. */
@Composable
private fun StoryEmojiStickerOverlay(
    sticker: StoryEmojiSticker,
    canvasSize: IntSize,
    onMove: (Float, Float) -> Unit,
    onRemove: () -> Unit
) {
    if (canvasSize.width <= 0 || canvasSize.height <= 0) return
    val density = LocalDensity.current
    val fontPx = canvasSize.width * StoryOverlayCompositor.EMOJI_SIZE_FRACTION
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (sticker.x * canvasSize.width - fontPx / 2f).toInt(),
                    (sticker.y * canvasSize.height - fontPx / 2f).toInt()
                )
            }
            .pointerInput(canvasSize.width, canvasSize.height) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onMove(
                        dragAmount.x / canvasSize.width,
                        dragAmount.y / canvasSize.height
                    )
                }
            }
            .clickable(onClick = onRemove)
            .testTag("story_emoji_sticker"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = sticker.emoji,
            fontSize = with(density) { fontPx.toSp() }
        )
    }
}

/** Music sticker drawn on the frame; the same pill is baked in by the compositor. */
@Composable
private fun StoryMusicStickerOverlay(track: StoryMusicTrack, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("story_music_sticker"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.MusicNote,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
        Column {
            Text(
                text = track.title,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = track.artist,
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun StoryToolPill(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) Color.White else Color.Black.copy(alpha = 0.45f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("story_tool_${label.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) Color.Black else Color.White,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            color = if (active) Color.Black else Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun StoryFilterPanel(
    thumbnail: ImageBitmap?,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("story_filter_panel"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Filters",
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelSmall
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(count = StoryOverlayCompositor.filters.size) { index ->
                val preset = StoryOverlayCompositor.filters[index]
                val selected = index == selectedIndex
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) Color.White else Color.White.copy(alpha = 0.3f),
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelect(index) }
                            .testTag("story_filter_${preset.label.lowercase()}")
                    ) {
                        if (thumbnail != null) {
                            Image(
                                bitmap = thumbnail,
                                contentDescription = preset.label,
                                contentScale = ContentScale.Crop,
                                colorFilter = ColorFilter.colorMatrix(ColorMatrix(preset.values)),
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Text(
                        text = preset.label,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryEmojiPanel(
    hasStickers: Boolean,
    onPick: (String) -> Unit,
    onClear: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("story_emoji_panel"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Stickers",
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.labelSmall
            )
            if (hasStickers) {
                Text(
                    text = "Clear all",
                    color = StoryInstagramBlue,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable(onClick = onClear)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .testTag("story_emoji_clear")
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(count = storyEmojiPalette.size) { index ->
                Text(
                    text = storyEmojiPalette[index],
                    fontSize = 26.sp,
                    modifier = Modifier
                        .clickable { onPick(storyEmojiPalette[index]) }
                        .padding(6.dp)
                        .testTag("story_emoji_option")
                )
            }
        }
        Text(
            text = "Drag a sticker to move it, tap it to remove it",
            color = Color.White.copy(alpha = 0.6f),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun StoryMusicPanel(
    selected: StoryMusicTrack?,
    onSelect: (StoryMusicTrack?) -> Unit,
    audioLabel: String?,
    showStickerCatalog: Boolean,
    audioHint: String,
    onPickAudio: () -> Unit,
    onClearAudio: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("story_music_panel"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = if (showStickerCatalog) "Music sticker" else "Audio",
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelSmall
        )
        if (showStickerCatalog) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    StoryMusicChip(
                        label = "No music",
                        selected = selected == null,
                        onClick = { onSelect(null) }
                    )
                }
                items(count = storyMusicCatalog.size) { index ->
                    val track = storyMusicCatalog[index]
                    StoryMusicChip(
                        label = "${track.title} · ${track.artist}",
                        selected = selected == track,
                        onClick = { onSelect(track) }
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StoryMusicChip(
                label = audioLabel?.let { "Audio: $it" } ?: "Add audio from device",
                selected = audioLabel != null,
                onClick = onPickAudio,
                tag = "story_audio_pick"
            )
            if (audioLabel != null) {
                IconButton(onClick = onClearAudio, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Remove audio",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        Text(
            text = audioHint,
            color = Color.White.copy(alpha = 0.6f),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun StoryMusicChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String = "story_music_option"
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Color.White else Color.Black.copy(alpha = 0.45f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
fun CreateStoryStudioDialog(
    myProfile: PublicProfile?,
    currentUserId: String,
    uploadProgress: Float? = null,
    onPostPhotoStory: (photoDataUrl: String, caption: String, onComplete: (Boolean) -> Unit) -> Unit,
    onPostVideoStory: (prepared: PreparedVideoUpload, caption: String, onComplete: (Boolean) -> Unit) -> Unit,
    onPostPhotoStoryWithResult: ((photoDataUrl: String, caption: String, onComplete: (Boolean, String?) -> Unit) -> Unit)? = null,
    onPostVideoStoryWithResult: ((prepared: PreparedVideoUpload, caption: String, onComplete: (Boolean, String?) -> Unit) -> Unit)? = null,
    onStatusMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var captureMode by remember { mutableStateOf(StoryCaptureMode.PHOTO) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var flashEnabled by remember { mutableStateOf(false) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }

    var isPreparingMedia by remember { mutableStateOf(false) }
    var isPublishing by remember { mutableStateOf(false) }
    var capturedPhotoDataUrl by remember { mutableStateOf<String?>(null) }
    var capturedVideo by remember { mutableStateOf<PreparedVideoUpload?>(null) }
    var captionDraft by remember { mutableStateOf("") }
    var previewError by remember { mutableStateOf<String?>(null) }
    var publishLabel by remember { mutableStateOf<String?>(null) }

    // Story editor: filter, emoji stickers and a music sticker, baked into the frame on share.
    var editorTool by remember { mutableStateOf(StoryEditorTool.NONE) }
    var storyFilterIndex by remember { mutableStateOf(0) }
    var storyEmojis by remember { mutableStateOf<List<StoryEmojiSticker>>(emptyList()) }
    var storyMusic by remember { mutableStateOf<StoryMusicTrack?>(null) }
    // Frames queued by Select mode; they are posted together from the editor preview.
    var batchFrames by remember { mutableStateOf<List<StoryGalleryItem>>(emptyList()) }
    var storyAudioUri by remember { mutableStateOf<Uri?>(null) }
    var storyAudioLabel by remember { mutableStateOf<String?>(null) }
    // Set while the share waits for the user to choose what to do about failed audio.
    var audioFailure by remember { mutableStateOf<String?>(null) }
    var audioDecision by remember {
        mutableStateOf<kotlinx.coroutines.CompletableDeferred<Boolean>?>(null)
    }
    var photoCanvasSize by remember { mutableStateOf(IntSize.Zero) }

    fun resetStoryEdits() {
        editorTool = StoryEditorTool.NONE
        storyFilterIndex = 0
        storyEmojis = emptyList()
        storyMusic = null
        storyAudioUri = null
        storyAudioLabel = null
    }

    // The composer opens on the camera roll, like tapping + -> Story.
    var startScreen by remember { mutableStateOf(StoryStartScreen.GALLERY) }
    var hasMediaAccess by remember { mutableStateOf(hasStoryMediaPermission(context)) }
    var mediaPermissionRequested by remember { mutableStateOf(false) }
    var galleryItems by remember { mutableStateOf<List<StoryGalleryItem>>(emptyList()) }
    var isLoadingGallery by remember { mutableStateOf(true) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedItems by remember { mutableStateOf<List<StoryGalleryItem>>(emptyList()) }
    var galleryNotice by remember { mutableStateOf<String?>(null) }
    var hasFullMediaAccess by remember { mutableStateOf(hasFullStoryMediaAccess(context)) }

    var pendingSystemPhotoFile by remember { mutableStateOf<File?>(null) }
    var pendingSystemVideoFile by remember { mutableStateOf<File?>(null) }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var isRecordingVideo by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableStateOf(0) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        permissionRequestedOnce = true
        hasCameraPermission = grants[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasAudioPermission = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    val mediaPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        mediaPermissionRequested = true
        hasMediaAccess = hasStoryMediaPermission(context)
        hasFullMediaAccess = hasFullStoryMediaAccess(context)
    }

    // Android 14 re-evaluates partial access while the app is backgrounded (and Settings can
    // grant or revoke it), so re-read both values on resume instead of trusting the ones
    // captured when the composer opened.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMediaAccess = hasStoryMediaPermission(context)
                hasFullMediaAccess = hasFullStoryMediaAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(startScreen) {
        if (startScreen != StoryStartScreen.CAMERA) return@LaunchedEffect
        if (!hasCameraPermission && !permissionRequestedOnce) {
            permissionsLauncher.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            )
        }
    }

    LaunchedEffect(startScreen, hasMediaAccess) {
        if (startScreen != StoryStartScreen.GALLERY) return@LaunchedEffect
        if (!hasMediaAccess) {
            isLoadingGallery = false
            if (!mediaPermissionRequested) {
                mediaPermissionRequested = true
                mediaPermissionsLauncher.launch(storyMediaPermissions())
            }
            return@LaunchedEffect
        }
        isLoadingGallery = true
        galleryItems = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            loadRecentStoryMedia(context, 60)
        }
        isLoadingGallery = false
    }

    DisposableEffect(Unit) {
        onDispose {
            VideoClipHelper.cleanupPreparedUpload(capturedVideo)
            com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(pendingSystemPhotoFile)
            com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(pendingSystemVideoFile)
        }
    }

    fun processPhotoUri(uri: Uri, tempSourceFile: File? = null) {
        scope.launch {
            isPreparingMedia = true
            previewError = null
            val dataUrl = try {
                MediaImageHelper.compressUriForFeedPostDataUrl(
                    context = context,
                    uri = uri,
                    maxDim = 1080,
                    maxRawBytes = 220_000
                )
            } finally {
                com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(tempSourceFile)
            }
            isPreparingMedia = false
            if (dataUrl != null) {
                VideoClipHelper.cleanupPreparedUpload(capturedVideo)
                capturedVideo = null
                capturedPhotoDataUrl = dataUrl
                resetStoryEdits()
            } else {
                previewError = "Could not load selected photo."
            }
        }
    }

    fun processVideoUri(uri: Uri, tempSourceFile: File? = null) {
        scope.launch {
            isPreparingMedia = true
            previewError = null
            val res = try {
                VideoClipHelper.prepareVideoForUpload(
                    context = context,
                    uri = uri,
                    cacheKey = "story_cam_${System.currentTimeMillis()}"
                )
            } finally {
                com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(tempSourceFile)
            }
            isPreparingMedia = false
            res.onSuccess { clip ->
                VideoClipHelper.cleanupPreparedUpload(capturedVideo)
                capturedPhotoDataUrl = null
                capturedVideo = clip
                resetStoryEdits()
            }.onFailure { err ->
                previewError = err.localizedMessage ?: "Could not prepare story video."
            }
        }
    }

    val takeSystemPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val file = pendingSystemPhotoFile
        pendingSystemPhotoFile = null
        if (saved && file != null && file.exists() && file.length() > 0L) {
            processPhotoUri(Uri.fromFile(file), tempSourceFile = file)
        } else {
            com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(file)
        }
    }

    val captureSystemVideoLauncher = rememberLauncherForActivityResult(
        contract = CaptureStoryVideoContract()
    ) { saved ->
        val file = pendingSystemVideoFile
        pendingSystemVideoFile = null
        if (saved && file != null && file.exists() && file.length() > 0L) {
            processVideoUri(Uri.fromFile(file), tempSourceFile = file)
        } else {
            com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(file)
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            if (mime.startsWith("video/")) {
                processVideoUri(uri)
            } else {
                processPhotoUri(uri)
            }
        }
    }

    // Real audio for video frames: the picked file replaces the clip's own sound track.
    val storyAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            storyAudioUri = uri
            storyAudioLabel = runCatching {
                context.contentResolver
                    .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            }.getOrNull() ?: uri.lastPathSegment ?: "Selected audio"
        }
    }

    LaunchedEffect(hasCameraPermission, useFrontCamera, captureMode, startScreen) {
        if (startScreen != StoryStartScreen.CAMERA) {
            // Release the camera while the gallery is showing.
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
            return@LaunchedEffect
        }
        if (!hasCameraPermission) return@LaunchedEffect
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        try {
            val cameraProvider = cameraProviderFuture.get()
            cameraProvider.unbindAll()

            val preview = Preview.Builder().build().also {
                previewViewRef?.let { pv -> it.setSurfaceProvider(pv.surfaceProvider) }
            }

            val cameraSelector = if (useFrontCamera) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            if (captureMode == StoryCaptureMode.PHOTO) {
                val cap = ImageCapture.Builder()
                    .setFlashMode(if (flashEnabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
                    .build()
                imageCapture = cap
                cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, cap)
            } else {
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(Quality.HD, androidx.camera.video.FallbackStrategy.higherQualityOrLowerThan(Quality.SD)))
                    .build()
                val vCap = VideoCapture.withOutput(recorder)
                videoCapture = vCap
                cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, vCap)
            }
        } catch (e: Exception) {
            previewError = "Camera setup failed: ${e.localizedMessage}"
        }
    }

    // Drives the Instagram-style recording timer; the loop stops when recording stops.
    LaunchedEffect(isRecordingVideo) {
        recordingSeconds = 0
        if (!isRecordingVideo) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            recordingSeconds++
        }
    }

    fun capturePhotoX() {
        val cap = imageCapture ?: return
        val photoFile = File(context.cacheDir, "story_photo_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()
        cap.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    processPhotoUri(Uri.fromFile(photoFile), tempSourceFile = photoFile)
                }
                override fun onError(exception: ImageCaptureException) {
                    com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(photoFile)
                    runCatching {
                        val (file, uri) = VideoClipHelper.createCaptureStoryPhotoUri(context)
                        pendingSystemPhotoFile = file
                        takeSystemPhotoLauncher.launch(uri)
                    }
                }
            }
        )
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun toggleVideoRecordingX() {
        val vCap = videoCapture ?: return
        val recording = activeRecording
        if (recording != null) {
            recording.stop()
            activeRecording = null
            isRecordingVideo = false
            return
        }

        val videoFile = File(context.cacheDir, "story_video_${System.currentTimeMillis()}.mp4")
        val outputOptions = FileOutputOptions.Builder(videoFile).build()
        activeRecording = vCap.output
            .prepareRecording(context, outputOptions)
            .apply { if (hasAudioPermission) withAudioEnabled() }
            .start(ContextCompat.getMainExecutor(context)) { recordEvent ->
                when (recordEvent) {
                    is VideoRecordEvent.Start -> {
                        isRecordingVideo = true
                    }
                    is VideoRecordEvent.Finalize -> {
                        isRecordingVideo = false
                        activeRecording = null
                        if (!recordEvent.hasError()) {
                            processVideoUri(Uri.fromFile(videoFile), tempSourceFile = videoFile)
                        } else {
                            com.example.data.CloudMediaStorageService.cleanupTempFileBestEffort(videoFile)
                            onStatusMessage("Video recording failed")
                        }
                    }
                    else -> Unit
                }
            }
    }

    suspend fun publishGalleryPhotoFrame(dataUrl: String, caption: String): String? =
        kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            var finished = false
            fun finish(error: String?) {
                if (finished) return
                finished = true
                if (continuation.isActive) continuation.resumeWith(Result.success(error))
            }
            val withResult = onPostPhotoStoryWithResult
            if (withResult != null) {
                withResult(dataUrl, caption) { success, message ->
                    finish(if (success) null else (message ?: "Failed to upload photo story"))
                }
            } else {
                onPostPhotoStory(dataUrl, caption) { success ->
                    finish(if (success) null else "Failed to upload photo story")
                }
            }
        }

    suspend fun publishGalleryVideoFrame(prepared: PreparedVideoUpload, caption: String): String? =
        kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            var finished = false
            fun finish(error: String?) {
                if (finished) return
                finished = true
                if (continuation.isActive) continuation.resumeWith(Result.success(error))
            }
            val withResult = onPostVideoStoryWithResult
            if (withResult != null) {
                withResult(prepared, caption) { success, message ->
                    finish(if (success) null else (message ?: "Failed to upload video story"))
                }
            } else {
                onPostVideoStory(prepared, caption) { success ->
                    finish(if (success) null else "Failed to upload video story")
                }
            }
        }

    /**
     * Prepares one selected camera-roll item and posts it as a story frame, baking the editor's
     * filter and emoji stickers into photo frames first. Returns an error message or null.
     */
    suspend fun publishOneGalleryFrame(
        item: StoryGalleryItem,
        filterIndex: Int = 0,
        emojis: List<StoryEmojiPlacement> = emptyList(),
        caption: String = ""
    ): String? {
        if (item.isVideo) {
            val prepared = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                VideoClipHelper.prepareVideoForUpload(
                    context = context,
                    uri = item.uri,
                    cacheKey = "story_frame_${System.currentTimeMillis()}"
                )
            }.getOrElse { err -> return err.localizedMessage ?: "Could not prepare story video." }
            return try {
                kotlinx.coroutines.withTimeout(
                    com.example.data.CloudMediaStorageService.UPLOAD_TIMEOUT_MS + 5_000L
                ) {
                    // Video frames post as recorded; the editor cannot bake into them.
                    publishGalleryVideoFrame(prepared, caption)
                }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                "Upload timed out. Check network connection."
            } finally {
                VideoClipHelper.cleanupPreparedUpload(prepared)
            }
        }
        val dataUrl = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val hasEdits = filterIndex != 0 || emojis.isNotEmpty()
            if (hasEdits) {
                val base = MediaImageHelper.decodeUriToBitmap(context, item.uri, maxDim = 1080)
                if (base == null) {
                    null
                } else {
                    val composed = StoryOverlayCompositor.compose(
                        source = base,
                        filterIndex = filterIndex,
                        emojis = emojis,
                        music = null
                    )
                    MediaImageHelper.compressBitmapToDataUrl(
                        composed,
                        maxDim = 1080,
                        maxRawBytes = 220_000
                    )
                }
            } else {
                MediaImageHelper.compressUriForFeedPostDataUrl(context, item.uri, 1080, 220_000)
            }
        } ?: return "Could not load selected photo."
        return try {
            kotlinx.coroutines.withTimeout(
                com.example.data.CloudMediaStorageService.UPLOAD_TIMEOUT_MS + 5_000L
            ) {
                publishGalleryPhotoFrame(dataUrl, caption)
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            "Upload timed out. Check network connection."
        }
    }

    /**
     * Posts several frames as consecutive stories, applying the editor's filter and emoji
     * stickers to every photo frame in the batch.
     */
    fun publishSelectedFrames(frames: List<StoryGalleryItem>, caption: String) {
        if (frames.isEmpty() || isPublishing) return
        val filterIndex = storyFilterIndex
        val emojiPlacements = storyEmojis.map { StoryEmojiPlacement(it.emoji, it.x, it.y) }
        isPublishing = true
        previewError = null
        galleryNotice = null
        publishLabel = "Uploading frame 1 of ${frames.size}..."
        scope.launch {
            var failure: String? = null
            var uploaded = 0
            try {
                for ((index, frame) in frames.withIndex()) {
                    publishLabel = "Uploading frame ${index + 1} of ${frames.size}..."
                    failure = publishOneGalleryFrame(frame, filterIndex, emojiPlacements, caption)
                    if (failure != null) break
                    uploaded++
                }
            } finally {
                isPublishing = false
                publishLabel = null
            }
            if (failure == null) {
                onDismiss()
            } else {
                // Keep only the frames that were not posted, so sharing again retries the rest
                // instead of re-posting duplicates.
                batchFrames = frames.drop(uploaded)
                previewError = if (uploaded == 0) {
                    failure
                } else {
                    "$failure · $uploaded of ${frames.size} frames were already posted."
                }
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isPublishing) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            // The dialog window must not consume the system bar insets itself, otherwise the
            // Compose insets read as 0 and the bottom controls end up under the navigation bar.
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                val photoData = capturedPhotoDataUrl
                val vidUpload = capturedVideo

                if (photoData == null && vidUpload == null) {
                    if (startScreen == StoryStartScreen.GALLERY) {
                        StoryGalleryScreen(
                            items = galleryItems,
                            isLoading = isLoadingGallery,
                            hasAccess = hasMediaAccess,
                            selectionMode = selectionMode,
                            selected = selectedItems,
                            onClose = onDismiss,
                            onToggleSelectionMode = {
                                selectionMode = !selectionMode
                                galleryNotice = null
                                if (!selectionMode) selectedItems = emptyList()
                            },
                            onCamera = {
                                selectionMode = false
                                selectedItems = emptyList()
                                startScreen = StoryStartScreen.CAMERA
                            },
                            onItemClick = { item ->
                                if (item.isVideo) processVideoUri(item.uri) else processPhotoUri(item.uri)
                            },
                            onToggleItem = { item ->
                                galleryNotice = null
                                val existingIndex = selectedItems.indexOfFirst { it.uri == item.uri }
                                selectedItems = when {
                                    existingIndex >= 0 ->
                                        selectedItems.filterIndexed { index, _ -> index != existingIndex }
                                    selectedItems.size >= MAX_STORY_FRAMES -> {
                                        // A snackbar would sit behind this full-screen dialog.
                                        galleryNotice =
                                            "You can add up to $MAX_STORY_FRAMES frames to one story."
                                        selectedItems
                                    }
                                    else -> selectedItems + item
                                }
                            },
                            onRequestAccess = {
                                mediaPermissionRequested = true
                                mediaPermissionsLauncher.launch(storyMediaPermissions())
                            },
                            onOpenSystemPicker = {
                                galleryLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            onPostSelected = {
                                val single = selectedItems.singleOrNull()
                                if (single != null) {
                                    // One frame goes through the normal preview so it can get a caption.
                                    selectedItems = emptyList()
                                    selectionMode = false
                                    if (single.isVideo) processVideoUri(single.uri) else processPhotoUri(single.uri)
                                } else {
                                    // Several frames: open the editor so one filter and one set of
                                    // stickers can be applied to every photo frame in the batch.
                                    val frames = selectedItems
                                    selectedItems = emptyList()
                                    selectionMode = false
                                    galleryNotice = null
                                    batchFrames = frames
                                    val canvasFrame =
                                        frames.firstOrNull { !it.isVideo } ?: frames.first()
                                    if (canvasFrame.isVideo) {
                                        processVideoUri(canvasFrame.uri)
                                    } else {
                                        processPhotoUri(canvasFrame.uri)
                                    }
                                }
                            },
                            errorMessage = previewError,
                            noticeMessage = galleryNotice,
                            onDismissError = { previewError = null },
                            onDismissNotice = { galleryNotice = null },
                            partialAccess = hasMediaAccess && !hasFullMediaAccess
                        )
                    } else {
                    if (hasCameraPermission) {
                        AndroidView(
                            factory = { ctx ->
                                PreviewView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                    previewViewRef = this
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "Camera permission needed to record stories",
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Button(
                                onClick = {
                                    permissionsLauncher.launch(
                                        arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = StoryInstagramBlue)
                            ) {
                                Text("Grant Permission")
                            }
                            OutlinedButton(
                                onClick = {
                                    galleryLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                }
                            ) {
                                Text("Choose from Gallery")
                            }
                        }
                    }

                    // Instagram-style scrims: the camera stays edge-to-edge while the controls
                    // remain readable over bright or busy frames.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))
                                )
                            )
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.3f))
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Close story composer",
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            if (captureMode == StoryCaptureMode.PHOTO && hasCameraPermission) {
                                IconButton(
                                    onClick = { flashEnabled = !flashEnabled },
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.3f))
                                        .testTag("story_flash_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (flashEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                        contentDescription = if (flashEnabled) "Turn flash off" else "Turn flash on",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }

                        if (isRecordingVideo) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .padding(top = 10.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(Color(0xFFFF3B30), CircleShape)
                                )
                                Text(
                                    text = "0:${recordingSeconds.coerceAtMost(MAX_STORY_VIDEO_SECONDS).toString().padStart(2, '0')} / 0:30",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.testTag("story_recording_timer")
                                )
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.Black.copy(alpha = 0.4f),
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .padding(top = 10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "Your story",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(
                                        Icons.Filled.ExpandMore,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            // Navigation bar / IME inset comes from the system, so 3-button,
                            // gesture nav and cutout devices all reserve the right space.
                            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                            .padding(bottom = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.35f))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StoryModePill(
                                label = "PHOTO",
                                selected = captureMode == StoryCaptureMode.PHOTO,
                                enabled = !isRecordingVideo,
                                onClick = { captureMode = StoryCaptureMode.PHOTO }
                            )
                            StoryModePill(
                                label = "VIDEO",
                                selected = captureMode == StoryCaptureMode.VIDEO,
                                enabled = !isRecordingVideo,
                                onClick = { captureMode = StoryCaptureMode.VIDEO }
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 36.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    selectionMode = false
                                    selectedItems = emptyList()
                                    startScreen = StoryStartScreen.GALLERY
                                },
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White.copy(alpha = 0.18f))
                                    .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                                    .testTag("story_gallery_button")
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, contentDescription = "Open camera roll", tint = Color.White, modifier = Modifier.size(26.dp))
                            }

                            Surface(
                                shape = CircleShape,
                                color = Color.Transparent,
                                modifier = Modifier
                                    .size(88.dp)
                                    .border(4.dp, Color.White, CircleShape)
                                    .testTag("story_shutter")
                                    .clickable {
                                        if (captureMode == StoryCaptureMode.PHOTO) {
                                            if (hasCameraPermission) capturePhotoX()
                                            else {
                                                runCatching {
                                                    val (file, uri) = VideoClipHelper.createCaptureStoryPhotoUri(context)
                                                    pendingSystemPhotoFile = file
                                                    takeSystemPhotoLauncher.launch(uri)
                                                }
                                            }
                                        } else {
                                            if (hasCameraPermission) toggleVideoRecordingX()
                                            else {
                                                runCatching {
                                                    val (file, uri) = VideoClipHelper.createCaptureStoryVideoUri(context)
                                                    pendingSystemVideoFile = file
                                                    captureSystemVideoLauncher.launch(uri)
                                                }
                                            }
                                        }
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Box(
                                        modifier = Modifier
                                            .size(if (isRecordingVideo) 30.dp else 72.dp)
                                            .background(
                                                color = if (isRecordingVideo) Color(0xFFFF3B30) else Color.White,
                                                shape = if (isRecordingVideo) RoundedCornerShape(7.dp) else CircleShape
                                            )
                                    )
                                }
                            }

                            IconButton(
                                onClick = { useFrontCamera = !useFrontCamera },
                                enabled = hasCameraPermission,
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = if (hasCameraPermission) 0.18f else 0.08f))
                                    .testTag("story_flip_camera")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Cameraswitch,
                                    contentDescription = "Switch camera",
                                    tint = Color.White.copy(alpha = if (hasCameraPermission) 1f else 0.4f),
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                    }

                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val photoBitmap = remember(photoData) {
                            photoData?.let { MediaImageHelper.decodeBase64DataUrl(it) }
                        }
                        if (photoData != null) {
                            if (photoBitmap != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .onSizeChanged { photoCanvasSize = it }
                                ) {
                                    val activeFilter = StoryOverlayCompositor.filters
                                        .getOrElse(storyFilterIndex) { StoryOverlayCompositor.filters.first() }
                                    Image(
                                        bitmap = photoBitmap,
                                        contentDescription = "Story frame",
                                        contentScale = ContentScale.Crop,
                                        filterQuality = FilterQuality.High,
                                        colorFilter = ColorFilter.colorMatrix(
                                            ColorMatrix(activeFilter.values)
                                        ),
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    storyEmojis.forEachIndexed { index, sticker ->
                                        StoryEmojiStickerOverlay(
                                            sticker = sticker,
                                            canvasSize = photoCanvasSize,
                                            onMove = { dx, dy ->
                                                storyEmojis = storyEmojis.mapIndexed { i, current ->
                                                    if (i == index) {
                                                        current.copy(
                                                            x = (current.x + dx).coerceIn(0.08f, 0.92f),
                                                            y = (current.y + dy).coerceIn(0.10f, 0.90f)
                                                        )
                                                    } else {
                                                        current
                                                    }
                                                }
                                            },
                                            onRemove = {
                                                storyEmojis = storyEmojis.filterIndexed { i, _ -> i != index }
                                            }
                                        )
                                    }
                                    storyMusic?.let { track ->
                                        StoryMusicStickerOverlay(
                                            track = track,
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .padding(bottom = 120.dp)
                                        )
                                    }
                                }
                            }
                        } else if (vidUpload != null) {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        setVideoURI(Uri.fromFile(vidUpload.localCachedFile))
                                        setOnPreparedListener { mp ->
                                            mp.isLooping = true
                                            start()
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                                    )
                                )
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))
                                    )
                                )
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    VideoClipHelper.cleanupPreparedUpload(capturedVideo)
                                    capturedPhotoDataUrl = null
                                    capturedVideo = null
                                    captionDraft = ""
                                    resetStoryEdits()
                                    if (batchFrames.isNotEmpty()) {
                                        // Back to the grid with the frames still ticked.
                                        selectedItems = batchFrames
                                        selectionMode = true
                                        batchFrames = emptyList()
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Discard", tint = Color.White, modifier = Modifier.size(28.dp))
                            }

                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.Black.copy(alpha = 0.4f)
                            ) {
                                Text(
                                    text = "Your story",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }

                            Button(
                                onClick = {
                                    if (isPublishing) return@Button
                                    val batch = batchFrames
                                    if (batch.isNotEmpty()) {
                                        publishSelectedFrames(batch, captionDraft.trim())
                                        return@Button
                                    }
                                    isPublishing = true
                                    previewError = null
                                    val cap = captionDraft.trim()
                                    val photo = capturedPhotoDataUrl
                                    val vid = capturedVideo
                                    val hasStoryEdits = storyFilterIndex != 0 ||
                                        storyEmojis.isNotEmpty() ||
                                        storyMusic != null
                                     scope.launch {
                                         try {
                                             // Bake the filter, emoji stickers and music sticker into the
                                             // image so a story still uploads one photo document.
                                             val photoPayload = if (photo != null && hasStoryEdits) {
                                                 kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                                     runCatching {
                                                         val base = MediaImageHelper.decodeBitmapFromDataUrl(photo)
                                                             ?: return@runCatching null
                                                         val composed = StoryOverlayCompositor.compose(
                                                             source = base,
                                                             filterIndex = storyFilterIndex,
                                                             emojis = storyEmojis.map {
                                                                 StoryEmojiPlacement(it.emoji, it.x, it.y)
                                                             },
                                                             music = storyMusic
                                                         )
                                                         MediaImageHelper.compressBitmapToDataUrl(
                                                             composed,
                                                             maxDim = 1080,
                                                             maxRawBytes = 220_000
                                                         )
                                                     }.getOrNull()
                                                 }
                                             } else {
                                                 photo
                                             }
                                             if (photo != null && photoPayload == null) {
                                                 previewError = "Could not apply your story edits. Try again."
                                                 isPublishing = false
                                                 return@launch
                                             }
                                             // Real audio: swap the clip's sound for the picked track. Picture
                                             // samples are copied, not re-encoded, so this stays lossless.
                                             // A failure here must never throw the story away: the share
                                             // pauses and asks whether to post with the original sound.
                                             val audioUri = storyAudioUri
                                             var uploadVid = vid
                                             if (vid != null && audioUri != null) {
                                                 val muxResult = StoryAudioMuxer.attachAudio(
                                                     context = context,
                                                     videoFile = vid.localCachedFile,
                                                     audioUri = audioUri
                                                 )
                                                 var audioError = muxResult.exceptionOrNull()
                                                     ?.localizedMessage
                                                     ?.takeIf { it.isNotBlank() }
                                                 muxResult.getOrNull()?.let { muxedFile ->
                                                     VideoClipHelper.prepareVideoForUpload(
                                                         context = context,
                                                         uri = Uri.fromFile(muxedFile),
                                                         cacheKey = "story_audio_${System.currentTimeMillis()}"
                                                     ).onSuccess { prepared -> uploadVid = prepared }
                                                         .onFailure { err ->
                                                             audioError = err.localizedMessage
                                                                 ?.takeIf { it.isNotBlank() }
                                                                 ?: "This video could not be prepared with the new audio."
                                                         }
                                                     com.example.data.CloudMediaStorageService
                                                         .cleanupTempFileBestEffort(muxedFile)
                                                 }
                                                 if (uploadVid === vid) {
                                                     val message = audioError
                                                         ?: "This video could not be prepared with the new audio."
                                                     isPublishing = false
                                                     val decision = kotlinx.coroutines.CompletableDeferred<Boolean>()
                                                     audioDecision = decision
                                                     audioFailure = message
                                                     val shareWithoutAudio = decision.await()
                                                     audioDecision = null
                                                     audioFailure = null
                                                     if (!shareWithoutAudio) return@launch
                                                     // Post the clip as recorded, without the audio.
                                                     storyAudioUri = null
                                                     storyAudioLabel = null
                                                     isPublishing = true
                                                 }
                                             }
                                             kotlinx.coroutines.withTimeout(com.example.data.CloudMediaStorageService.UPLOAD_TIMEOUT_MS + 5_000L) {
                                                 if (photoPayload != null) {
                                                     var done = false
                                                     val photoWithRes = onPostPhotoStoryWithResult
                                                     if (photoWithRes != null) {
                                                         photoWithRes(photoPayload, cap) { success, errMsg ->
                                                             done = true
                                                             isPublishing = false
                                                             if (success) onDismiss()
                                                             else previewError = errMsg ?: "Failed to upload photo story"
                                                         }
                                                     } else {
                                                         onPostPhotoStory(photoPayload, cap) { success ->
                                                             done = true
                                                             isPublishing = false
                                                             if (success) onDismiss()
                                                             else previewError = "Failed to upload photo story"
                                                         }
                                                     }
                                                     while (!done) { kotlinx.coroutines.delay(100L) }
                                                 } else if (vid != null) {
                                                     val videoToPost = uploadVid ?: vid
                                                     var done = false
                                                     val vidWithRes = onPostVideoStoryWithResult
                                                     if (vidWithRes != null) {
                                                         vidWithRes(videoToPost, cap) { success, errMsg ->
                                                             done = true
                                                             isPublishing = false
                                                             if (success) {
                                                                 onDismiss()
                                                             } else {
                                                                 if (!vid.localCachedFile.exists()) {
                                                                     capturedVideo = null
                                                                 }
                                                                 previewError = errMsg ?: "Failed to upload video story"
                                                             }
                                                         }
                                                     } else {
                                                         onPostVideoStory(videoToPost, cap) { success ->
                                                             done = true
                                                             isPublishing = false
                                                             if (success) {
                                                                 onDismiss()
                                                             } else {
                                                                 if (!vid.localCachedFile.exists()) {
                                                                     capturedVideo = null
                                                                 }
                                                                 previewError = "Failed to upload video story"
                                                             }
                                                         }
                                                     }
                                                     while (!done) { kotlinx.coroutines.delay(100L) }
                                                     if (videoToPost !== vid) {
                                                         VideoClipHelper.cleanupPreparedUpload(videoToPost)
                                                     }
                                                 } else {
                                                     isPublishing = false
                                                 }
                                             }
                                        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                                            android.util.Log.e("CreateStoryStudio", "Story upload timed out", e)
                                            if (vid != null && !vid.localCachedFile.exists()) capturedVideo = null
                                            previewError = "Upload timed out. Check network connection."
                                            isPublishing = false
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            isPublishing = false
                                            throw e
                                        } catch (e: Exception) {
                                            android.util.Log.e("CreateStoryStudio", "Story upload error", e)
                                            if (vid != null && !vid.localCachedFile.exists()) capturedVideo = null
                                            previewError = e.localizedMessage ?: "Upload failed"
                                            isPublishing = false
                                        } finally {
                                            isPublishing = false
                                        }
                                    }
                                },
                                enabled = !isPublishing,
                                colors = ButtonDefaults.buttonColors(containerColor = StoryInstagramBlue, contentColor = Color.White),
                                modifier = Modifier.height(38.dp)
                            ) {
                                if (isPublishing) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                                } else {
                                    Text(
                                        text = if (batchFrames.isEmpty()) {
                                            "Share"
                                        } else {
                                            "Share ${batchFrames.size}"
                                        },
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(15.dp))
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (batchFrames.isNotEmpty()) {
                                Text(
                                    text = "${batchFrames.size} frames · filters and stickers apply to every photo frame",
                                    color = Color.White.copy(alpha = 0.8f),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }

                            if (photoData != null && editorTool == StoryEditorTool.FILTERS) {
                                StoryFilterPanel(
                                    thumbnail = photoBitmap,
                                    selectedIndex = storyFilterIndex,
                                    onSelect = { storyFilterIndex = it }
                                )
                            }

                            if (photoData != null && editorTool == StoryEditorTool.EMOJI) {
                                StoryEmojiPanel(
                                    hasStickers = storyEmojis.isNotEmpty(),
                                    onPick = { emoji ->
                                        val offset = (storyEmojis.size % 4 - 1.5f) * 0.05f
                                        storyEmojis = storyEmojis + StoryEmojiSticker(
                                            emoji = emoji,
                                            x = (0.5f + offset).coerceIn(0.1f, 0.9f),
                                            y = (0.45f + offset).coerceIn(0.1f, 0.9f)
                                        )
                                    },
                                    onClear = { storyEmojis = emptyList() }
                                )
                            }

                            if (editorTool == StoryEditorTool.MUSIC) {
                                StoryMusicPanel(
                                    selected = storyMusic,
                                    onSelect = { storyMusic = it },
                                    audioLabel = storyAudioLabel,
                                    showStickerCatalog = photoData != null,
                                    audioHint = if (photoData != null) {
                                        "Audio plays on video frames; a photo frame keeps the sticker only."
                                    } else {
                                        "Replaces your video's own sound when you share; the preview still plays the original."
                                    },
                                    onPickAudio = { storyAudioLauncher.launch(arrayOf("audio/*")) },
                                    onClearAudio = {
                                        storyAudioUri = null
                                        storyAudioLabel = null
                                    }
                                )
                            }

                            if (photoData != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (photoData != null) {
                                        StoryToolPill(
                                            label = "Filters",
                                            icon = Icons.Filled.Tune,
                                            active = editorTool == StoryEditorTool.FILTERS,
                                            onClick = {
                                                editorTool = if (editorTool == StoryEditorTool.FILTERS) {
                                                    StoryEditorTool.NONE
                                                } else {
                                                    StoryEditorTool.FILTERS
                                                }
                                            }
                                        )
                                        StoryToolPill(
                                            label = "Emoji",
                                            icon = Icons.Filled.EmojiEmotions,
                                            active = editorTool == StoryEditorTool.EMOJI,
                                            onClick = {
                                                editorTool = if (editorTool == StoryEditorTool.EMOJI) {
                                                    StoryEditorTool.NONE
                                                } else {
                                                    StoryEditorTool.EMOJI
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = captionDraft,
                                onValueChange = { if (it.length <= 150) captionDraft = it },
                                placeholder = { Text("Add a caption...", color = Color.White.copy(alpha = 0.7f)) },
                                leadingIcon = {
                                    Text(
                                        text = "Aa",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.White.copy(alpha = 0.35f),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                                    focusedContainerColor = Color.Black.copy(alpha = 0.4f),
                                    unfocusedContainerColor = Color.Black.copy(alpha = 0.4f),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    cursorColor = Color.White
                                ),
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("story_caption_input")
                            )
                        }
                    }
                }

                if (isPreparingMedia) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.8f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(color = StoryInstagramBlue, strokeWidth = 4.dp, modifier = Modifier.size(56.dp))
                            Text(
                                text = "Preparing story media...",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }

                if (isPublishing) {
                    val pct = ((uploadProgress ?: 0f).coerceIn(0f, 1f) * 100).toInt()
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.85f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            CircularProgressIndicator(
                                color = StoryInstagramBlue,
                                strokeWidth = 4.dp,
                                modifier = Modifier.size(56.dp)
                            )
                            Text(
                                text = publishLabel ?: if (pct > 0) "Uploading... $pct%" else "Uploading...",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge
                            )
                            if (uploadProgress != null) {
                                LinearProgressIndicator(
                                    progress = { uploadProgress.coerceIn(0f, 1f) },
                                    color = StoryInstagramBlue,
                                    modifier = Modifier.fillMaxWidth(0.7f)
                                )
                            }
                        }
                    }
                }

                audioFailure?.let { message ->
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { audioDecision?.complete(false) },
                        title = { Text("Couldn't add this audio") },
                        text = {
                            Text(
                                "$message\n\nYou can share the clip with its own sound, or pick a different " +
                                    "audio file. Your story stays here until you choose."
                            )
                        },
                        confirmButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        audioDecision?.complete(false)
                                        storyAudioLauncher.launch(arrayOf("audio/*"))
                                    }
                                ) {
                                    Text("Pick another file")
                                }
                                androidx.compose.material3.TextButton(
                                    onClick = { audioDecision?.complete(true) },
                                    modifier = Modifier.testTag("story_audio_share_without")
                                ) {
                                    Text("Share without audio")
                                }
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { audioDecision?.complete(false) }
                            ) {
                                Text("Cancel")
                            }
                        }
                    )
                }

                previewError?.let { errText ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 64.dp)
                            .fillMaxWidth()
                            .testTag("story_upload_error_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = errText,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { previewError = null },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss error",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
