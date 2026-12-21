package com.jtech.zemer.net

import java.util.Locale

/** The language the app is shown in, as the Zemer servers are told it ([ZemerHeaders.LANG_HEADER]). */
object AppLanguage {
    /** The app's own language before Android 13, set where it is applied; from Android 13 the process locale is it. */
    @Volatile
    var chosen: Locale? = null

    /**
     * "he" when the app is shown in Hebrew, the one language the servers name playlists, stations and genres in
     * besides English; null otherwise. Part of every cache key over those names.
     */
    fun serverTag(): String? = (chosen ?: Locale.getDefault()).language.takeIf { it == "he" || it == "iw" }?.let { "he" }
}
