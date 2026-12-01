package com.example.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/** One emoji placed on the story canvas, positioned as a fraction of the frame. */
data class StoryEmojiPlacement(
    val emoji: String,
    val xFraction: Float,
    val yFraction: Float
)

/** A track shown on the story's music sticker. Audio itself is not attached. */
data class StoryMusicTrack(
    val title: String,
    val artist: String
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

/**
 * Draws a story frame the way the editor preview shows it: filtered media plus emoji
 * stickers and a music sticker, flattened into one bitmap so the story document keeps
 * uploading a single image and the Firestore rules stay untouched.
 */
object StoryOverlayCompositor {

    const val EMOJI_SIZE_FRACTION = 0.16f
    const val MUSIC_CENTER_Y_FRACTION = 0.84f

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

    fun compose(
        source: Bitmap,
        filterIndex: Int,
        emojis: List<StoryEmojiPlacement>,
        music: StoryMusicTrack?
    ): Bitmap {
        val width = source.width.coerceAtLeast(1)
        val height = source.height.coerceAtLeast(1)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val filter = filters.getOrNull(filterIndex)
        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (filter != null && !filter.isOriginal) {
            imagePaint.colorFilter = ColorMatrixColorFilter(toAndroidColorMatrix(filter.values))
        }
        canvas.drawBitmap(source, 0f, 0f, imagePaint)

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

        if (music != null) {
            drawMusicSticker(canvas, width, height, music)
        }

        return output
    }

    private fun drawMusicSticker(
        canvas: Canvas,
        width: Int,
        height: Int,
        music: StoryMusicTrack
    ) {
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = width * 0.040f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = Color.WHITE
        }
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = width * 0.032f
            typeface = Typeface.DEFAULT
            color = Color.argb(210, 255, 255, 255)
        }
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = width * 0.050f
            typeface = Typeface.DEFAULT
            color = Color.WHITE
        }

        val horizontalPadding = width * 0.032f
        val gap = width * 0.014f
        val noteWidth = notePaint.measureText("♫")
        val textWidth = maxOf(
            titlePaint.measureText(music.title),
            artistPaint.measureText(music.artist)
        )
        val pillHeight = width * 0.13f
        val pillWidth = horizontalPadding * 2f + noteWidth + gap + textWidth
        val centerX = width * 0.5f
        val centerY = height * MUSIC_CENTER_Y_FRACTION
        val pill = RectF(
            centerX - pillWidth / 2f,
            centerY - pillHeight / 2f,
            centerX + pillWidth / 2f,
            centerY + pillHeight / 2f
        )
        canvas.drawRoundRect(
            pill,
            pillHeight / 2f,
            pillHeight / 2f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(120, 0, 0, 0) }
        )
        canvas.drawText(
            "♫",
            pill.left + horizontalPadding,
            centerY + notePaint.textSize * 0.35f,
            notePaint
        )
        val textLeft = pill.left + horizontalPadding + noteWidth + gap
        val titleBaseline = centerY - gap * 0.2f
        canvas.drawText(music.title, textLeft, titleBaseline, titlePaint)
        canvas.drawText(
            music.artist,
            textLeft,
            titleBaseline + artistPaint.textSize * 1.35f,
            artistPaint
        )
    }
}
