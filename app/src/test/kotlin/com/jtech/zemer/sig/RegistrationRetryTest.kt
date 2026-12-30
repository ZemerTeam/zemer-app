package com.jtech.zemer.sig

import com.jtech.zemer.net.ZemerRefusal
import com.jtech.zemer.sync.ContentServerException
import io.ktor.client.plugins.HttpRequestTimeoutException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.nio.channels.UnresolvedAddressException
import java.security.cert.CertPathValidatorException

/** The pace agreed with the content server for registering again in the same run. */
class RegistrationRetryTest {
    private val minute = 60_000L

    @Test
    fun `no answer is tried again after 30 s, 2 min, 10 min, then hourly, six attempts in all`() {
        val retry = RegistrationRetry()
        var now = 0L
        for (wait in listOf(minute / 2, 2 * minute, 10 * minute, 60 * minute, 60 * minute)) {
            retry.failed(UnresolvedAddressException(), now)
            assertFalse("not before $wait", retry.take(now + wait - 1))
            now += wait
            assertTrue("due after $wait", retry.take(now))
            assertFalse("one attempt at a time", retry.take(now))
        }
        retry.failed(UnresolvedAddressException(), now)
        assertFalse("the sixth was the last", retry.pending)
    }

    @Test
    fun `three timed-out attempts are the last, since the server may have answered each`() {
        val retry = RegistrationRetry()
        val timeout = HttpRequestTimeoutException("https://content.zemer.io/install", 4_000)
        retry.failed(timeout, 0)
        retry.failed(ConnectException(), 0)
        retry.failed(timeout, 0)
        assertTrue(retry.pending)
        retry.failed(timeout, 0)
        assertFalse(retry.pending)
    }

    @Test
    fun `an answered or distrusted attempt waits for the next start`() {
        for (error in listOf(ContentServerException(429, "", false), ZemerRefusal.ClockSkew(), CertPathValidatorException())) {
            val retry = RegistrationRetry()
            retry.failed(error, 0)
            assertFalse(error.javaClass.simpleName, retry.pending)
        }
    }
}
