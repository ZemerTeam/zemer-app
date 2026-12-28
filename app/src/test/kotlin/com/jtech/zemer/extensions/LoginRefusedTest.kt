package com.jtech.zemer.extensions

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Only YouTube's 401 is an expired login; every other failure is still reported. */
class LoginRefusedTest {
    private fun failureFor(status: Int): Throwable = runBlocking {
        HttpClient(OkHttp) {
            expectSuccess = true
            engine {
                addInterceptor { chain ->
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(status).message("").body("".toResponseBody()).build()
                }
            }
        }.use { client -> runCatching { client.get("https://music.youtube.com/") }.exceptionOrNull()!! }
    }

    @Test
    fun `only a 401 is a refused login`() {
        assertTrue(failureFor(401).isLoginRefused)
        listOf(400, 403, 404, 429, 500).forEach { assertFalse("$it", failureFor(it).isLoginRefused) }
        assertFalse(IOException("no network").isLoginRefused)
    }
}
