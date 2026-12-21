package com.jtech.zemer.utils

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale

/** Hebrew under its current code or the old one Android still uses. */
fun Locale.isHebrew(): Boolean = language == "he" || language == "iw"

fun makeTimeString(duration: Long?): String {
    if (duration == null || duration < 0) return ""
    var sec = duration / 1000
    val day = sec / 86400
    sec %= 86400
    val hour = sec / 3600
    sec %= 3600
    val minute = sec / 60
    sec %= 60
    return when {
        day > 0 -> "%d:%02d:%02d:%02d".format(day, hour, minute, sec)
        hour > 0 -> "%d:%02d:%02d".format(hour, minute, sec)
        else -> "%d:%02d".format(minute, sec)
    }
}

/**
 * "Artist • 4:12". On a right-to-left phone each part is isolated, so the line runs right to left whatever language
 * a part is in; without it "Artist • 12 שירים" reads out of order. Left to right the text is only joined.
 */
@Composable
fun joinByBullet(vararg str: String?): String =
    joinByBullet(str.asList(), isolateParts = LocalLayoutDirection.current == LayoutDirection.Rtl)

fun joinByBullet(parts: List<String?>, isolateParts: Boolean): String =
    parts
        .filterNot {
            it.isNullOrEmpty()
        }.joinToString(separator = " • ") { if (isolateParts) bidiIsolate(it!!) else it!! }

/**
 * Wraps [text] in Unicode first-strong isolates (FSI ... PDI) so its direction never reorders the
 * text around it: a Hebrew artist name followed by "1 time" would otherwise flip the whole line
 * into an RTL run and scramble the English parts.
 */
fun bidiIsolate(text: String): String = if (text.isEmpty()) text else "\u2068$text\u2069"
