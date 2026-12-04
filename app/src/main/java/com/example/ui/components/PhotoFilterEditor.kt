package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.util.MediaImageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

enum class KindredPhotoFilter(val label: String) {
    ORIGINAL("Original"),
    WARM("Warm"),
    COOL("Cool"),
    VINTAGE("Vintage"),
    BLACK_WHITE("B&W"),
    CONTRAST_POP("Contrast Pop"),
    FADE("Fade"),
    GOLDEN("Golden")
}

data class PhotoEditSettings(
    val filter: KindredPhotoFilter = KindredPhotoFilter.ORIGINAL,
    val intensity: Float = 1f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val warmth: Float = 0f,
    val cropAspectRatio: Float = 4f / 5f
) {
    fun reset() = PhotoEditSettings()
}

object KindredPhotoFilterProcessor {
    fun composeColorMatrix(settings: PhotoEditSettings): ColorMatrix {
        val identity = identityMatrix()
        val preset = presetMatrix(settings.filter)
        val filter = interpolate(identity, preset, settings.intensity.coerceIn(0f, 1f))
        val brightness = matrix(
            1f, 0f, 0f, 0f, settings.brightness.coerceIn(-1f, 1f) * 255f,
            0f, 1f, 0f, 0f, settings.brightness.coerceIn(-1f, 1f) * 255f,
            0f, 0f, 1f, 0f, settings.brightness.coerceIn(-1f, 1f) * 255f,
            0f, 0f, 0f, 1f, 0f
        )
        val contrast = matrix(
            settings.contrast, 0f, 0f, 0f, 128f * (1f - settings.contrast),
            0f, settings.contrast, 0f, 0f, 128f * (1f - settings.contrast),
            0f, 0f, settings.contrast, 0f, 128f * (1f - settings.contrast),
            0f, 0f, 0f, 1f, 0f
        )
        val saturation = saturationMatrix(settings.saturation)
        val warmth = matrix(
            1f + settings.warmth.coerceIn(-1f, 1f) * 0.22f, 0f, 0f, 0f, 0f,
            0f, 1f + settings.warmth.coerceIn(-1f, 1f) * 0.04f, 0f, 0f, 0f,
            0f, 0f, 1f - settings.warmth.coerceIn(-1f, 1f) * 0.22f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
        return ColorMatrix(multiply(warmth, multiply(saturation, multiply(contrast, multiply(brightness, filter)))))
    }

    suspend fun exportJpegDataUrl(sourceDataUrl: String, settings: PhotoEditSettings): String? =
        withContext(Dispatchers.Default) {
            val source = MediaImageHelper.decodeBitmapFromDataUrl(sourceDataUrl) ?: return@withContext null
            val targetRatio = settings.cropAspectRatio.coerceIn(0.5f, 1.5f)
            val sourceRatio = source.width.toFloat() / source.height.coerceAtLeast(1)
            val cropped = if (sourceRatio > targetRatio) {
                val cropWidth = (source.height * targetRatio).toInt().coerceIn(1, source.width)
                Bitmap.createBitmap(source, (source.width - cropWidth) / 2, 0, cropWidth, source.height)
            } else {
                val cropHeight = (source.width / targetRatio).toInt().coerceIn(1, source.height)
                Bitmap.createBitmap(source, 0, (source.height - cropHeight) / 2, source.width, cropHeight)
            }
            val output = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(
                    android.graphics.ColorMatrix(composeColorMatrix(settings).values)
                )
            }
            AndroidCanvas(output).drawBitmap(cropped, 0f, 0f, paint)
            if (cropped !== source) cropped.recycle()
            ByteArrayOutputStream().use { stream ->
                if (!output.compress(Bitmap.CompressFormat.JPEG, 92, stream)) {
                    output.recycle()
                    return@withContext null
                }
                output.recycle()
                "data:image/jpeg;base64," + Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
            }
        }

