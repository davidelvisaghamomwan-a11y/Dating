package com.example.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import kotlin.math.roundToInt

/** One emoji placed on the story canvas, positioned as a fraction of the visible frame. */
data class StoryEmojiPlacement(
    val emoji: String,
    val xFraction: Float,
    val yFraction: Float
)

/**
 * A story colour filter. [values] is a 4x5 row-major colour matrix with the translation
 * column expressed as 0..1, which is what Compose's ColorMatrix (Skia) expects; the Android
 * ColorMatrix used for the exported bitmap takes the same column scaled to 0..255.
 */
class StoryFilterPreset(
    val label: String,
    val values: FloatArray,
    val isOriginal: Boolean = false
)

/** Region of the source frame that the composer preview actually shows. */
data class StoryCropRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
)

/**
 * Draws a story frame the way the editor preview shows it: the media cropped to the preview's
 * aspect ratio, the chosen filter, then the emoji stickers, flattened into one bitmap so the
 * story document keeps uploading a single image and the Firestore rules stay untouched.
 */
object StoryOverlayCompositor {

    const val EMOJI_SIZE_FRACTION = 0.16f

    private fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )

    val filters: List<StoryFilterPreset> = listOf(
        StoryFilterPreset("Original", identity(), isOriginal = true),
        // Punchy, slightly warm contrast.
        StoryFilterPreset(
            "Clarendon",
            floatArrayOf(
                1.20f, 0f, 0f, 0f, 0.005f,
                0f, 1.15f, 0f, 0f, 0.005f,
                0f, 0f, 1.10f, 0f, 0.010f,
                0f, 0f, 0f, 1f, 0f
            )
        ),
        // Lifted reds, cooler shadows.
        StoryFilterPreset(
            "Juno",
            floatArrayOf(
                1.12f, 0.02f, 0f, 0f, 0.010f,
                0.02f, 1.10f, 0f, 0f, 0f,
                0f, 0.02f, 0.92f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        ),
        // Bright and sunny.
        StoryFilterPreset(
            "Lark",
            floatArrayOf(
                1.08f, 0.04f, 0f, 0f, 0.020f,
                0.02f, 1.10f, 0f, 0f, 0.020f,
                0f, 0.04f, 1.02f, 0f, 0.010f,
                0f, 0f, 0f, 1f, 0f
            )
        ),
        // Warm film wash.
        StoryFilterPreset(
            "Reyes",
            floatArrayOf(
                1.04f, 0.06f, 0.02f, 0f, 0.050f,
                0.03f, 1.02f, 0.02f, 0f, 0.040f,
                0.02f, 0.04f, 0.94f, 0f, 0.030f,
                0f, 0f, 0f, 1f, 0f
            )
        ),
        // Muted, low contrast.
        StoryFilterPreset(
            "Slumber",
            floatArrayOf(
                0.90f, 0.06f, 0.06f, 0f, 0.040f,
                0.06f, 0.88f, 0.06f, 0f, 0.030f,
                0.06f, 0.06f, 0.82f, 0f, 0.030f,
                0f, 0f, 0f, 1f, 0f
            )
        ),
        // Cool, desaturated night look.
        StoryFilterPreset(
            "Moon",
            floatArrayOf(
                0.62f, 0.06f, 0f, 0f, 0.030f,
                0.05f, 0.62f, 0.05f, 0f, 0.030f,
                0f, 0.05f, 0.62f, 0f, 0.030f,
                0f, 0f, 0f, 1f, 0f
            )
        ),
        // Black and white.
        StoryFilterPreset(
            "Noir",
            floatArrayOf(
                0.33f, 0.33f, 0.33f, 0f, 0.010f,
                0.33f, 0.33f, 0.33f, 0f, 0.010f,
                0.33f, 0.33f, 0.33f, 0f, 0.010f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )

    /** Android's ColorMatrix wants the translation column in 0..255, not 0..1. */
    fun toAndroidColorMatrix(values: FloatArray): ColorMatrix {
        val scaled = values.copyOf()
        scaled[4] *= 255f
        scaled[9] *= 255f
        scaled[14] *= 255f
        scaled[19] *= 255f
        return ColorMatrix(scaled)
    }

    /**
     * The part of a [width] x [height] frame that the preview shows when it fills the canvas
     * with ContentScale.Crop: centred, keeping the full height or width and trimming the long
     * side. Passing a null or invalid aspect keeps the whole frame.
     */
    fun centeredCrop(width: Int, height: Int, targetAspectFraction: Float?): StoryCropRect {
        val frame = StoryCropRect(0, 0, width.coerceAtLeast(1), height.coerceAtLeast(1))
        if (targetAspectFraction == null || targetAspectFraction <= 0f) return frame
        val sourceAspect = frame.width.toFloat() / frame.height.toFloat()
        return when {
            sourceAspect > targetAspectFraction -> {
                // Wider than the preview: trim the sides.
                val croppedWidth = (frame.height * targetAspectFraction).roundToInt()
                    .coerceIn(1, frame.width)
                frame.copy(left = (frame.width - croppedWidth) / 2, width = croppedWidth)
            }

            sourceAspect < targetAspectFraction -> {
                // Taller than the preview: trim the top and bottom.
                val croppedHeight = (frame.width / targetAspectFraction).roundToInt()
                    .coerceIn(1, frame.height)
                frame.copy(top = (frame.height - croppedHeight) / 2, height = croppedHeight)
            }

            else -> frame
        }
    }

    fun compose(
        source: Bitmap,
        filterIndex: Int,
        emojis: List<StoryEmojiPlacement>,
        targetAspectFraction: Float? = null
    ): Bitmap {
        val crop = centeredCrop(source.width, source.height, targetAspectFraction)
        val isWholeFrame = crop.left == 0 &&
            crop.top == 0 &&
            crop.width == source.width &&
            crop.height == source.height
        val visible = if (isWholeFrame) {
            source
        } else {
            Bitmap.createBitmap(source, crop.left, crop.top, crop.width, crop.height)
        }

        val width = visible.width.coerceAtLeast(1)
        val height = visible.height.coerceAtLeast(1)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val filter = filters.getOrNull(filterIndex)
        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (filter != null && !filter.isOriginal) {
            imagePaint.colorFilter = ColorMatrixColorFilter(toAndroidColorMatrix(filter.values))
        }
        canvas.drawBitmap(visible, 0f, 0f, imagePaint)

        if (emojis.isNotEmpty()) {
            val textSize = width * EMOJI_SIZE_FRACTION
            val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.textSize = textSize
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT
                color = Color.WHITE
            }
            emojis.forEach { sticker ->
                val x = sticker.xFraction.coerceIn(0f, 1f) * width
                val y = sticker.yFraction.coerceIn(0f, 1f) * height
                canvas.drawText(sticker.emoji, x, y + textSize * 0.35f, emojiPaint)
            }
        }

        if (visible !== source && !visible.isRecycled) visible.recycle()
        return output
    }
}
