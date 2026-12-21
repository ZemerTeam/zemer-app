package com.jtech.zemer.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class StringUtilsTest {
    @Test
    fun `bidiIsolate wraps text in first-strong isolates`() {
        assertEquals("⁨עמיחי⁩", bidiIsolate("עמיחי"))
    }

    @Test
    fun `bidiIsolate leaves empty text empty so joinByBullet still drops it`() {
        assertEquals("1 time", joinByBullet(listOf(bidiIsolate(""), "1 time"), isolateParts = false))
    }

    @Test
    fun `joinByBullet isolates the parts only when asked, so a left-to-right phone gets the plain text`() {
        val parts = listOf("Fried", null, "", "12 שירים")
        assertEquals("Fried • 12 שירים", joinByBullet(parts, isolateParts = false))
        assertEquals("\u2068Fried\u2069 • \u206812 שירים\u2069", joinByBullet(parts, isolateParts = true))
    }
}
