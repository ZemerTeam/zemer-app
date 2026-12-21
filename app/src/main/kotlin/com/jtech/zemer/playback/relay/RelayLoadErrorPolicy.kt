package com.jtech.zemer.playback.relay

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * media3 retries a failed load every few seconds (at most 5 s apart), and for the item preloading after the
 * current one it never gives up: its error surfaces only once that item starts. A relay load instead follows
 * [RelayStream.retryDelayMs]: a 4xx fails at once, anything else after a few growing waits; the item's error
 * then skips it when it is reached. Every non-relay host keeps the default policy.
 */
object RelayLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        // The item's own uri is not the relay's (the data source resolves it); the HTTP error carries the request.
        val e = generateSequence<Throwable>(loadErrorInfo.exception) { it.cause }
            .filterIsInstance<HttpDataSource.HttpDataSourceException>().firstOrNull()
        if (e == null || !RelayStream.isRelayUrl(e.dataSpec.uri.toString())) {
            return super.getRetryDelayMsFor(loadErrorInfo)
        }
        val response = e as? HttpDataSource.InvalidResponseCodeException
        val retryAfter = response?.headerFields?.entries?.firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }
            ?.value?.firstOrNull()
        return RelayStream.retryDelayMs(response?.responseCode, retryAfter, loadErrorInfo.errorCount) ?: C.TIME_UNSET
    }
}
