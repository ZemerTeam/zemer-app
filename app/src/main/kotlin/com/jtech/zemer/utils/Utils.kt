package com.jtech.zemer.utils

import android.app.Activity
import android.content.res.Configuration
import android.content.res.Resources
import timber.log.Timber
import java.util.Locale

/**
 * Reports a caught exception. Logged at ERROR through Timber, which the
 * [CrashReportingTree] turns into a crash-report non-fatal (with the
 * recent log breadcrumbs attached) in addition to local logcat output in
 * debug builds.
 *
 * @param throwable The exception to report
 * @param context Optional context message for debugging
 */
fun reportException(throwable: Throwable, context: String? = null) {
    // An explicit tag: release builds strip Timber.d but keep its preceding Timber.tag(), whose
    // one-shot tag would otherwise land on this report.
    val tree = Timber.tag(REPORT_TAG)
    if (context != null) {
        tree.e(throwable, "[Exception] %s - thread: %s", context, Thread.currentThread().name)
    } else {
        tree.e(throwable)
    }
}

private const val REPORT_TAG = "Zemer_Report"

/** The language [setAppLocale] chose, null until then and always from Android 13. */
private var appLocale: Locale? = null

/**
 * The app's own language before Android 13. The window also turns to the language's reading direction and hears of the
 * change, or whatever is already on screen (a start reads the setting late) keeps the phone's language.
 */
fun setAppLocale(activity: Activity, locale: Locale) {
    appLocale = locale
    val config = activity.resources.also(::healAppLocale).configuration
    activity.window.decorView.layoutDirection = config.layoutDirection
    activity.window.decorView.dispatchConfigurationChanged(config)
}

/** Puts the app's own language back when the first WebView or a rotation dropped it; a no-op when it is there. */
@Suppress("DEPRECATION", "AppBundleLocaleChanges")
fun healAppLocale(resources: Resources) {
    val locale = appLocale ?: return
    if (resources.configuration.locales[0] == locale) return
    val config = Configuration(resources.configuration)
    config.setLocale(locale)
    resources.updateConfiguration(config, resources.displayMetrics)
}
