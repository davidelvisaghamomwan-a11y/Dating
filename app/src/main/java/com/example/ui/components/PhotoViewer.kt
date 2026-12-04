package com.example.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.util.MediaImageHelper
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Test tag on the viewer's root, used by UI tests to drive gestures and read positions. */
const val PHOTO_VIEWER_ROOT_TAG = "photo_viewer_root"

/** Test tag on one photo page, keyed by the item's key. */
fun photoViewerPageTag(key: String): String = "photo_viewer_page_$key"

/** One photo the viewer can show. [key] matches the grid tile's key; [imageSource] is a URL or data URL. */
data class PhotoViewerItem(val key: String, val imageSource: String)

/**
 * Remembers where each grid tile currently sits in window space. Only tiles that are composed
 * (on or near screen) are present, so a missing key means the tile has scrolled away.
 * Not observable state on purpose: it is read only when the viewer opens or closes.
 */
class TileBoundsRegistry {
    private val bounds = HashMap<String, Rect>()

    fun update(key: String, rect: Rect) {
        bounds[key] = rect
    }

    fun remove(key: String) {
        bounds.remove(key)
    }

    fun get(key: String): Rect? = bounds[key]
}

@Composable
fun rememberTileBoundsRegistry(): TileBoundsRegistry = remember { TileBoundsRegistry() }

/** Pure decisions for the gestures, kept free of Compose so they can be unit-tested. */
internal object PhotoViewerPhysics {
    /** A horizontal drag must pass this fraction of the page width to change photos. */
    const val SNAP_FRACTION = 0.3f

    /**
     * Returns +1 for the next photo, -1 for the previous one, or 0 to stay.
     * A quick flick wins over distance, so a short but fast drag still advances.
     */
    fun pageStep(
        offsetX: Float,
        velocityX: Float,
        pageWidth: Float,
        flickPxPerSec: Float,
        canGoNext: Boolean,
        canGoPrev: Boolean
    ): Int {
        val threshold = pageWidth * SNAP_FRACTION
        return when {
            canGoNext && (offsetX < -threshold || velocityX < -flickPxPerSec) -> 1
            canGoPrev && (offsetX > threshold || velocityX > flickPxPerSec) -> -1
            else -> 0
        }
    }

    /** A downward release past [dismissDistancePx], or a fast downward flick, dismisses. */
    fun shouldDismiss(
        offsetY: Float,
        velocityY: Float,
        dismissDistancePx: Float,
        flickPxPerSec: Float
    ): Boolean = offsetY > dismissDistancePx || velocityY > flickPxPerSec
}

private val SettleSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMedium
)

