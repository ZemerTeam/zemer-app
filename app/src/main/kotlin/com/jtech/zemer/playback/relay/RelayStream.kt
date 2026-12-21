package com.jtech.zemer.playback.relay

import com.jtech.zemer.playback.VideoRendition

/** Pure builder for the Zemer relay URLs (see the handoff doc for the contract). */
object RelayStream {
    const val BASE = "https://stream.zemer.io"

    // Sent on RELAY media requests from DEBUG builds only: the relay serves the bytes but does NOT count
    // the request into its /health adoption gauge, so debug streaming never inflates the relay numbers.
    const val DEBUG_HEADER = "x-zemer-debug"

    /** Audio stream for [rawMediaId] (a `video:` key reduces to its base id). */
    fun streamUrl(rawMediaId: String): String = "$BASE/stream?v=${videoId(rawMediaId)}"

    /** Ranged playback: audio for a plain id, 360p muxed mp4 (`&kind=video`) for a `video:` rendition key. */
    fun playbackUrl(rawMediaId: String): String {
        val id = videoId(rawMediaId)
        return if (VideoRendition.isVideoKey(rawMediaId)) "$BASE/stream?v=$id&kind=video" else "$BASE/stream?v=$id"
    }

    /** Full-file download endpoint (server-side chunked failover, one clean response) for a plain one-shot GET. */
    fun downloadUrl(rawMediaId: String): String = "$BASE/download?v=${videoId(rawMediaId)}"

    fun healthUrl(): String = "$BASE/health"

    fun isRelayUrl(url: String): Boolean = url.startsWith("$BASE/")

    /** Retries of a failing relay load before it gives up (its item is then skipped). */
    const val MAX_RETRIES = 4

    private const val MAX_RETRY_AFTER_S = 30L

    /**
     * The wait before retrying a failed relay load, or null to fail it now. A 4xx (404 unplayable, 429 cap) is the
     * relay's answer for that track, so it is never retried; any other failure is retried [MAX_RETRIES] times, 1, 2, 4
     * and 8 s apart, never sooner than the response's Retry-After seconds (at most 30). [code] is null for a failure
     * with no HTTP answer (a timeout, a dropped connection).
     */
    fun retryDelayMs(code: Int?, retryAfter: String?, errorCount: Int): Long? {
        if ((code != null && code in 400..499) || errorCount > MAX_RETRIES) return null
        val backoffMs = 1000L shl (errorCount - 1).coerceIn(0, MAX_RETRIES - 1)
        val retryAfterMs = (retryAfter?.trim()?.toLongOrNull() ?: 0L).coerceIn(0L, MAX_RETRY_AFTER_S) * 1000
        return maxOf(backoffMs, retryAfterMs)
    }

    /** The bare videoId, stripping a `video:` rendition prefix if present. */
    fun videoId(rawMediaId: String): String =
        if (VideoRendition.isVideoKey(rawMediaId)) VideoRendition.renditionId(rawMediaId) else rawMediaId
}
