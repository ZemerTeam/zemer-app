package com.jtech.zemer.ui.utils

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection

/**
 * Keeps [content] left to right on a right-to-left phone too: the play controls, the seek bar and the artwork
 * swipe, which every player shows in the direction time runs. Text inside still reads in its own direction.
 */
@Composable
fun LtrLayout(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

/**
 * The style of a field the user types in: what is typed lines up on the side it starts from (English on the left on a
 * right-to-left phone), not on the right edge the right-to-left type scale gives every shown text. A left-to-right
 * phone looks the same.
 */
fun TextStyle.typed(): TextStyle = copy(textAlign = TextAlign.Start)

/**
 * Wraps a text that scrolls when it is too long (`basicMarquee`, `gentleMarquee`): the scroll starts from the side
 * the layout starts on, so on a right-to-left phone an English [text] would open on its last words. This lays that one
 * text out the way it reads, inside an [LtrLayout] too. A left-to-right phone is left alone.
 */
@Composable
fun MarqueeDirection(text: String, content: @Composable () -> Unit) {
    if (LocalConfiguration.current.layoutDirection != View.LAYOUT_DIRECTION_RTL) return content()
    CompositionLocalProvider(
        LocalLayoutDirection provides if (readsRightToLeft(text)) LayoutDirection.Rtl else LayoutDirection.Ltr,
        content = content,
    )
}

/**
 * Whether [text] is laid out right to left on a right-to-left phone: its first letter decides, isolated parts
 * ([com.jtech.zemer.utils.bidiIsolate]) do not count, and a text with no letters left follows the phone (true).
 */
internal fun readsRightToLeft(text: String): Boolean =
    text.replace(isolatedPart, "").firstOrNull { it.isLetter() }
        ?.let { Character.getDirectionality(it) != Character.DIRECTIONALITY_LEFT_TO_RIGHT } ?: true

private val isolatedPart = Regex("\u2068[^\u2069]*\u2069")

/**
 * Multiplies a raw horizontal offset (a screen slide, a cube face) so it runs the way the layout reads:
 * 1 left to right, -1 right to left. `slideInHorizontally` offsets are physical and never mirror themselves.
 */
val LayoutDirection.sign: Int get() = if (this == LayoutDirection.Rtl) -1 else 1

/** Whether a tap at [x] on a status viewer [width] wide goes back: the leading 35%, the side it started from. */
fun isStatusBackTap(x: Float, width: Int, layoutDirection: LayoutDirection): Boolean =
    (if (layoutDirection == LayoutDirection.Rtl) width - x else x) < width * 0.35f
