package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.GrandHotelFamily
import com.example.ui.theme.PlusJakartaSansFamily
import com.example.util.MediaImageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal val StoryEditorBlue = Color(0xFF0095F6)

/** Non-destructive colour presets applied at render time, never to the stored original. */
internal enum class StoryFilterPreset(
    val label: String,
    val tag: String,
    val saturation: Float,
    val brightness: Float,
    val contrast: Float,
    val redShift: Float,
    val greenShift: Float,
    val blueShift: Float
) {
    NATURAL("Natural", "story_filter_natural", 1f, 0f, 1f, 0f, 0f, 0f),
    WARM("Warm", "story_filter_warm", 1.06f, 6f, 1.03f, 14f, 6f, -8f),
    COOL("Cool", "story_filter_cool", 1.02f, 4f, 1.03f, -8f, 2f, 14f),
    VINTAGE("Vintage", "story_filter_vintage", 0.72f, 10f, 0.9f, 12f, 4f, -6f),
    BLACK_AND_WHITE("Black & White", "story_filter_bw", 0f, 4f, 1.05f, 0f, 0f, 0f),
    BRIGHT("Bright", "story_filter_bright", 1.12f, 20f, 1.04f, 4f, 4f, 4f),
    CINEMATIC("Cinematic", "story_filter_cinematic", 0.85f, -6f, 1.18f, -4f, 0f, 10f),
    SOFT("Soft", "story_filter_soft", 0.95f, 14f, 0.92f, 6f, 4f, 4f)
}

internal enum class StoryElementKind { TEXT, EMOJI, STICKER }

internal enum class StoryTextFont(val label: String, val tag: String) {
    STANDARD("Modern", "story_text_font_standard"),
    SERIF("Serif", "story_text_font_serif"),
    SCRIPT("Script", "story_text_font_script")
}

internal data class StoryEditorElement(
    val id: Long,
    val kind: StoryElementKind,
    val text: String,
    val xFraction: Float = 0.5f,
    val yFraction: Float = 0.45f,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val color: Color = Color.White,
    val font: StoryTextFont = StoryTextFont.STANDARD,
    val hasBackground: Boolean = false
)

private data class StoryEditorSnapshot(
    val elements: List<StoryEditorElement>,
    val filter: StoryFilterPreset,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float
)

/** Quick emoji palette for the viewer/story editor. */
internal val StoryEditorEmojis = listOf("❤️", "😂", "😮", "😢", "👏", "🔥", "✨", "🥰", "😎", "🎉")
internal val StoryEditorStickers = listOf("📍", "🌈", "⭐", "🎬", "🍕", "☀️", "🌙", "💫", "🌸", "🕶️")
private val StoryTextColors = listOf(
    Color.White,
    Color.Black,
    Color(0xFFFFD166),
    Color(0xFFEF476F),
    Color(0xFF06D6A0),
    Color(0xFF118AB2)
)

/**
 * Builds the colour matrix used for both the live preview and the baked export, so what the
 * user previews is exactly what gets published.
 */