    private fun presetMatrix(filter: KindredPhotoFilter): FloatArray = when (filter) {
        KindredPhotoFilter.ORIGINAL -> identityMatrix()
        KindredPhotoFilter.WARM -> matrix(
            1.08f, 0f, 0f, 0f, 7f, 0f, 1.02f, 0f, 0f, 2f,
            0f, 0f, 0.90f, 0f, -3f, 0f, 0f, 0f, 1f, 0f
        )
        KindredPhotoFilter.COOL -> matrix(
            0.92f, 0f, 0f, 0f, -2f, 0f, 1.01f, 0f, 0f, 0f,
            0f, 0f, 1.10f, 0f, 5f, 0f, 0f, 0f, 1f, 0f
        )
        KindredPhotoFilter.VINTAGE -> multiply(
            matrix(
                0.90f, 0f, 0f, 0f, 12f, 0f, 0.84f, 0f, 0f, 8f,
                0f, 0f, 0.70f, 0f, 2f, 0f, 0f, 0f, 1f, 0f
            ),
            saturationMatrix(0.72f)
        )
        KindredPhotoFilter.BLACK_WHITE -> saturationMatrix(0f)
        KindredPhotoFilter.CONTRAST_POP -> matrix(
            1.24f, 0f, 0f, 0f, -28f, 0f, 1.24f, 0f, 0f, -28f,
            0f, 0f, 1.24f, 0f, -28f, 0f, 0f, 0f, 1f, 0f
        )
        KindredPhotoFilter.FADE -> matrix(
            0.88f, 0f, 0f, 0f, 24f, 0f, 0.88f, 0f, 0f, 24f,
            0f, 0f, 0.88f, 0f, 24f, 0f, 0f, 0f, 1f, 0f
        )
        KindredPhotoFilter.GOLDEN -> matrix(
            1.12f, 0f, 0f, 0f, 10f, 0f, 1.04f, 0f, 0f, 4f,
            0f, 0f, 0.82f, 0f, -5f, 0f, 0f, 0f, 1f, 0f
        )
    }

    private fun saturationMatrix(value: Float): FloatArray {
        val s = value.coerceIn(0f, 2f)
        val r = 0.213f * (1f - s)
        val g = 0.715f * (1f - s)
        val b = 0.072f * (1f - s)
        return matrix(
            r + s, g, b, 0f, 0f,
            r, g + s, b, 0f, 0f,
            r, g, b + s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    }

    private fun identityMatrix() = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )

    private fun matrix(vararg values: Float) = values

    private fun interpolate(a: FloatArray, b: FloatArray, amount: Float): FloatArray =
        FloatArray(20) { i -> a[i] + (b[i] - a[i]) * amount }

    // Multiplies two 4x5 affine color matrices (left applied after right).
    private fun multiply(left: FloatArray, right: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0..3) {
            for (col in 0..3) {
                var value = 0f
                for (k in 0..3) value += left[row * 5 + k] * right[k * 5 + col]
                out[row * 5 + col] = value
            }
            var offset = left[row * 5 + 4]
            for (k in 0..3) offset += left[row * 5 + k] * right[k * 5 + 4]
            out[row * 5 + 4] = offset
        }
        return out
    }
}

