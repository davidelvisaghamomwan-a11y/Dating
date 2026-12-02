package com.example

import android.app.Application
import android.util.Log
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.KindredMediaApiClient
import com.example.security.configureAppCheck
import com.example.util.MediaImageHelper
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await
import java.io.File

/**
 * Custom Application class for Kindred.
 * Guarantees early Firebase initialization, App Check configuration,
 * singleton Coil ImageLoader + media cache setup, and crash telemetry.
 */
class KindredApplication : Application(), ImageLoaderFactory {

    private val sharedImageLoader: ImageLoader by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val authenticatedOkHttp = KindredMediaApiClient(
            idTokenProvider = { forceRefresh ->
                runCatching {
                    FirebaseAuth.getInstance().currentUser?.getIdToken(forceRefresh)?.await()?.token
                }.getOrNull()
            }
        ).buildAuthenticatedImageClient()

        val builder = ImageLoader.Builder(applicationContext)
            .okHttpClient(authenticatedOkHttp)
            .memoryCache {
                MemoryCache.Builder(applicationContext)
                    .maxSizePercent(0.25)
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(true)

        runCatching {
            val cacheDir = File(applicationContext.cacheDir, "coil_image_cache")
            DiskCache.Builder()
                .directory(cacheDir)
                .maxSizeBytes(100L * 1024L * 1024L)
                .build()
        }.getOrNull()?.let { diskCache ->
            builder.diskCache(diskCache)
        }

        builder.build()
    }

    override fun newImageLoader(): ImageLoader = sharedImageLoader

    override fun onCreate() {
        super.onCreate()

        // 1. Install global uncaught exception logger (chains to default system handler)
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e(TAG, "Uncaught exception on thread: ${thread.name}", throwable)
            runCatching {
                val prefs = getSharedPreferences("kindred_crash_telemetry", MODE_PRIVATE)
                prefs.edit()
                    .putString("last_crash_thread", thread.name)
                    .putString("last_crash_message", throwable.message.orEmpty())
                    .putString("last_crash_stacktrace", Log.getStackTraceString(throwable))
                    .putLong("last_crash_time_ms", System.currentTimeMillis())
                    .commit()
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }

        // 2. Early Firebase initialization before any ContentProvider consumer or Activity
        runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this)
            }
        }.onFailure { err ->
            Log.w(TAG, "FirebaseApp.initializeApp failed in Application.onCreate", err)
        }

        // 3. Early App Check setup (guarded idempotently inside AppCheckInitializer)
        runCatching {
            configureAppCheck(this, null)
        }.onFailure { err ->
            Log.w(TAG, "configureAppCheck failed in Application.onCreate", err)
        }

        // 4. Early image cache initialization
        runCatching {
            MediaImageHelper.initImageCache(this)
        }.onFailure { err ->
            Log.w(TAG, "MediaImageHelper.initImageCache failed in Application.onCreate", err)
        }
    }

    private companion object {
        const val TAG = "KindredApp"
    }
}
