package com.example.util

import android.content.Context
import android.os.Bundle
import android.util.Log
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Thin, crash-safe access point for Firebase Analytics and Crashlytics.
 *
 * Telemetry must never break a user flow, so every call is best-effort: initialization and logging
 * failures are swallowed and only logged at debug level. The application context is captured once
 * in [initialize] so callers (view models, composables) do not need to pass a Context.
 *
 * Analytics and Crashlytics are only available when the build ships a google-services.json for a
 * Firebase project that has them enabled; locally built APKs without that file simply no-op.
 */
object KindredTelemetry {
    private const val TAG = "KindredTelemetry"

    @Volatile
    private var analytics: FirebaseAnalytics? = null

    @Volatile
    private var crashlytics: FirebaseCrashlytics? = null

    /** Called once from [com.example.KindredApplication.onCreate]. Safe to call repeatedly. */
    fun initialize(context: Context) {
        val appContext = context.applicationContext
        if (analytics == null) {
            analytics = runCatching { FirebaseAnalytics.getInstance(appContext) }
                .onFailure { Log.d(TAG, "Firebase Analytics unavailable", it) }
                .getOrNull()
        }
        if (crashlytics == null) {
            crashlytics = runCatching { FirebaseCrashlytics.getInstance() }
                .onFailure { Log.d(TAG, "Firebase Crashlytics unavailable", it) }
                .getOrNull()
        }
    }

    /**
     * Logs a product event. Values are coerced into Bundle-compatible types; unsupported values are
     * stringified so a logging mistake can never throw inside a user action.
     */
    fun event(name: String, vararg params: Pair<String, Any?>) {
        val analytics = analytics ?: return
        runCatching {
            val bundle = Bundle()
            params.forEach { (key, value) ->
                when (value) {
                    null -> Unit
                    is Int -> bundle.putInt(key, value)
                    is Long -> bundle.putLong(key, value)
                    is Double -> bundle.putDouble(key, value)
                    is Float -> bundle.putFloat(key, value)
                    is Boolean -> bundle.putBoolean(key, value)
                    else -> bundle.putString(key, value.toString())
                }
            }
            analytics.logEvent(name, bundle)
        }.onFailure { Log.d(TAG, "logEvent($name) failed", it) }
    }

    /** Records a handled failure without crashing the app or alerting the user. */
    fun recordNonFatal(throwable: Throwable, context: String? = null) {
        val crashlytics = crashlytics ?: return
        runCatching {
            if (!context.isNullOrBlank()) crashlytics.log(context)
            crashlytics.recordException(throwable)
        }.onFailure { Log.d(TAG, "recordNonFatal failed", it) }
    }

    /** Attaches an arbitrary breadcrumb to future crash reports. */
    fun crashKey(key: String, value: String) {
        val crashlytics = crashlytics ?: return
        runCatching { crashlytics.setCustomKey(key, value) }
            .onFailure { Log.d(TAG, "setCustomKey($key) failed", it) }
    }

    /** Identifies the signed-in member for crash reports and analytics. */
    fun setUserId(userId: String?) {
        crashlytics?.let { crashlytics ->
            runCatching { crashlytics.setUserId(userId.orEmpty()) }
                .onFailure { Log.d(TAG, "crashlytics.setUserId failed", it) }
        }
        analytics?.let { analytics ->
            runCatching { analytics.setUserId(userId) }
                .onFailure { Log.d(TAG, "analytics.setUserId failed", it) }
        }
    }
}
