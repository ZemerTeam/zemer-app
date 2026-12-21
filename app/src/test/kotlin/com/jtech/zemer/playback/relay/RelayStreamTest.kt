package com.jtech.zemer.playback.relay

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The relay URL contract (handoff-docs/zemer-app-filtered-playback-relay-request.md):
 *  - [RelayStream.streamUrl] / [RelayStream.playbackUrl] for a plain id -> the audio stream,
 *  - [RelayStream.playbackUrl] for a `video:` rendition key -> the 360p muxed video stream (`&kind=video`),
 *  - [RelayStream.downloadUrl] -> the dedicated full-file `/download` endpoint,
 *  - a `video:` key reduces to its base id for the audio-only [streamUrl].
 */
class RelayStreamTest {

    @Test
    fun `stream url is base plus videoId (audio)`() {
        assertEquals("https://stream.zemer.io/stream?v=sgvKThxpuSQ", RelayStream.streamUrl("sgvKThxpuSQ"))
    }

    @Test
    fun `playback url for a plain id is the audio stream`() {
        assertEquals("https://stream.zemer.io/stream?v=sgvKThxpuSQ", RelayStream.playbackUrl("sgvKThxpuSQ"))
    }

    @Test
    fun `playback url for a video rendition key is the 360p video stream`() {
        assertEquals(
            "https://stream.zemer.io/stream?v=sgvKThxpuSQ&kind=video",
            RelayStream.playbackUrl("video:sgvKThxpuSQ"),
        )
    }

    @Test
    fun `download url hits the dedicated download endpoint`() {
        assertEquals("https://stream.zemer.io/download?v=sgvKThxpuSQ", RelayStream.downloadUrl("sgvKThxpuSQ"))
        // A video: key reduces to its base id for a download too.
        assertEquals("https://stream.zemer.io/download?v=sgvKThxpuSQ", RelayStream.downloadUrl("video:sgvKThxpuSQ"))
    }

    @Test
    fun `streamUrl degrades a video-mode rendition key to its base id as audio`() {
        assertEquals("sgvKThxpuSQ", RelayStream.videoId("video:sgvKThxpuSQ"))
        assertEquals("https://stream.zemer.io/stream?v=sgvKThxpuSQ", RelayStream.streamUrl("video:sgvKThxpuSQ"))
    }

    @Test
    fun `a plain id passes through unchanged`() {
        assertEquals("sgvKThxpuSQ", RelayStream.videoId("sgvKThxpuSQ"))
    }

    @Test
    fun `health url`() {
        assertEquals("https://stream.zemer.io/health", RelayStream.healthUrl())
    }

    @Test
    fun `only relay urls take the relay retry rule`() {
        assertEquals(true, RelayStream.isRelayUrl(RelayStream.playbackUrl("video:_WsVkUbeDxQ")))
        assertEquals(true, RelayStream.isRelayUrl(RelayStream.downloadUrl("_WsVkUbeDxQ")))
        // DIRECT (googlevideo) keeps media3's default retries.
        assertEquals(false, RelayStream.isRelayUrl("https://rr1---sn-x.googlevideo.com/videoplayback?id=1"))
    }

    @Test
    fun `a relay 4xx is final`() {
        // v41 re-requested a 404 UNPLAYABLE stream every 5 s for an hour.
        assertEquals(null, RelayStream.retryDelayMs(404, null, 1))
        assertEquals(null, RelayStream.retryDelayMs(429, "5", 1))
    }

    @Test
    fun `any other failure is retried four times with growing waits, then fails`() {
        // Every 5 s without end was the default for the item preloading next.
        for (code in listOf(503, null)) {
            assertEquals(listOf(1000L, 2000L, 4000L, 8000L, null), (1..5).map { RelayStream.retryDelayMs(code, null, it) })
        }
    }

    @Test
    fun `a Retry-After is waited out, within the same tries and at most 30 s`() {
        assertEquals(5000L, RelayStream.retryDelayMs(503, "5", 1))
        assertEquals(8000L, RelayStream.retryDelayMs(503, " 5 ", 4))
        assertEquals(30_000L, RelayStream.retryDelayMs(503, "3600", 1))
        assertEquals(null, RelayStream.retryDelayMs(503, "5", 5))
        // An HTTP-date or junk value falls back to the backoff.
        assertEquals(2000L, RelayStream.retryDelayMs(503, "Wed, 21 Oct 2026 07:28:00 GMT", 2))
        assertEquals(1000L, RelayStream.retryDelayMs(503, "-7", 1))
    }
}
