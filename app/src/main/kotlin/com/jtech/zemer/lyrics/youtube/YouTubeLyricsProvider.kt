package com.jtech.zemer.lyrics.youtube

import com.jtech.zemer.constants.EnableYouTubeLyricsKey
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.WatchEndpoint
import com.jtech.zemer.lyrics.LyricsUnavailableException
import com.jtech.zemer.lyrics.LyricsProvider

object YouTubeLyricsProvider : LyricsProvider {
    override val name = "YouTube Music"

    override val enabledKey = EnableYouTubeLyricsKey
    /** YouTube's transcript/tab is not identity-gated: served only when no trusted provider answered. */
    override val lowTrust = true

    override suspend fun getLyrics(
        id: String,
        title: String,
        artist: String,
        duration: Int,
        album: String?,
    ): Result<String> =
        runCatching {
            // Without the login, like YouTube.lyrics: an expired one is answered 401.
            val nextResult = YouTube.next(WatchEndpoint(videoId = id), setLogin = false)
                .getOrElse { throw if (it is YouTube.NoQueueException) LyricsUnavailableException else it }
            YouTube
                .lyrics(
                    endpoint = nextResult.lyricsEndpoint
                        ?: throw LyricsUnavailableException,
                ).getOrThrow() ?: throw LyricsUnavailableException
        }
}