internal fun buildStoryColorMatrix(
    filter: StoryFilterPreset,
    brightness: Float,
    contrast: Float,
    saturation: Float
): android.graphics.ColorMatrix {
    val matrix = android.graphics.ColorMatrix()

    val saturationMatrix = android.graphics.ColorMatrix()
    saturationMatrix.setSaturation((filter.saturation * saturation).coerceIn(0f, 2f))
    matrix.postConcat(saturationMatrix)

    val contrastValue = (filter.contrast * contrast).coerceIn(0.4f, 2.2f)
    val translate = (1f - contrastValue) * 128f
    matrix.postConcat(
        android.graphics.ColorMatrix(
            floatArrayOf(
                contrastValue, 0f, 0f, 0f, translate,
                0f, contrastValue, 0f, 0f, translate,
                0f, 0f, contrastValue, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )

    val brightnessValue = (filter.brightness + brightness * 100f).coerceIn(-100f, 140f)
    matrix.postConcat(
        android.graphics.ColorMatrix(
            floatArrayOf(
                1f, 0f, 0f, 0f, brightnessValue,
                0f, 1f, 0f, 0f, brightnessValue,
                0f, 0f, 1f, 0f, brightnessValue,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )

    matrix.postConcat(
        android.graphics.ColorMatrix(
            floatArrayOf(
                1f, 0f, 0f, 0f, filter.redShift,
                0f, 1f, 0f, 0f, filter.greenShift,
                0f, 0f, 1f, 0f, filter.blueShift,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    return matrix
}

private fun storyTypeface(font: StoryTextFont): Typeface = when (font) {
    StoryTextFont.STANDARD -> Typeface.DEFAULT_BOLD
    StoryTextFont.SERIF -> Typeface.create("serif", Typeface.BOLD)
    StoryTextFont.SCRIPT -> Typeface.create("cursive", Typeface.BOLD)
}

/**
 * Bakes the selected preset, manual adjustments and overlay elements into a new 9:16 bitmap.
 * The original bitmap is never mutated, so filters remain reversible until publishing.
 */
internal fun renderStoryBitmap(
    base: Bitmap,
    filter: StoryFilterPreset,
    brightness: Float,
    contrast: Float,
    saturation: Float,
    elements: List<StoryEditorElement>,
    targetWidth: Int = 1080,
    targetHeight: Int = 1920
): Bitmap {
    val output = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)

    val targetAspect = targetWidth.toFloat() / targetHeight.toFloat()
    val baseAspect = base.width.toFloat() / base.height.toFloat()
    val sourceWidth: Int
    val sourceHeight: Int
    if (baseAspect > targetAspect) {
        sourceHeight = base.height
        sourceWidth = (base.height * targetAspect).roundToInt().coerceAtMost(base.width)
    } else {
        sourceWidth = base.width
        sourceHeight = (base.width / targetAspect).roundToInt().coerceAtMost(base.height)
    }
    val sourceLeft = ((base.width - sourceWidth) / 2).coerceAtLeast(0)
    val sourceTop = ((base.height - sourceHeight) / 2).coerceAtLeast(0)

    val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
        colorFilter = android.graphics.ColorMatrixColorFilter(
            buildStoryColorMatrix(filter, brightness, contrast, saturation)
        )
    }
    canvas.drawBitmap(
        base,
        Rect(sourceLeft, sourceTop, sourceLeft + sourceWidth, sourceTop + sourceHeight),
        Rect(0, 0, targetWidth, targetHeight),
        imagePaint
    )

    elements.forEach { element ->
        val x = element.xFraction * targetWidth
        val y = element.yFraction * targetHeight
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(element.rotation)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            color = android.graphics.Color.argb(
                (element.color.alpha * 255).roundToInt(),
                (element.color.red * 255).roundToInt(),
                (element.color.green * 255).roundToInt(),
                (element.color.blue * 255).roundToInt()
            )
            when (element.kind) {
                StoryElementKind.TEXT -> {
                    typeface = storyTypeface(element.font)
                    textSize = targetWidth * 0.065f * element.scale
                }
                StoryElementKind.EMOJI -> textSize = targetWidth * 0.13f * element.scale
                StoryElementKind.STICKER -> textSize = targetWidth * 0.18f * element.scale
            }
        }

        if (element.kind == StoryElementKind.TEXT && element.hasBackground) {
            val textWidth = paint.measureText(element.text)
            val pad = paint.textSize * 0.35f
            val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(120, 0, 0, 0)
            }
            val rect = RectF(
                -textWidth / 2f - pad,
                -paint.textSize * 0.95f,
                textWidth / 2f + pad,
                paint.textSize * 0.35f
            )
            canvas.drawRoundRect(rect, paint.textSize * 0.35f, paint.textSize * 0.35f, backgroundPaint)
        }

        val baselineOffset = when (element.kind) {
            StoryElementKind.TEXT -> paint.textSize * 0.35f
            else -> paint.textSize * 0.35f
        }
        canvas.drawText(element.text, 0f, baselineOffset, paint)
        canvas.restore()
    }

    return output
}

/**
 * Full-screen story editor: filters, brightness/contrast/saturation, draggable/rotatable text,
 * emoji and stickers, undo, retake and a non-destructive export back into the publish flow.
 */
@Composable
fun StoryPhotoEditor(
    sourceDataUrl: String,
    onCancel: () -> Unit,
    onDone: (editedDataUrl: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val baseBitmap = remember(sourceDataUrl) { MediaImageHelper.decodeBitmapFromDataUrl(sourceDataUrl) }
    val scope = rememberCoroutineScope()

    var filter by remember { mutableStateOf(StoryFilterPreset.NATURAL) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var elements by remember { mutableStateOf(emptyList<StoryEditorElement>()) }
    var selectedElementId by remember { mutableStateOf<Long?>(null) }
    var history by remember { mutableStateOf(emptyList<StoryEditorSnapshot>()) }
    var activeTool by remember { mutableStateOf(StoryEditorTool.FILTERS) }
    var textDraft by remember { mutableStateOf("") }
    var textFont by remember { mutableStateOf(StoryTextFont.STANDARD) }
    var textColor by remember { mutableStateOf(StoryTextColors.first()) }
    var textHasBackground by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }

    if (baseBitmap == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("story_editor_error"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("Could not open this photo", color = Color.White)
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onCancel,
                colors = ButtonDefaults.buttonColors(containerColor = StoryEditorBlue)
            ) { Text("Retake") }
        }
        return
    }

    fun pushHistory() {
        history = history + StoryEditorSnapshot(elements, filter, brightness, contrast, saturation)
    }

    fun addElement(kind: StoryElementKind, text: String, font: StoryTextFont = StoryTextFont.STANDARD, color: Color = Color.White, hasBackground: Boolean = false) {
        pushHistory()
        val nextId = (elements.maxOfOrNull { it.id } ?: 0L) + 1L
        elements = elements + StoryEditorElement(
            id = nextId,
            kind = kind,
            text = text,
            font = font,
            color = color,
            hasBackground = hasBackground,
            scale = if (kind == StoryElementKind.STICKER) 1.15f else 1f
        )
        selectedElementId = nextId
    }

    fun undo() {
        val previous = history.lastOrNull() ?: return
        elements = previous.elements
        filter = previous.filter
        brightness = previous.brightness
        contrast = previous.contrast
        saturation = previous.saturation
        history = history.dropLast(1)
        if (elements.none { it.id == selectedElementId }) selectedElementId = null
    }

    val colorMatrix = remember(filter, brightness, contrast, saturation) {
        buildStoryColorMatrix(filter, brightness, contrast, saturation)
    }
    val previewColorFilter = remember(colorMatrix) {
        ColorFilter.colorMatrix(ColorMatrix(colorMatrix.array.copyOf()))
    }
    val previewBitmap = remember(baseBitmap) { baseBitmap.asImageBitmap() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("story_photo_editor")
    ) {
        val density = LocalDensity.current
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }

        Image(
            bitmap = previewBitmap,
            contentDescription = "Story preview",
            // Keep the entire selected photo visible instead of zoom-cropping it behind the tools.
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.High,
            colorFilter = previewColorFilter,
            modifier = Modifier.fillMaxSize()
        )

        elements.forEach { element ->
            StoryEditorElementView(
                element = element,
                isSelected = element.id == selectedElementId,
                containerWidthPx = containerWidthPx,
                containerHeightPx = containerHeightPx,
                onSelect = { selectedElementId = element.id },
                onMove = { dxFraction, dyFraction ->
                    elements = elements.map {
                        if (it.id == element.id) {
                            it.copy(
                                xFraction = (it.xFraction + dxFraction).coerceIn(0.05f, 0.95f),
                                yFraction = (it.yFraction + dyFraction).coerceIn(0.05f, 0.95f)
                            )
                        } else it
                    }
                },
                onDragStart = { pushHistory() }
            )
        }

        // Top bar
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier.testTag("story_editor_cancel")
            ) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Retake", tint = Color.White)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(
                    onClick = { undo() },
                    enabled = history.isNotEmpty(),
                    modifier = Modifier.testTag("story_editor_undo")
                ) {
                    Icon(
                        Icons.Filled.Undo,
                        contentDescription = "Undo",
                        tint = if (history.isNotEmpty()) Color.White else Color.White.copy(alpha = 0.35f)
                    )
                }
                Button(
                    onClick = {
                        if (isExporting) return@Button
                        isExporting = true
                        scope.launch {
                            val edited = withContext(Dispatchers.Default) {
                                val rendered = renderStoryBitmap(
                                    base = baseBitmap,
                                    filter = filter,
                                    brightness = brightness,
                                    contrast = contrast,
                                    saturation = saturation,
                                    elements = elements
                                )
                                MediaImageHelper.compressBitmapToDataUrl(rendered, maxDim = 1080, maxRawBytes = 220_000)
                            }
                            isExporting = false
                            onDone(edited)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StoryEditorBlue, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(38.dp)
                        .testTag("story_editor_done")
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Done", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Bottom editing panel
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(vertical = 8.dp)
                .verticalScroll(rememberScrollState())
                .testTag("story_editor_tools")
        ) {
            selectedElementId?.let { id ->
                val selected = elements.firstOrNull { it.id == id }
                if (selected != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StoryElementControl(
                            label = "Smaller",
                            tag = "story_element_scale_down",
                            icon = { Icon(Icons.Filled.Refresh, null, tint = Color.White, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                pushHistory()
                                elements = elements.map {
                                    if (it.id == id) it.copy(scale = (it.scale - 0.15f).coerceAtLeast(0.4f)) else it
                                }
                            }
                        )
                        StoryElementControl(
                            label = "Rotate",
                            tag = "story_element_rotate",
                            icon = { Icon(Icons.Filled.RotateRight, null, tint = Color.White, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                pushHistory()
                                elements = elements.map {
                                    if (it.id == id) it.copy(rotation = (it.rotation + 15f) % 360f) else it
                                }
                            }
                        )
                        StoryElementControl(
                            label = "Bigger",
                            tag = "story_element_scale_up",
                            icon = { Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                pushHistory()
                                elements = elements.map {
                                    if (it.id == id) it.copy(scale = (it.scale + 0.15f).coerceAtMost(3f)) else it
                                }
                            }
                        )
                        StoryTextColorButton(
                            tag = "story_element_color",
                            onClick = {
                                pushHistory()
                                val nextColor = StoryTextColors[(StoryTextColors.indexOf(selected.color) + 1).coerceAtLeast(0) % StoryTextColors.size]
                                elements = elements.map { if (it.id == id) it.copy(color = nextColor) else it }
                            }
                        )
                        StoryElementControl(
                            label = "Delete",
                            tag = "story_element_delete",
                            icon = { Icon(Icons.Filled.DeleteOutline, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(18.dp)) },
                            onClick = {
                                pushHistory()
                                elements = elements.filterNot { it.id == id }
                                selectedElementId = null
                            }
                        )
                    }
                }
            }

            when (activeTool) {
                StoryEditorTool.FILTERS -> LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    items(StoryFilterPreset.entries, key = { it.name }) { preset ->
                        StoryFilterChip(
                            preset = preset,
                            selected = preset == filter,
                            onClick = {
                                pushHistory()
                                filter = preset
                            }
                        )
                    }
                }

                StoryEditorTool.ADJUST -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    StoryAdjustSlider(
                        label = "Brightness",
                        tag = "story_adjust_brightness",
                        value = brightness,
                        valueRange = -1f..1f,
                        onChange = { pushHistory(); brightness = it }
                    )
                    StoryAdjustSlider(
                        label = "Contrast",
                        tag = "story_adjust_contrast",
                        value = contrast,
                        valueRange = 0.5f..1.8f,
                        onChange = { pushHistory(); contrast = it }
                    )
                    StoryAdjustSlider(
                        label = "Saturation",
                        tag = "story_adjust_saturation",
                        value = saturation,
                        valueRange = 0f..2f,
                        onChange = { pushHistory(); saturation = it }
                    )
                }

                StoryEditorTool.TEXT -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = textDraft,
                        onValueChange = { if (it.length <= 100) textDraft = it },
                        placeholder = { Text("Your text", color = Color.White.copy(alpha = 0.6f)) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.White,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.5f),
                            cursorColor = Color.White,
                            focusedContainerColor = Color.White.copy(alpha = 0.08f),
                            unfocusedContainerColor = Color.White.copy(alpha = 0.06f)
                        ),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("story_text_input")
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StoryTextFont.entries.forEach { option ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (textFont == option) Color.White else Color.White.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .clickable { textFont = option }
                                    .testTag(option.tag)
                            ) {
                                Text(
                                    text = option.label,
                                    color = if (textFont == option) Color.Black else Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StoryTextColors.forEachIndexed { index, option ->
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(option)
                                    .border(
                                        width = if (textColor == option) 2.dp else 1.dp,
                                        color = Color.White,
                                        shape = CircleShape
                                    )
                                    .clickable { textColor = option }
                                    .testTag("story_text_color_$index")
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (textHasBackground) StoryEditorBlue else Color.White.copy(alpha = 0.16f),
                            modifier = Modifier
                                .clickable { textHasBackground = !textHasBackground }
                                .testTag("story_text_background_toggle")
                        ) {
                            Text(
                                text = if (textHasBackground) "Background on" else "Background",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Button(
                            onClick = {
                                if (textDraft.isNotBlank()) {
                                    addElement(
                                        kind = StoryElementKind.TEXT,
                                        text = textDraft.trim(),
                                        font = textFont,
                                        color = textColor,
                                        hasBackground = textHasBackground
                                    )
                                    textDraft = ""
                                    activeTool = StoryEditorTool.FILTERS
                                }
                            },
                            enabled = textDraft.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = StoryEditorBlue, contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier
                                .height(34.dp)
                                .testTag("story_text_add")
                        ) {
                            Text("Add", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                StoryEditorTool.EMOJI -> LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    items(StoryEditorEmojis) { emoji ->
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.12f),
                            modifier = Modifier
                                .size(42.dp)
                                .clickable { addElement(StoryElementKind.EMOJI, emoji) }
                                .testTag("story_editor_emoji_$emoji")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(emoji, fontSize = 20.sp)
                            }
                        }
                    }
                }

                StoryEditorTool.STICKERS -> LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    items(StoryEditorStickers) { sticker ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.12f),
                            modifier = Modifier
                                .size(46.dp)
                                .clickable { addElement(StoryElementKind.STICKER, sticker) }
                                .testTag("story_editor_sticker_$sticker")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(sticker, fontSize = 22.sp)
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StoryToolButton(
                    label = "Filters",
                    tag = "story_tool_filters",
                    selected = activeTool == StoryEditorTool.FILTERS,
                    onClick = { activeTool = StoryEditorTool.FILTERS }
                )
                StoryToolButton(
                    label = "Adjust",
                    tag = "story_tool_adjust",
                    selected = activeTool == StoryEditorTool.ADJUST,
                    onClick = { activeTool = StoryEditorTool.ADJUST }
                )
                StoryToolButton(
                    label = "Text",
                    tag = "story_tool_text",
                    selected = activeTool == StoryEditorTool.TEXT,
                    onClick = { activeTool = StoryEditorTool.TEXT },
                    icon = { Icon(Icons.Filled.TextFields, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
                )
                StoryToolButton(
                    label = "Emoji",
                    tag = "story_tool_emoji",
                    selected = activeTool == StoryEditorTool.EMOJI,
                    onClick = { activeTool = StoryEditorTool.EMOJI }
                )
                StoryToolButton(
                    label = "Stickers",
                    tag = "story_tool_stickers",
                    selected = activeTool == StoryEditorTool.STICKERS,
                    onClick = { activeTool = StoryEditorTool.STICKERS }
                )
            }
        }
    }
}

private enum class StoryEditorTool { FILTERS, ADJUST, TEXT, EMOJI, STICKERS }

@Composable
private fun StoryEditorElementView(
    element: StoryEditorElement,
    isSelected: Boolean,
    containerWidthPx: Float,
    containerHeightPx: Float,
    onSelect: () -> Unit,
    onMove: (dxFraction: Float, dyFraction: Float) -> Unit,
    onDragStart: () -> Unit
) {
    Box(
        modifier = Modifier
            .offsetByFraction(element, containerWidthPx, containerHeightPx)
            .graphicsLayer(
                rotationZ = element.rotation,
                scaleX = element.scale,
                scaleY = element.scale
            )
            .then(
                if (isSelected) {
                    Modifier.border(1.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                } else {
                    Modifier
                }
            )
            .pointerInput(element.id) {
                detectDragGestures(
                    onDragStart = { onDragStart() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        if (containerWidthPx > 0f && containerHeightPx > 0f) {
                            onMove(dragAmount.x / containerWidthPx, dragAmount.y / containerHeightPx)
                        }
                    }
                )
            }
            .clickable { onSelect() }
            .testTag("story_editor_element_${element.id}")
    ) {
        val textColor = element.color
        val fontSize = when (element.kind) {
            StoryElementKind.TEXT -> 20.sp
            StoryElementKind.EMOJI -> 34.sp
            StoryElementKind.STICKER -> 40.sp
        }
        val fontFamily = when (element.font) {
            StoryTextFont.STANDARD -> PlusJakartaSansFamily
            StoryTextFont.SERIF -> FontFamily.Serif
            StoryTextFont.SCRIPT -> GrandHotelFamily
        }
        Text(
            text = element.text,
            color = textColor,
            fontSize = fontSize,
            fontFamily = fontFamily,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .then(
                    if (element.kind == StoryElementKind.TEXT && element.hasBackground) {
                        Modifier
                            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    } else {
                        Modifier.padding(2.dp)
                    }
                )
        )
    }
}

private fun Modifier.offsetByFraction(
    element: StoryEditorElement,
    containerWidthPx: Float,
    containerHeightPx: Float
): Modifier = this.offset {
    IntOffset(
        ((element.xFraction - 0.5f) * containerWidthPx).roundToInt(),
        ((element.yFraction - 0.5f) * containerHeightPx).roundToInt()
    )
}

@Composable
private fun StoryFilterChip(
    preset: StoryFilterPreset,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Color.White else Color.White.copy(alpha = 0.14f),
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag(preset.tag)
    ) {
        Text(
            text = preset.label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) Color.Black else Color.White,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun StoryAdjustSlider(
    label: String,
    tag: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.width(72.dp)
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = valueRange,
            modifier = Modifier
                .weight(1f)
                .testTag(tag)
        )
    }
}

@Composable
private fun StoryToolButton(
    label: String,
    tag: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: (@Composable () -> Unit)? = null
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag(tag)
    ) {
        if (icon != null) {
            icon()
        } else {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(if (selected) StoryEditorBlue else Color.White.copy(alpha = 0.4f))
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) StoryEditorBlue else Color.White,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@Composable
private fun StoryElementControl(
    label: String,
    tag: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag(tag)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            icon()
            Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = 9.sp)
        }
    }
}

@Composable
private fun StoryTextColorButton(tag: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag(tag)
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(StoryTextColors.first())
                .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
        )
    }
}

