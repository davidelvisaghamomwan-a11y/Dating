package com.example.ui.components

import android.graphics.Matrix
import android.net.Uri
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.example.video.ReelsPlaybackEngine
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun LoopingVideoPlayer(
    videoFile: File? = null,
    streamUri: String? = null,
    shouldPlay: Boolean,
    isMuted: Boolean,
    modifier: Modifier = Modifier,
    // Feed posts use FIT so the full source video remains visible. Reels keep
    // the default CROP behavior for their immersive full-screen 9:16 presentation.
    fitVideoToBounds: Boolean = false,
    onVideoSizeChanged: (width: Int, height: Int) -> Unit = { _, _ -> },
    resetToStartWhenPausedOutOfView: Boolean = false,
    isActiveInViewport: Boolean = true,
    onFirstFrameRendered: () -> Unit = {},
    onBufferingChanged: (Boolean) -> Unit = {},
    onPlaybackError: () -> Unit = {},
    onProgress: (Float) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isLifecycleResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isLifecycleResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val resolvedMediaUri = remember(videoFile?.absolutePath, streamUri) {
        when {
            videoFile != null && videoFile.exists() && videoFile.length() > 0L -> Uri.fromFile(videoFile)
            !streamUri.isNullOrBlank() -> Uri.parse(streamUri.trim())
            videoFile != null -> Uri.fromFile(videoFile)
            else -> null
        }
    }
    val mediaKey = resolvedMediaUri?.toString().orEmpty()

    val effectiveShouldPlay = shouldPlay && isLifecycleResumed
    val currentShouldPlay by rememberUpdatedState(effectiveShouldPlay)
    val currentIsMuted by rememberUpdatedState(isMuted)
    val currentOnFirstFrame by rememberUpdatedState(onFirstFrameRendered)
    val currentOnBufferingChanged by rememberUpdatedState(onBufferingChanged)
    val currentOnError by rememberUpdatedState(onPlaybackError)
    val currentOnProgress by rememberUpdatedState(onProgress)
    val currentOnVideoSizeChanged by rememberUpdatedState(onVideoSizeChanged)

    var exoPlayer by remember(mediaKey) { mutableStateOf<ExoPlayer?>(null) }
    var firstFrameDispatched by remember(mediaKey) { mutableStateOf(false) }
    var textureViewRef by remember(mediaKey) { mutableStateOf<TextureView?>(null) }
    var videoWidth by remember(mediaKey) { mutableIntStateOf(0) }
    var videoHeight by remember(mediaKey) { mutableIntStateOf(0) }
    var wasActiveInViewport by remember(mediaKey) { mutableStateOf(isActiveInViewport) }

    fun markFirstFrame() {
        if (!firstFrameDispatched) {
            firstFrameDispatched = true
            currentOnFirstFrame()
        }
    }

    fun refreshMatrix() {
        val tv = textureViewRef ?: return
        applyVideoAspectMatrix(
            textureView = tv,
            viewWidth = tv.width,
            viewHeight = tv.height,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            fitVideoToBounds = fitVideoToBounds
        )
    }

    DisposableEffect(mediaKey) {
        val uri = resolvedMediaUri
        if (uri == null) {
            onDispose {}
        } else {
            var disposed = false
            val player = runCatching { ReelsPlaybackEngine.createPlayer(context) }
                .onFailure {
                    currentOnBufferingChanged(false)
                    currentOnError()
                }
                .getOrNull()

            if (player == null) {
                onDispose {}
            } else {
                val listener = object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        if (disposed) return
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            videoWidth = videoSize.width
                            videoHeight = videoSize.height
                            currentOnVideoSizeChanged(videoSize.width, videoSize.height)
                            refreshMatrix()
                        }
                    }

                    override fun onRenderedFirstFrame() {
                        if (!disposed) {
                            currentOnBufferingChanged(false)
                            markFirstFrame()
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (disposed) return
                        when (playbackState) {
                            Player.STATE_BUFFERING -> currentOnBufferingChanged(true)
                            Player.STATE_READY -> currentOnBufferingChanged(false)
                            Player.STATE_IDLE, Player.STATE_ENDED -> currentOnBufferingChanged(false)
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (!disposed) {
                            currentOnBufferingChanged(false)
                            currentOnError()
                        }
                    }
                }

                runCatching {
                    player.addListener(listener)
                    player.repeatMode = Player.REPEAT_MODE_ONE
                    player.volume = if (currentIsMuted) 0f else 1f
                    textureViewRef?.let { tv ->
                        player.setVideoTextureView(tv)
                    }
                    player.setMediaItem(MediaItem.fromUri(uri))
                    player.playWhenReady = currentShouldPlay
                    player.prepare()
                    exoPlayer = player
                }.onFailure {
                    runCatching {
                        player.removeListener(listener)
                        player.release()
                    }
                    currentOnBufferingChanged(false)
                    currentOnError()
                }

                onDispose {
                    disposed = true
                    exoPlayer = null
                    currentOnBufferingChanged(false)
                    runCatching {
                        player.removeListener(listener)
                        textureViewRef?.let { tv -> player.clearVideoTextureView(tv) }
                        player.clearVideoSurface()
                        player.stop()
                        player.release()
                    }
                }
            }
        }
    }

    LaunchedEffect(exoPlayer, isMuted) {
        val player = exoPlayer ?: return@LaunchedEffect
        runCatching {
            player.volume = if (isMuted) 0f else 1f
        }
    }

    LaunchedEffect(exoPlayer, effectiveShouldPlay, isActiveInViewport) {
        val player = exoPlayer ?: return@LaunchedEffect
        if (resetToStartWhenPausedOutOfView && wasActiveInViewport && !isActiveInViewport) {
            runCatching {
                player.playWhenReady = false
                player.pause()
                player.seekTo(0L)
            }
        }
        wasActiveInViewport = isActiveInViewport

        runCatching {
            player.playWhenReady = effectiveShouldPlay
            if (effectiveShouldPlay) {
                player.play()
            } else {
                player.pause()
            }
        }
    }

    // Fallback in case a software codec/emulator renders frames without firing onRenderedFirstFrame
    LaunchedEffect(exoPlayer, effectiveShouldPlay, firstFrameDispatched) {
        val player = exoPlayer ?: return@LaunchedEffect
        if (!effectiveShouldPlay || firstFrameDispatched) return@LaunchedEffect
        repeat(24) {
            delay(40L)
            val isPlaying = runCatching { player.isPlaying }.getOrDefault(false)
            val pos = runCatching { player.currentPosition }.getOrDefault(0L)
            if (isPlaying && pos > 0L) {
                markFirstFrame()
                return@LaunchedEffect
            }
        }
        if (runCatching { player.isPlaying }.getOrDefault(false)) {
            markFirstFrame()
        }
    }

    LaunchedEffect(exoPlayer, effectiveShouldPlay) {
        val player = exoPlayer ?: return@LaunchedEffect
        if (!effectiveShouldPlay) return@LaunchedEffect
        while (effectiveShouldPlay) {
            val pos = runCatching { player.currentPosition }.getOrDefault(0L)
            val dur = runCatching { player.duration }.getOrDefault(0L)
            if (dur > 0L) {
                currentOnProgress((pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f))
            }
            delay(50L)
        }
    }

    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                isOpaque = false
                textureViewRef = this
                exoPlayer?.let { player ->
                    runCatching { player.setVideoTextureView(this) }
                }
            }
        },
        update = { tv ->
            if (textureViewRef !== tv) {
                textureViewRef = tv
                exoPlayer?.let { player ->
                    runCatching { player.setVideoTextureView(tv) }
                }
            }
            applyVideoAspectMatrix(
                textureView = tv,
                viewWidth = tv.width,
                viewHeight = tv.height,
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                fitVideoToBounds = fitVideoToBounds
            )
        },
        onRelease = { tv ->
            runCatching { exoPlayer?.clearVideoTextureView(tv) }
            if (textureViewRef === tv) {
                textureViewRef = null
            }
        },
        modifier = modifier
    )
}

private fun applyVideoAspectMatrix(
    textureView: TextureView,
    viewWidth: Int,
    viewHeight: Int,
    videoWidth: Int,
    videoHeight: Int,
    fitVideoToBounds: Boolean
) {
    if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return
    val scaleX = viewWidth.toFloat() / videoWidth.toFloat()
    val scaleY = viewHeight.toFloat() / videoHeight.toFloat()
    // FIT shows the entire video (used by normal feed posts). CROP fills the
    // container (kept as the default for full-screen 9:16 Reels).
    val scale = if (fitVideoToBounds) minOf(scaleX, scaleY) else maxOf(scaleX, scaleY)
    val scaledWidth = videoWidth * scale
    val scaledHeight = videoHeight * scale
    val dx = (viewWidth - scaledWidth) / 2f
    val dy = (viewHeight - scaledHeight) / 2f

    val matrix = Matrix().apply {
        setScale(scaledWidth / viewWidth, scaledHeight / viewHeight)
        postTranslate(dx, dy)
    }
    textureView.setTransform(matrix)
}
