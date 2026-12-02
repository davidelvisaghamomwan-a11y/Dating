package com.example.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shrinks camera/gallery photo bytes before they are uploaded to Cloud Storage.
 *
 * Decodes the bounds first and downsamples while decoding so a full-resolution bitmap is never
 * held in memory, applies the EXIF orientation so portrait photos do not upload sideways, then
 * scales the longest edge to [maxSize] and re-encodes as JPEG at [quality].
 */
object ImageCompressor {

    /** Inputs already at or below this size and [maxSize] are returned untouched. */
    private const val SKIP_MAX_BYTES = 200 * 1024

    /**
     * Compresses [bytes] to a JPEG whose longest edge is at most [maxSize] pixels.
     *
     * @throws IOException when the bytes cannot be decoded, so the caller's existing upload
     *   failure path (including the inline-Firestore fallback) runs unchanged.
     */
    fun compressJpeg(bytes: ByteArray, maxSize: Int = 1080, quality: Int = 75): ByteArray {
        if (bytes.isEmpty()) throw IOException("Cannot compress empty image bytes.")
        val safeMaxSize = maxSize.coerceAtLeast(1)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Cannot decode image bytes for compression.")
        }

        if (max(bounds.outWidth, bounds.outHeight) <= safeMaxSize && bytes.size <= SKIP_MAX_BYTES) {
            return bytes
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, safeMaxSize)
        }
        var working = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
            ?: throw IOException("Cannot decode image bytes for compression.")
        try {
            working = applyExifOrientation(working, readExifOrientation(bytes))
            working = scaleToMaxSize(working, safeMaxSize)
            val out = ByteArrayOutputStream()
            if (!working.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), out)) {
                throw IOException("JPEG compression failed.")
            }
            return out.toByteArray()
        } finally {
            if (!working.isRecycled) working.recycle()
        }
    }

    private fun calculateInSampleSize(rawWidth: Int, rawHeight: Int, maxSize: Int): Int {
        var inSampleSize = 1
        val longestEdge = max(rawWidth, rawHeight)
        while (longestEdge / (inSampleSize * 2) >= maxSize) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun readExifOrientation(bytes: ByteArray): Int = try {
        ByteArrayInputStream(bytes).use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }
    } catch (_: Throwable) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val oriented = try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (_: Throwable) {
            bitmap
        }
        if (oriented !== bitmap) bitmap.recycle()
        return oriented
    }

    private fun scaleToMaxSize(bitmap: Bitmap, maxSize: Int): Bitmap {
        val longestEdge = max(bitmap.width, bitmap.height)
        if (longestEdge <= maxSize) return bitmap
        val scale = maxSize.toFloat() / longestEdge.toFloat()
        val targetWidth = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }
}
