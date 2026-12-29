package com.jtech.zemer.sig

import com.jtech.zemer.net.ZemerRefusal
import com.jtech.zemer.search.isZemerServerUnreachable
import com.jtech.zemer.sync.ContentServerException
import io.ktor.client.plugins.HttpRequestTimeoutException
import java.net.SocketTimeoutException

/**
 * When a failed [InstallRegistration] may be tried again in the same run: only when no HTTP answer came, spaced by
 * [SPACING_MS] and hourly after that, at most [MAX_FAILURES] in all. A timed-out attempt may have been answered at the
 * server, which then issued a key nobody uses, so those stop at [MAX_TIMEOUTS].
 */
internal class RegistrationRetry {
    private var failures = 0
    private var timeouts = 0

    @Volatile
    private var dueAt: Long? = null

    val pending: Boolean get() = dueAt != null

    @Synchronized
    fun failed(error: Exception, now: Long) {
        failures++
        if (error is HttpRequestTimeoutException || error is SocketTimeoutException) timeouts++
        // both of these are IOExceptions that carry the server's answer
        val unanswered = error.isZemerServerUnreachable() && error !is ContentServerException && error !is ZemerRefusal.ClockSkew
        dueAt = if (unanswered && failures < MAX_FAILURES && timeouts < MAX_TIMEOUTS) {
            now + SPACING_MS.getOrElse(failures - 1) { HOUR_MS }
        } else {
            null
        }
    }

    /** True once per due attempt: the caller makes it. */
    @Synchronized
    fun take(now: Long): Boolean {
        val due = dueAt?.let { now >= it } ?: false
        if (due) dueAt = null
        return due
    }

    private companion object {
        const val HOUR_MS = 60L * 60 * 1000
        const val MAX_FAILURES = 6
        const val MAX_TIMEOUTS = 3
        val SPACING_MS = listOf(30_000L, 2 * 60_000L, 10 * 60_000L)
    }
}
