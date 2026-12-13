package com.zemer.innertube.models

import com.metrolist.innertube.models.MusicDescriptionShelfRenderer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Regression: YouTube can send the lyrics shelf with no description. When description was required,
 * decoding threw MissingFieldException and failed the whole lyrics browse response. A shelf without
 * one must decode, and reads as no lyrics.
 */
class MusicDescriptionShelfTest {
    // InnerTube's own config: an absent nullable field decodes as null.
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private fun decode(body: String) = json.decodeFromString<MusicDescriptionShelfRenderer>(body)

    @Test
    fun `shelf decodes when description is absent`() {
        assertNull(decode("""{ "footer": { "runs": [ { "text": "Source: LyricFind" } ] } }""").description)
    }

    @Test
    fun `shelf still reads the description when present`() {
        val shelf = decode(
            """{ "description": { "runs": [ { "text": "la la" } ] } }"""
        )
        assertEquals("la la", shelf.description?.runs?.firstOrNull()?.text)
    }
}
