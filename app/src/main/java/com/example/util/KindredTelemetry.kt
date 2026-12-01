package com.example.util

import android.content.Context
import android.os.Bundle
import android.util.Log
import com.google.firebase.analytics.FirebaseAnalytics

/**
 * Thin, crash-safe access point for Firebase Analytics.
 *
 * Telemetry must never break a user flow, so every call is best-effort: initialization and logging
 * failures are swallowed and only logged at debug level. The application context is captured once
 * in [initialize] so callers (view models, composables) do not need to pass a Context.
 *
 * Remote crash reporting is intentionally not wired here. Firebase Crashlytics requires its Gradle
 * plugin to generate a build id; adding only the SDK makes FirebaseInitProvider throw
 * "The Crashlytics build ID is missing" while the process starts, which crashes the app before any
 * code in this class runs. Non-fatal failures are logged locally, and the Application keeps the
 * last fatal crash in preferences until Crashlytics (plugin included) is adopted properly.
 */
object KindredTelemetry {
    private const val TAG = "KindredTelemetry"

    @Volatile
    private var analytics: FirebaseAnalytics? = null

    /** Called once from [com.example.KindredApplication.onCreate]. Safe to call repeatedly. */
    fun initialize(context: Context) {
        val appContext = context.applicationContext
        if (analytics == null) {
            analytics = runCatching { FirebaseAnalytics.getInstance(appContext) }
                .onFailure { Log.d(TAG, "Firebase Analytics unavailable", it) }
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

    /** Records a handled failure locally without crashing the app or alerting the user. */
    fun recordNonFatal(throwable: Throwable, context: String? = null) {
        Log.e(TAG, context ?: "Non-fatal error", throwable)
    }

    /** Attaches a breadcrumb to subsequent local crash logs. */
    fun crashKey(key: String, value: String) {
        Log.d(TAG, "crashKey $key=$value")
    }

    /** Identifies the signed-in member for analytics. */
    fun setUserId(userId: String?) {
        val analytics = analytics ?: return
        runCatching { analytics.setUserId(userId) }
            .onFailure { Log.d(TAG, "analytics.setUserId failed", it) }
    }
}
