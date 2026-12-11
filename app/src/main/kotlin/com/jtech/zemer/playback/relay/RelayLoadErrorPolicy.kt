package com.jtech.zemer.playback.relay

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * media3 retries an HTTP error every few seconds (at most 5 s apart), and for the item preloading after the
 * current one it never gives up: its error surfaces only once that item starts. A relay 4xx is final
 * ([RelayStream.isFinalStatus]), so it fails the load at once; the item's error then skips it when it is
 * reached. Every other error, and every non-relay host, keeps the default policy.
 */
object RelayLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val e = loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException
        return if (e != null && RelayStream.isFinalStatus(e.dataSpec.uri.toString(), e.responseCode)) C.TIME_UNSET
        else super.getRetryDelayMsFor(loadErrorInfo)
    }
}
