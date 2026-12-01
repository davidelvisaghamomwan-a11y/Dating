package com.example.util

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/**
 * Replaces a story video's audio track with an audio file the user picked.
 *
 * The video samples are copied as they are (no re-encode), so this is fast and does not
 * touch picture quality; only the audio track is swapped. Output is a plain MP4, which is
 * what the story viewer already plays, so no story field or rule change is involved.
 */
object StoryAudioMuxer {

    private const val OUTPUT_DIR = "story_audio"
    private const val FALLBACK_BUFFER_BYTES = 2 * 1024 * 1024

    suspend fun attachAudio(
        context: Context,
        videoFile: File,
        audioUri: Uri
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, OUTPUT_DIR).apply { mkdirs() }
            val output = File(dir, "story_audio_${System.currentTimeMillis()}.mp4")
            val videoExtractor = MediaExtractor()
            val audioExtractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            var started = false
            var wroteSamples = false
            try {
                videoExtractor.setDataSource(videoFile.absolutePath)
                audioExtractor.setDataSource(context, audioUri, null)

                val videoTrackIndex = firstTrackIndex(videoExtractor, "video/")
                    ?: throw IllegalArgumentException("This video has no picture to keep.")
                val audioTrackIndex = firstTrackIndex(audioExtractor, "audio/")
                    ?: throw IllegalArgumentException("That file has no audio track.")

                videoExtractor.selectTrack(videoTrackIndex)
                audioExtractor.selectTrack(audioTrackIndex)

                val videoFormat = videoExtractor.getTrackFormat(videoTrackIndex)
                val audioFormat = audioExtractor.getTrackFormat(audioTrackIndex)
                val videoDurationUs = videoFormat.longOrDefault(
                    MediaFormat.KEY_DURATION,
                    Long.MAX_VALUE
                )

                muxer = MediaMuxer(
                    output.absolutePath,
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                )
                val videoOutTrack = muxer.addTrack(videoFormat)
                val audioOutTrack = muxer.addTrack(audioFormat)
                muxer.start()
                started = true

                wroteSamples = copySamples(
                    extractor = videoExtractor,
                    muxer = muxer,
                    trackIndex = videoOutTrack,
                    maxSampleTimeUs = videoDurationUs,
                    format = videoFormat
                )
                copySamples(
                    extractor = audioExtractor,
                    muxer = muxer,
                    trackIndex = audioOutTrack,
                    maxSampleTimeUs = videoDurationUs,
                    format = audioFormat
                )

                if (!wroteSamples) {
                    throw IllegalStateException("This video has no frames to keep.")
                }
                muxer.stop()
                started = false
                if (!output.exists() || output.length() <= 0L) {
                    throw IllegalStateException("Could not write the story with audio.")
                }
                output
            } catch (t: Throwable) {
                if (started) runCatching { muxer?.stop() }
                output.delete()
                throw t
            } finally {
                runCatching { muxer?.release() }
                runCatching { videoExtractor.release() }
                runCatching { audioExtractor.release() }
            }
        }
    }

    private fun firstTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int? {
        for (index in 0 until extractor.trackCount) {
            val mime = runCatching {
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
            }.getOrNull() ?: continue
            if (mime.startsWith(mimePrefix)) return index
        }
        return null
    }

    private fun MediaFormat.longOrDefault(key: String, fallback: Long): Long =
        if (containsKey(key)) runCatching { getLong(key) }.getOrDefault(fallback) else fallback

    /** Copies every sample up to [maxSampleTimeUs]; returns whether anything was written. */
    private fun copySamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        trackIndex: Int,
        maxSampleTimeUs: Long,
        format: MediaFormat
    ): Boolean {
        val bufferBytes = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            runCatching { format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }
                .getOrDefault(FALLBACK_BUFFER_BYTES)
                .coerceAtLeast(64 * 1024)
        } else {
            FALLBACK_BUFFER_BYTES
        }
        var buffer = ByteBuffer.allocateDirect(bufferBytes)
        val info = MediaCodec.BufferInfo()
        var wrote = false
        while (true) {
            // A keyframe can be larger than the track's advertised max input size; grow the
            // buffer instead of letting readSampleData fail and truncate the clip.
            val pendingSampleSize = runCatching { extractor.sampleSize.toInt() }.getOrDefault(-1)
            if (pendingSampleSize > buffer.capacity()) {
                buffer = ByteBuffer.allocateDirect(pendingSampleSize)
            }
            val size = runCatching { extractor.readSampleData(buffer, 0) }.getOrDefault(-1)
            if (size < 0) break
            val timeUs = extractor.sampleTime
            if (timeUs < 0L || timeUs > maxSampleTimeUs) break
            info.set(0, size, timeUs, extractor.sampleFlags)
            muxer.writeSampleData(trackIndex, buffer, info)
            wrote = true
            if (!extractor.advance()) break
        }
        return wrote
    }
}