/** The system "Remove animations" setting. When it is off, motion is replaced by cross-fades. */
private fun isReducedMotion(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * Fullscreen photo viewer that opens from, and closes back to, the grid tile it was tapped from.
 *
 * - Open and close morph the photo between its tile rectangle and the full screen. If the tile is
 *   not on screen, the photo fades in or out instead.
 * - Horizontal drag moves to the previous or next item, following the finger. Release past 30% of
 *   the width, or a fast flick, changes the photo; otherwise it springs back.
 * - Vertical drag moves the photo down and shrinks it slightly while the background dims. Release
 *   past 100 px, or a fast downward flick, closes the viewer. Shorter drags spring back.
 * - Only transform and alpha change during gestures. The layout of the morph is confined to the
 *   photo node itself, and the grid is never re-laid out.
 */
@Composable
fun PhotoViewerDialog(
    items: List<PhotoViewerItem>,
    initialIndex: Int,
    tileBounds: TileBoundsRegistry,
    onDismiss: () -> Unit,
    onPageChanged: (Int) -> Unit = {},
    /** Optional controls drawn over the top-right corner; receives the photo currently shown. */
    actions: @Composable (currentIndex: Int) -> Unit = {}
) {
    if (items.isEmpty()) return
    // Back press and scrim taps arrive here; the close animation runs inside the content.
    var closeSignal by remember { mutableIntStateOf(0) }
    Dialog(
        onDismissRequest = { closeSignal++ },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        PhotoViewerContent(
            items = items,
            initialIndex = initialIndex.coerceIn(0, items.lastIndex),
            tileBounds = tileBounds,
            closeSignal = closeSignal,
            onFinished = onDismiss,
            onPageChanged = onPageChanged,
            actions = actions
        )
    }
}

@Composable
private fun PhotoViewerContent(
    items: List<PhotoViewerItem>,
    initialIndex: Int,
    tileBounds: TileBoundsRegistry,
    closeSignal: Int,
    onFinished: () -> Unit,
    onPageChanged: (Int) -> Unit,
    actions: @Composable (currentIndex: Int) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val viewConfiguration = LocalViewConfiguration.current
    val scope = rememberCoroutineScope()
    val reduced = remember { isReducedMotion(context) }

    var index by remember { mutableIntStateOf(initialIndex) }
    // The grid cell the photo morphs to and from. Null means the cell is off screen, so fade instead.
    var cell by remember { mutableStateOf<Rect?>(null) }
    var closing by remember { mutableStateOf(false) }
    val openProgress = remember { Animatable(0f) } // 0 = in the cell (or faded out), 1 = fullscreen
    val pageX = remember { Animatable(0f) }
    val dragY = remember { Animatable(0f) }
    val pageFade = remember { Animatable(1f) } // reduced motion: cross-fade between photos

    BoxWithConstraints(Modifier.fillMaxSize().testTag(PHOTO_VIEWER_ROOT_TAG)) {
        val screenW = with(density) { maxWidth.toPx() }
        val screenH = with(density) { maxHeight.toPx() }
        val flickPx = with(density) { 600.dp.toPx() }
        val dismissPx = with(density) { 100.dp.toPx() }
        val full = Rect(0f, 0f, screenW, screenH)
        val morph = cell != null && !reduced

        fun visibleCell(i: Int): Rect? {
            val r = tileBounds.get(items[i].key) ?: return null
            return if (r.overlaps(full)) r else null
        }

        // Rectangle of the page at [offset] (-1, 0 or 1) for morph progress [progress].
        fun pageRect(offset: Int, progress: Float): Rect {
            val c = cell
            if (offset != 0 || c == null || reduced) return full
            fun lerpF(a: Float, b: Float) = a + (b - a) * progress
            return Rect(
                lerpF(c.left, full.left),
                lerpF(c.top, full.top),
                lerpF(c.right, full.right),
                lerpF(c.bottom, full.bottom)
            )
        }

        suspend fun close() {
            if (closing) return
            closing = true
            cell = visibleCell(index) // live lookup: the grid may have scrolled since the photo opened
            coroutineScope {
                launch { openProgress.animateTo(0f, SettleSpring) }
                launch { dragY.animateTo(0f, SettleSpring) }
            }
            onFinished()
        }

        fun settleX(velocityX: Float) = scope.launch {
            val step = PhotoViewerPhysics.pageStep(
                offsetX = pageX.value,
                velocityX = velocityX,
                pageWidth = screenW,
                flickPxPerSec = flickPx,
                canGoNext = index < items.lastIndex,
                canGoPrev = index > 0
            )
            if (reduced) {
                if (step != 0) {
                    index += step
                    onPageChanged(index)
                    pageFade.snapTo(0f)
                    pageFade.animateTo(1f, SettleSpring)
                }
            } else {
                pageX.animateTo(-step.toFloat() * screenW, SettleSpring, velocityX)
                if (step != 0) {
                    index += step
                    onPageChanged(index)
                    pageX.snapTo(0f)
                }
            }
        }

        fun settleY(velocityY: Float) = scope.launch {
            if (PhotoViewerPhysics.shouldDismiss(dragY.value, velocityY, dismissPx, flickPx)) {
                close()
            } else {
                dragY.animateTo(0f, SettleSpring, velocityY)
            }
        }

        LaunchedEffect(closeSignal) {
            if (closeSignal > 0) close()
        }

        LaunchedEffect(Unit) {
            cell = visibleCell(index)
            openProgress.animateTo(1f, SettleSpring)
        }

        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val dismissFade = (dragY.value / (screenH * 0.5f)).coerceIn(0f, 1f)
                    val bg = (openProgress.value * (1f - dismissFade)).coerceIn(0f, 1f)
                    drawRect(Color.Black, alpha = bg)
                }
                .pointerInput(items.size, reduced, screenW, screenH) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var axis = 0 // 0 undecided, 1 horizontal, 2 vertical
                        var totalX = 0f
                        var totalY = 0f
                        var appliedX = 0f
                        var appliedY = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            tracker.addPosition(change.uptimeMillis, change.position)
                            if (!change.pressed) {
                                val velocity = tracker.calculateVelocity()
                                if (axis == 1) settleX(velocity.x)
                                if (axis == 2) settleY(velocity.y)
                                break
                            }
                            val delta = change.positionChange()
                            totalX += delta.x
                            totalY += delta.y
                            if (axis == 0 &&
                                (abs(totalX) > viewConfiguration.touchSlop || abs(totalY) > viewConfiguration.touchSlop)
                            ) {
                                axis = if (abs(totalX) > abs(totalY)) 1 else 2
                            }
                            when (axis) {
                                1 -> {
                                    change.consume()
                                    if (!reduced) {
                                        val d = totalX - appliedX
                                        appliedX = totalX
                                        scope.launch { pageX.snapTo(pageX.value + d) }
                                    }
                                }
                                2 -> {
                                    change.consume()
                                    val d = totalY - appliedY
                                    appliedY = totalY
                                    scope.launch { dragY.snapTo((dragY.value + d).coerceAtLeast(0f)) }
                                }
                            }
                        }
                    }
                }
        ) {
            for (offset in -1..1) {
                if (offset != 0 && reduced) continue
                val item = items.getOrNull(index + offset) ?: continue
                key(item.key) {
                    ViewerImage(
                        source = item.imageSource,
                        modifier = Modifier
                            .layout { measurable, constraints ->
                                val rect = pageRect(offset, openProgress.value)
                                val placeable = measurable.measure(
                                    Constraints.fixed(
                                        rect.width.roundToInt().coerceAtLeast(0),
                                        rect.height.roundToInt().coerceAtLeast(0)
                                    )
                                )
                                layout(constraints.maxWidth, constraints.maxHeight) {
                                    placeable.place(0, 0)
                                }
                            }
                            .graphicsLayer {
                                val isCurrent = offset == 0
                                val rect = pageRect(offset, openProgress.value)
                                val scale = if (isCurrent) {
                                    1f - 0.25f * (dragY.value / screenH).coerceIn(0f, 1f)
                                } else {
                                    1f
                                }
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = scale
                                scaleY = scale
                                translationX = rect.left + offset * screenW +
                                    (if (isCurrent) pageX.value else 0f) +
                                    rect.width * (1f - scale) / 2f
                                translationY = rect.top +
                                    (if (isCurrent) dragY.value else 0f) +
                                    rect.height * (1f - scale) / 2f
                                alpha = if (isCurrent) {
                                    (if (morph) 1f else openProgress.value) * pageFade.value
                                } else {
                                    1f
                                }
                            }
                            .testTag(photoViewerPageTag(item.key))
                    )
                }
            }

            // Top-right controls (e.g. Post options). Drawn above the pages, inside the system bars.
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
                contentAlignment = Alignment.TopEnd
            ) {
                actions(index)
            }
        }
    }
}

@Composable
private fun ViewerImage(source: String, modifier: Modifier) {
    val decoded = remember(source) {
        if (source.startsWith("data:image")) MediaImageHelper.decodeBase64DataUrl(source) else null
    }
    if (decoded != null) {
        Image(
            bitmap = decoded,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.High,
            modifier = modifier
        )
    } else {
        AsyncImage(
            model = source,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.High,
            modifier = modifier
        )
    }
}
