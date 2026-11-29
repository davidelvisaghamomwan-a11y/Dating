package com.example.security

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

private val appCheckProviderInstalled = AtomicBoolean(false)

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val appContext = context.applicationContext ?: context
        if (FirebaseApp.getApps(appContext).isEmpty()) {
            FirebaseApp.initializeApp(appContext)
        }
        if (FirebaseApp.getApps(appContext).isEmpty()) {
            Log.w(TAG, "FirebaseApp not configured; skipping App Check initialization.")
            return
        }

        if (BuildConfig.DEBUG) {
            val debugToken = runCatching { intent?.getStringExtra(DEBUG_TOKEN_EXTRA) }.getOrNull()
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = appContext.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit ensures DebugAppCheckProviderFactory reads the debug token immediately.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            }

            if (appCheckProviderInstalled.compareAndSet(false, true)) {
                try {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance()
                    )
                    Log.d(TAG, "DebugAppCheckProviderFactory installed.")
                } catch (t: Throwable) {
                    appCheckProviderInstalled.set(false)
                    Log.e(TAG, "Failed to install DebugAppCheckProviderFactory", t)
                }
            }
        } else {
            if (appCheckProviderInstalled.compareAndSet(false, true)) {
                val resId = appContext.resources.getIdentifier(
                    RECAPTCHA_SITE_KEY_RES,
                    "string",
                    appContext.packageName
                )
                if (resId != 0) {
                    val siteKey = runCatching { appContext.getString(resId) }.getOrDefault("")
                    if (siteKey.isNotBlank()) {
                        try {
                            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                                RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                            )
                            Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                        } catch (t: Throwable) {
                            appCheckProviderInstalled.set(false)
                            Log.e(TAG, "Failed to install RecaptchaAppCheckProviderFactory", t)
                        }
                    } else {
                        appCheckProviderInstalled.set(false)
                        Log.e(TAG, "recaptcha_site_key resource string is blank.")
                    }
                } else {
                    appCheckProviderInstalled.set(false)
                    Log.e(TAG, "recaptcha_site_key string resource not found in package.")
                }
            }
        }
    } catch (t: Throwable) {
        Log.e(TAG, "Failed to initialize Firebase App Check", t)
    }
}
