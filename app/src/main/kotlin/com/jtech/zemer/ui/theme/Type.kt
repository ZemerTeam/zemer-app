package com.jtech.zemer.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.sp
import com.jtech.zemer.R

// Display font, GENRE SURFACES ONLY (owner scope, 2026-07-30: "only titles and play on genre
// pages and the genre list cards" - NOT app-wide): Heebo heavy cuts, full Hebrew coverage so mixed
// Hebrew/English titles never fall back to system Roboto mid-line. The app-wide type scale below
// stays on the platform default by the same directive.

/** Genre headers/labels. Heavy cuts only - a Normal-weight request still renders the bold cut. */
val HeaderFontFamily = FontFamily(
    Font(R.font.heebo_bold, FontWeight.Normal),
    Font(R.font.heebo_bold, FontWeight.Medium),
    Font(R.font.heebo_extrabold, FontWeight.Bold),
)

/**
 * The type scale on a right-to-left phone. Each text reads in the direction of its own first letter, so an English
 * title keeps its order and its end punctuation, and lines up on the right like the rest of the screen: Compose
 * would otherwise lay every text out right to left. The left-to-right scale is never touched.
 */
internal fun Typography.rightToLeft(): Typography {
    fun TextStyle.rtl() = copy(textDirection = TextDirection.ContentOrRtl, textAlign = TextAlign.Right)
    return copy(
        displayLarge = displayLarge.rtl(),
        displayMedium = displayMedium.rtl(),
        displaySmall = displaySmall.rtl(),
        headlineLarge = headlineLarge.rtl(),
        headlineMedium = headlineMedium.rtl(),
        headlineSmall = headlineSmall.rtl(),
        titleLarge = titleLarge.rtl(),
        titleMedium = titleMedium.rtl(),
        titleSmall = titleSmall.rtl(),
        bodyLarge = bodyLarge.rtl(),
        bodyMedium = bodyMedium.rtl(),
        bodySmall = bodySmall.rtl(),
        labelLarge = labelLarge.rtl(),
        labelMedium = labelMedium.rtl(),
        labelSmall = labelSmall.rtl(),
    )
}

// M3 type scale (https://m3.material.io/styles/typography/type-scale-tokens), platform default
// families throughout (see the scope note above).
val AppTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.25).sp
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 45.sp,
        lineHeight = 52.sp,
        letterSpacing = 0.sp
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = 0.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal, // M3 uses Normal, M2 used Medium
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp // M3 uses 0.5, M2 used 0.15
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
)
