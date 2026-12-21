package com.jtech.zemer.ui.utils

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection.Ltr
import androidx.compose.ui.unit.LayoutDirection.Rtl
import com.jtech.zemer.R
import com.jtech.zemer.search.ZemerResultMapper
import com.jtech.zemer.ui.theme.AppTypography
import com.jtech.zemer.ui.theme.rightToLeft
import com.jtech.zemer.utils.joinByBullet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class RtlLayoutTest {

    @Test
    fun `the back tap is the leading 35 percent of the screen in both directions`() {
        assertTrue(isStatusBackTap(0f, 1000, Ltr))
        assertTrue(isStatusBackTap(349f, 1000, Ltr))
        assertFalse(isStatusBackTap(350f, 1000, Ltr))
        assertFalse(isStatusBackTap(1000f, 1000, Ltr))

        assertTrue(isStatusBackTap(1000f, 1000, Rtl))
        assertTrue(isStatusBackTap(651f, 1000, Rtl))
        assertFalse(isStatusBackTap(650f, 1000, Rtl))
        assertFalse(isStatusBackTap(0f, 1000, Rtl))
    }

    @Test
    fun `slides turn around only on a right-to-left phone`() {
        assertEquals(1, Ltr.sign)
        assertEquals(-1, Rtl.sign)
    }

    @Test
    fun `right-to-left type changes only the direction and the alignment`() {
        val rtl = AppTypography.rightToLeft()
        assertEquals(
            AppTypography.bodyLarge.copy(textDirection = TextDirection.ContentOrRtl, textAlign = TextAlign.Right),
            rtl.bodyLarge,
        )
        listOf(
            rtl.displayLarge, rtl.displayMedium, rtl.displaySmall, rtl.headlineLarge, rtl.headlineMedium,
            rtl.headlineSmall, rtl.titleLarge, rtl.titleMedium, rtl.titleSmall, rtl.bodyLarge, rtl.bodyMedium,
            rtl.bodySmall, rtl.labelLarge, rtl.labelMedium, rtl.labelSmall,
        ).forEach { assertEquals(TextDirection.ContentOrRtl, it.textDirection) }
    }

    @Test
    fun `only text that opens with a left-to-right letter reads left to right`() {
        assertFalse(readsRightToLeft("Purim in Strelisk פורים"))
        assertTrue(readsRightToLeft("פורים Purim"))
        assertFalse(readsRightToLeft("\"8th Day\""))
        assertTrue(readsRightToLeft("\"שמח\" 2"))
        assertTrue(readsRightToLeft("4:12"))
        assertTrue(readsRightToLeft(""))
        assertTrue(readsRightToLeft(joinByBullet(listOf("Avraham Fried", "4:12"), isolateParts = true)))
    }

    @Test
    fun `section titles translate, and an unknown one is left as it came`() {
        assertEquals(R.string.albums, ZemerResultMapper.sectionTitleRes("Albums"))
        assertEquals(R.string.filter_episodes, ZemerResultMapper.sectionTitleRes(ZemerResultMapper.TITLE_EPISODES))
        assertNull(ZemerResultMapper.sectionTitleRes("Something new"))
    }

    /**
     * Text reads in the direction of its first letter, so a Hebrew sentence that opens with an English word or a
     * placeholder (whose value may be English) would be laid out left to right. Such a string starts with \u200F.
     */
    @Test
    fun `every Hebrew sentence starts right to left`() {
        val root = File(System.getProperty("user.dir")).let { if (File(it, "src/main/res").isDirectory) it else File(it, "app") }
        // A number has no direction of its own; a text argument counts as English.
        val numberArgument = Regex("""%(\d+\$)?d""")
        val wrong = listOf("strings.xml", "metrolist_strings.xml").flatMap { name ->
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(File(root, "src/main/res/values-iw/$name"))
            listOf("string", "item").flatMap { tag ->
                val nodes = document.getElementsByTagName(tag)
                (0 until nodes.length).map { nodes.item(it).textContent }
            }
        }.filter { text ->
            val hebrew = text.indexOfFirst { it in '\u05D0'..'\u05EA' }
            val opening = text.take(hebrew.coerceAtLeast(0)).replace(numberArgument, "")
            opening.any { it in 'a'..'z' || it in 'A'..'Z' } && !text.startsWith("\\u200F")
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