@Composable
fun KindredPhotoEditor(
    photos: List<String>,
    settings: List<PhotoEditSettings>,
    selectedIndex: Int,
    onSelectPhoto: (Int) -> Unit,
    onSettingsChange: (Int, PhotoEditSettings) -> Unit,
    onApplyToAll: () -> Unit,
    onReset: () -> Unit,
    onRemovePhoto: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (photos.isEmpty()) return
    val index = selectedIndex.coerceIn(0, photos.lastIndex)
    val source = photos[index]
    val current = settings.getOrNull(index) ?: PhotoEditSettings()
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = source) {
        value = withContext(Dispatchers.IO) {
            MediaImageHelper.decodeBase64DataUrl(source)
        }
    }
    val colorMatrix = KindredPhotoFilterProcessor.composeColorMatrix(current)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Edit photos", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Photo ${index + 1} of ${photos.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onApplyToAll, enabled = photos.size > 1) {
                    Text("Apply to all")
                }
                OutlinedButton(onClick = onReset) {
                    androidx.compose.material3.Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset")
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(current.cropAspectRatio)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF17131B))
                .testTag("photo_filter_live_preview"),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!,
                    contentDescription = "Edited photo preview",
                    contentScale = ContentScale.Crop,
                    colorFilter = ColorFilter.colorMatrix(colorMatrix),
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text("Loading photo preview...", color = Color.White)
            }
        }

        if (photos.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                photos.forEachIndexed { photoIndex, photo ->
                    val thumb by produceState<ImageBitmap?>(initialValue = null, key1 = photo) {
                        value = withContext(Dispatchers.IO) { MediaImageHelper.decodeBase64DataUrl(photo) }
                    }
                    val thumbSettings = settings.getOrNull(photoIndex) ?: PhotoEditSettings()
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .border(
                                width = if (photoIndex == index) 2.dp else 1.dp,
                                color = if (photoIndex == index) CoralRose else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(9.dp)
                            )
                            .clickable { onSelectPhoto(photoIndex) }
                    ) {
                        if (thumb != null) {
                            Image(
                                bitmap = thumb!!,
                                contentDescription = "Select photo ${photoIndex + 1}",
                                contentScale = ContentScale.Crop,
                                colorFilter = ColorFilter.colorMatrix(
                                    KindredPhotoFilterProcessor.composeColorMatrix(thumbSettings)
                                ),
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(20.dp)
                                .background(Color.Black.copy(alpha = 0.72f), CircleShape)
                                .clickable { onRemovePhoto(photoIndex) },
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.material3.Icon(
                                Icons.Filled.Close,
                                contentDescription = "Remove photo ${photoIndex + 1}",
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Crop ratio", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { onSettingsChange(index, current.copy(cropAspectRatio = 4f / 5f)) }) {
                Text("4:5", color = if (current.cropAspectRatio < 0.9f) CoralRose else MaterialTheme.colorScheme.onSurface)
            }
            TextButton(onClick = { onSettingsChange(index, current.copy(cropAspectRatio = 1f)) }) {
                Text("1:1", color = if (current.cropAspectRatio >= 0.9f) CoralRose else MaterialTheme.colorScheme.onSurface)
            }
        }

        Text("Filters", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            KindredPhotoFilter.values().forEach { filter ->
                val selected = current.filter == filter
                Column(
                    modifier = Modifier
                        .width(76.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) CoralRose.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainer)
                        .border(
                            if (selected) 2.dp else 1.dp,
                            if (selected) CoralRose else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(12.dp)
                        )
                        .clickable {
                            onSettingsChange(index, current.copy(filter = filter))
                        }
                        .padding(5.dp)
                        .testTag("photo_filter_${filter.name.lowercase()}")
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap!!,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                colorFilter = ColorFilter.colorMatrix(
                                    KindredPhotoFilterProcessor.composeColorMatrix(
                                        current.copy(filter = filter)
                                    )
                                ),
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        if (selected) {
                            Surface(color = CoralRose, shape = CircleShape, modifier = Modifier.align(Alignment.TopEnd).padding(3.dp)) {
                                androidx.compose.material3.Icon(
                                    Icons.Filled.Check,
                                    contentDescription = "Selected",
                                    tint = Color.White,
                                    modifier = Modifier.padding(2.dp).size(12.dp)
                                )
                            }
                        }
                    }
                    Text(
                        filter.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }

        Text("Filter strength ${(current.intensity * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
        Slider(
            value = current.intensity,
            onValueChange = { onSettingsChange(index, current.copy(intensity = it)) },
            valueRange = 0f..1f,
            modifier = Modifier.testTag("photo_filter_intensity_slider")
        )

        Text("Adjust", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        PhotoAdjustmentSlider("Brightness", current.brightness, -0.5f..0.5f) {
            onSettingsChange(index, current.copy(brightness = it))
        }
        PhotoAdjustmentSlider("Contrast", current.contrast, 0.5f..1.5f) {
            onSettingsChange(index, current.copy(contrast = it))
        }
        PhotoAdjustmentSlider("Saturation", current.saturation, 0f..2f) {
            onSettingsChange(index, current.copy(saturation = it))
        }
        PhotoAdjustmentSlider("Warmth", current.warmth, -1f..1f) {
            onSettingsChange(index, current.copy(warmth = it))
        }
    }
}

@Composable
private fun PhotoAdjustmentSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(
                "${(value * if (label == "Contrast" || label == "Saturation") 100f else 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
