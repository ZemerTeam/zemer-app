package com.jtech.zemer.net

import com.jtech.zemer.offline.zemerCoverUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class AppLanguageTest {
    @After
    fun reset() {
        AppLanguage.chosen = null
    }

    @Test
    fun `only Hebrew is named to the servers, under either of its codes`() {
        AppLanguage.chosen = Locale.forLanguageTag("he")
        assertEquals("he", AppLanguage.serverTag())
        AppLanguage.chosen = Locale("iw", "IL")
        assertEquals("he", AppLanguage.serverTag())
        listOf("en", "fr", "yi").forEach {
            AppLanguage.chosen = Locale.forLanguageTag(it)
            assertNull(it, AppLanguage.serverTag())
        }
    }

    @Test
    fun `the offline cover link asks for the cover in Hebrew only for a Hebrew app`() {
        assertEquals("https://search.zemer.io/zemer-playlists/cover?id=auto-mix&lang=he", zemerCoverUrl("auto-mix", "he"))
        assertEquals("https://search.zemer.io/zemer-playlists/cover?id=auto-mix", zemerCoverUrl("auto-mix", null))
    }
}
