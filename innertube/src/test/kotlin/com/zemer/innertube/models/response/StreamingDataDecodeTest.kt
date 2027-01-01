package com.zemer.innertube.models.response

import com.metrolist.innertube.models.response.PlayerResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A player answer without `adaptiveFormats` decodes as one with no formats instead of failing the whole response. */
class StreamingDataDecodeTest {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private fun decode(streamingData: String) = json.decodeFromString<PlayerResponse>(
        """{"responseContext":{},"playabilityStatus":{"status":"OK"},"streamingData":$streamingData}""",
    )

    @Test
    fun `missing adaptive formats decode as empty and keep the rest of the answer`() {
        val response = decode("""{"expiresInSeconds":"21540","formats":[{"itag":18,"mimeType":"video/mp4","quality":"medium"}]}""")
        assertEquals("OK", response.playabilityStatus.status)
        assertTrue(response.streamingData!!.adaptiveFormats.isEmpty())
        assertEquals(18, response.streamingData!!.formats!!.single().itag)
    }

    @Test
    fun `present adaptive formats still decode`() {
        val response = decode("""{"expiresInSeconds":"21540","adaptiveFormats":[{"itag":251,"mimeType":"audio/webm","quality":"tiny"}]}""")
        assertEquals(251, response.streamingData!!.adaptiveFormats.single().itag)
    }
}
