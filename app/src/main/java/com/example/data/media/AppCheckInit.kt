package com.example.data.media

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

// App Check contract keys defined by the Firebase SDK and runtime harness.
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

private fun buildFirebaseResourceDiagnostics(context: Context): String {
    val keys = listOf(
        "google_app_id",
        "google_api_key",
        "project_id",
        "gcm_defaultSenderId",
        RECAPTCHA_SITE_KEY_RES
    )
    return keys.joinToString(", ") { name ->
        val id = context.resources.getIdentifier(name, "string", context.packageName)
        val state = if (id == 0) {
            "MISSING"
        } else {
            val value = runCatching { context.getString(id) }.getOrDefault("")
            if (value.isBlank()) "BLANK" else "OK"
        }
        "$name=$state"
    }
}

/**
 * Configures Firebase App Check before Compose UI, ViewModels, or Firebase AI calls run.
 * Must be invoked in MainActivity.onCreate() with the launch Intent.
 */
fun configureAppCheck(context: Context, intent: Intent?) {
    val appContext = context.applicationContext
    try {
        val firebaseApp = if (FirebaseApp.getApps(appContext).isEmpty()) {
            FirebaseApp.initializeApp(appContext)
        } else {
            FirebaseApp.getInstance()
        }

        if (firebaseApp == null || FirebaseApp.getApps(appContext).isEmpty()) {
            val optionsFound = runCatching { FirebaseOptions.fromResource(appContext) != null }
                .getOrDefault(false)
            val resStatus = buildFirebaseResourceDiagnostics(appContext)
            val msg = "FirebaseApp.initializeApp() returned null (optionsFromResource=$optionsFound). " +
                "Verify app/google-services.json was present when this APK was built."
            Log.e(TAG, "$msg | $resStatus")
            AppErrorLogger.recordMessage(
                category = AppErrorCategory.SMART_EAR,
                title = "FirebaseApp not initialized in APK",
                message = msg,
                contextDetails = "Build: ${if (BuildConfig.DEBUG) "DEBUG" else "RELEASE"} | Package: ${appContext.packageName} | Resources: $resStatus",
                dedupeKey = "firebase_app_not_initialized"
            )
            return
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = firebaseApp.persistenceKey
                val prefs = appContext.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit ensures the secret is saved before DebugAppCheckProviderFactory reads it.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(TAG, "No debug token found in Intent extra.")
                AppErrorLogger.recordMessage(
                    category = AppErrorCategory.SMART_EAR,
                    title = "App Check debug token missing",
                    message = "No FIREBASE_APPCHECK_DEBUG_TOKEN found in launch Intent (debug build). On a physical device outside AI Studio, use the signed RELEASE APK (reCAPTCHA App Check).",
                    contextDetails = "Build: DEBUG | Package: ${appContext.packageName}",
                    dedupeKey = "app_check_debug_token_missing"
                )
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val resId = context.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                context.packageName
            )
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    Log.e(TAG, "recaptcha_site_key resource string is blank.")
                    AppErrorLogger.recordMessage(
                        category = AppErrorCategory.SMART_EAR,
                        title = "App Check reCAPTCHA key blank",
                        message = "recaptcha_site_key resource string is blank in release build.",
                        contextDetails = "Build: RELEASE | Package: ${context.packageName}",
                        dedupeKey = "app_check_recaptcha_blank"
                    )
                }
            } else {
                Log.e(TAG, "recaptcha_site_key string resource not found in package.")
                AppErrorLogger.recordMessage(
                    category = AppErrorCategory.SMART_EAR,
                    title = "App Check reCAPTCHA key missing",
                    message = "recaptcha_site_key string resource was not found in package.",
                    contextDetails = "Build: RELEASE | Package: ${context.packageName}",
                    dedupeKey = "app_check_recaptcha_missing"
                )
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
        AppErrorLogger.recordError(
            category = AppErrorCategory.SMART_EAR,
            title = "Firebase App Check initialization failed",
            error = e,
            contextDetails = "Build: ${if (BuildConfig.DEBUG) "DEBUG" else "RELEASE"} | Package: ${context.packageName}",
            dedupeKey = "app_check_init"
        )
    }
}
