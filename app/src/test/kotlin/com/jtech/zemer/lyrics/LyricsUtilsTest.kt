package com.jtech.zemer.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsUtilsTest {
    @Test
    fun `three caption tags in any of the caption languages are automatic captions`() {
        for (tag in listOf("[Music]", "[Musik]", "[Música]", "[Müzik]", "[Muzică]", "[μουσική]", "[संगीत]", "[音楽]", "[음악]", "[музыка]", "[МУЗЫКА]", "[מוזיקה]", "[موسيقى]", "[เพลง]", "[âm nhạc]", "[Applause]", "[Aplausos]", "[מחיאות כפיים]", "[تصفيق]", "[تشویق]", "[Vỗ tay]", "[ปรบมือ]", "[Tepuk tangan]", "[background music]")) {
            assertTrue(tag, LyricsUtils.isCaptionDump("$tag\nwords\n$tag\n$tag"))
            assertFalse(tag, LyricsUtils.isCaptionDump("$tag\nwords\n$tag"))
        }
    }

    @Test
    fun `section labels, line times and the word itself are not caption tags`() {
        assertFalse(LyricsUtils.isCaptionDump("[Chorus]\na\n[Verse 1]\nb\n[Bridge]\nc\n[פזמון]\nd\n[Chorus]"))
        assertFalse(LyricsUtils.isCaptionDump("[00:01.00] music\n[00:02.00] music\n[00:03.00] music\n[00:04.00] music"))
        assertFalse(LyricsUtils.isCaptionDump("[open\nmusic\nclose]\n[open\nmusic\nclose]\n[open\nmusic\nclose]"))
    }

    @Test
    fun `plain line-synced lyrics parse with no words`() {
        val lines = LyricsUtils.parseLyrics("[00:01.50] hello there\n[00:03.00] second")
        assertEquals(2, lines.size)
        assertEquals(LyricsEntry(1500L, "hello there"), lines[0])
        assertTrue(lines[0].words.isEmpty())
        assertFalse(LyricsUtils.isWordSynced("[00:01.50] hello there"))
    }

    @Test
    fun `compact word tags give display text and word timings`() {
        val lines = LyricsUtils.parseLyrics("[00:09.73] <00:09.73>The <00:09.92>club <00:10.28>isn't")
        assertEquals(1, lines.size)
        assertEquals(9730L, lines[0].time)
        assertEquals("The club isn't", lines[0].text)
        assertEquals(
            listOf(LyricsWord(9730L, "The"), LyricsWord(9920L, "club"), LyricsWord(10280L, "isn't")),
            lines[0].words,
        )
    }

    @Test
    fun `spaced word tags with whitespace separators and trailing end tag`() {
        val rich = "[offset:-0.196136956521738]\n[00:18.59] <00:18.59> We're <00:18.81>   <00:18.86> no <00:18.95>   <00:19.01> strangers <00:19.73>"
        assertTrue(LyricsUtils.isWordSynced(rich))
        val lines = LyricsUtils.parseLyrics(rich)
        assertEquals(1, lines.size)
        assertEquals("We're no strangers", lines[0].text)
        assertEquals(listOf(18590L, 18860L, 19010L), lines[0].words.map { it.time })
    }

    @Test
    fun `stripWordTags keeps line timestamps and cleans text`() {
        val rich = "[00:09.73] <00:09.73>The <00:09.92>club\n[00:18.59] <00:18.59> We're <00:18.81>   <00:18.86> no <00:18.95>"
        assertEquals("[00:09.73] The club\n[00:18.59] We're no", LyricsUtils.stripWordTags(rich))
    }

    @Test
    fun `stripWordTags leaves plain and line-synced bodies untouched`() {
        assertEquals("[00:09.73] The club\n[00:18.59] We're no", LyricsUtils.stripWordTags("[00:09.73] The club\n[00:18.59] We're no"))
        assertEquals("just words\nmore words", LyricsUtils.stripWordTags("just words\nmore words"))
    }

    @Test
    fun `sungWordCount counts words started by position`() {
        val words = listOf(LyricsWord(1000L, "a"), LyricsWord(2000L, "b"), LyricsWord(3000L, "c"))
        assertEquals(0, LyricsUtils.sungWordCount(words, 500L))
        assertEquals(1, LyricsUtils.sungWordCount(words, 1000L))
        assertEquals(2, LyricsUtils.sungWordCount(words, 1950L))
        assertEquals(3, LyricsUtils.sungWordCount(words, 9000L))
    }

    /** The shared body gate (Zemer sources and the fetched providers): fewer than four non-blank lines is a stub, not lyrics. */
    @Test
    fun `looksLikeText accepts real lyrics and rejects decoded binary`() {
        assertTrue(LyricsUtils.looksLikeText("שורה ראשונה\nSecond line\n\tindented\r\nלכה דודי"))
        // one stray replacement character in a long body is tolerated
        assertTrue(LyricsUtils.looksLikeText("a fairly long line of real lyrics text here\nand another one\uFFFD"))
        assertFalse(LyricsUtils.looksLikeText("\u001F\uFFFD\b\u0000\uFFFD\uFFFDx\u0003\uFFFD\nabc"))
        assertFalse(LyricsUtils.hasLyricBody("\uFFFD\uFFFD\n\uFFFD\u0001\n\uFFFD\uFFFD\n\u0002\uFFFD"))
    }

    @Test
    fun `hasLyricBody needs four non-blank lines`() {
        assertTrue(LyricsUtils.hasLyricBody("a\nb\n\nc\nd"))
        assertFalse(LyricsUtils.hasLyricBody("a\nb\nc"))
        assertFalse(LyricsUtils.hasLyricBody("a\n \n\t\nb\nc"))
    }

    @Test
    fun `cleanLrc timestamps are locale-independent`() {
        val saved = java.util.Locale.getDefault()
        try {
            for (locale in listOf(java.util.Locale.GERMANY, java.util.Locale.FRANCE, java.util.Locale("ar"), java.util.Locale("tr", "TR"))) {
                java.util.Locale.setDefault(locale)
                assertEquals(locale.toString(), "[00:01.20] a\n[00:02.50] b\n[00:03.00] c\n[00:04.00] d", LyricsUtils.cleanLrc("[00:01.20] a\n[00:02.5] b\n[00:03.00] c\n[00:04.00] d"))
            }
        } finally {
            java.util.Locale.setDefault(saved)
        }
    }

    @Test
    fun `cleanLrc keeps only well-formed monotonic lines and needs four sung ones`() {
        assertEquals("[00:01.20] a\n[00:02.50] b\n[00:03.00] c\n[00:04.00] d\n[00:05.00] ", LyricsUtils.cleanLrc("[00:01.20] a\n[00:02.5] b\n[00:03.00] c\n[00:04.00] d\n[00:05.00]\nnot a line"))
        assertNull(LyricsUtils.cleanLrc("[00:05.00] a\n[00:02.00] b\n[00:03.00] c\n[00:04.00] d"))
        assertNull(LyricsUtils.cleanLrc("[00:01.00] a\n[00:02.00] b"))
        // CR-only and CRLF bodies split into rows too
        val four = "[00:01.00] a\n[00:02.00] b\n[00:03.00] c\n[00:04.00] d"
        assertEquals(four, LyricsUtils.cleanLrc(four.replace("\n", "\r")))
        assertEquals(four, LyricsUtils.cleanLrc(four.replace("\n", "\r\n")))
    }
}
