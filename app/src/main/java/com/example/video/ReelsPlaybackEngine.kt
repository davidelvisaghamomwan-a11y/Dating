package com.example.video

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/**
 * Shared Media3 ExoPlayer configuration, bounded disk cache, and pre-buffering coordinator
 * for Kindred Reels and video posts.
 */
@OptIn(UnstableApi::class)
object ReelsPlaybackEngine {
    private const val TAG = "ReelsPlaybackEngine"
    private const val MAX_CACHE_BYTES = 180L * 1024L * 1024L // 180 MB LRU disk cache
    private const val DEFAULT_PREFETCH_BYTES = 1_500_000L // ~1.5 MB head buffer for instant swipe playback

    @Volatile
    private var simpleCache: SimpleCache? = null

    @Volatile
    private var databaseProvider: StandaloneDatabaseProvider? = null

    private val prefetchedUrls: MutableSet<String> = Collections.synchronizedSet(
        object : LinkedHashMap<String, Boolean>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean {
                return size > 64
            }
        }.let { Collections.newSetFromMap(it) }
    )

    private fun getOrCreateCache(context: Context): SimpleCache? {
        simpleCache?.let { return it }
        return synchronized(this) {
            simpleCache ?: runCatching {
                val appContext = context.applicationContext
                val cacheDir = File(appContext.cacheDir, "media3_reels_cache").apply { mkdirs() }
                val dbProvider = databaseProvider ?: StandaloneDatabaseProvider(appContext).also {
                    databaseProvider = it
                }
                SimpleCache(
                    cacheDir,
                    LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
                    dbProvider
                ).also { simpleCache = it }
            }.onFailure { err ->
                Log.w(TAG, "Unable to initialize SimpleCache; streaming without disk cache", err)
            }.getOrNull()
        }
    }

    fun buildCacheDataSourceFactory(context: Context): CacheDataSource.Factory? {
        val appContext = context.applicationContext
        val cache = getOrCreateCache(appContext) ?: return null
        val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
            .setAllowCrossProtocolRedirects(true)
        val upstreamFactory = DefaultDataSource.Factory(appContext, httpFactory)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private fun buildDataSourceFactory(context: Context): androidx.media3.datasource.DataSource.Factory {
        val appContext = context.applicationContext
        buildCacheDataSourceFactory(appContext)?.let { return it }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
            .setAllowCrossProtocolRedirects(true)
        return DefaultDataSource.Factory(appContext, httpFactory)
    }

    fun createPlayer(context: Context): ExoPlayer {
        val appContext = context.applicationContext
        val dataSourceFactory = buildDataSourceFactory(appContext)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 2_500,
                /* maxBufferMs = */ 15_000,
                /* bufferForPlaybackMs = */ 600,
                /* bufferForPlaybackAfterRebufferMs = */ 1_200
            )
            .setBackBuffer(2_000, true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val renderersFactory = DefaultRenderersFactory(appContext)
            .setEnableDecoderFallback(true)

        return ExoPlayer.Builder(appContext, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    /* handleAudioFocus = */ false
                )
            }
    }

    /**
     * Pre-buffers the opening segment of a remote HTTP(S) Reel into Media3's [SimpleCache]
     * so vertical swipes begin playback immediately without waiting for cold buffering.
     */
    suspend fun prefetchRemoteVideo(
        context: Context,
        remoteUrl: String,
        maxPrefetchBytes: Long = DEFAULT_PREFETCH_BYTES
    ) {
        val cleanUrl = remoteUrl.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
            !cleanUrl.startsWith("https://", ignoreCase = true)
        ) {
            return
        }
        if (!prefetchedUrls.add(cleanUrl)) {
            return
        }
        withContext(Dispatchers.IO) {
            val cacheFactory = buildCacheDataSourceFactory(context) ?: return@withContext
            val writer = runCatching {
                val dataSpec = DataSpec.Builder()
                    .setUri(Uri.parse(cleanUrl))
                    .setPosition(0L)
                    .setLength(maxPrefetchBytes)
                    .build()
                CacheWriter(
                    cacheFactory.createDataSourceForDownloading(),
                    dataSpec,
                    null,
                    null
                )
            }.getOrNull() ?: return@withContext

            try {
                writer.cache()
            } catch (e: CancellationException) {
                writer.cancel()
                prefetchedUrls.remove(cleanUrl)
                throw e
            } catch (t: Throwable) {
                prefetchedUrls.remove(cleanUrl)
                Log.d(TAG, "Prefetch skipped for $cleanUrl: ${t.message}")
            }
        }
    }
}
