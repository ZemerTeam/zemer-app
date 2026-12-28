package com.jtech.zemer.lyrics.youtube

import com.metrolist.innertube.InnerTube
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.WatchEndpoint
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** YouTube answers 401 to an expired login, so the lyrics tab, the same for everyone, is asked for without one. */
class YouTubeLyricsLoginTest {
    private val innerTube = YouTube::class.java.getDeclaredField("innerTube").apply { isAccessible = true }.get(null)
    private val clientField = InnerTube::class.java.getDeclaredField("httpClient").apply { isAccessible = true }
    private val realClient = clientField.get(innerTube)
    private val requests = mutableListOf<Pair<Request, String>>()

    @OptIn(ExperimentalSerializationApi::class)
    @Before
    fun signIn() {
        YouTube.cookie = "SAPISID=expired"
        YouTube.dataSyncId = "account"
        YouTube.useLoginForBrowse = true
        clientField.set(innerTube, HttpClient(OkHttp) {
            engine {
                addInterceptor { chain ->
                    val request = chain.request()
                    val sent = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                    requests += request to sent
                    val answer = when {
                        request.url.encodedPath.endsWith("browse") -> LYRICS
                        "autoplay" in sent -> next(contents = "")
                        else -> next(contents = AUTOMIX)
                    }
                    Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .header("Content-Type", "application/json")
                        .body(answer.toResponseBody("application/json".toMediaType())).build()
                }
            }
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true })
            }
            defaultRequest { url("https://music.youtube.com/youtubei/v1/") }
        })
    }

    @After
    fun restore() {
        clientField.set(innerTube, realClient)
        YouTube.cookie = null
        YouTube.dataSyncId = null
        YouTube.useLoginForBrowse = false
    }

    @Test
    fun `the lyrics tab is asked for without the login`() = runBlocking {
        assertEquals("la la la", YouTubeLyricsProvider.getLyrics("video", "", "", 0, null).getOrThrow())

        assertEquals(listOf("next", "next", "browse"), requests.map { it.first.url.pathSegments.last() })
        requests.forEach { (request, body) ->
            assertNull(request.header("cookie"))
            assertNull(request.header("Authorization"))
            assertTrue("account" !in body)
        }
    }

    @Test
    fun `a queue still sends the login`() = runBlocking {
        YouTube.next(WatchEndpoint(videoId = "video")).getOrThrow()

        assertEquals(2, requests.size)
        requests.forEach { (request, body) ->
            assertEquals("SAPISID=expired", request.header("cookie"))
            assertNotNull(request.header("Authorization"))
            assertTrue("account" in body)
        }
    }

    private companion object {
        const val AUTOMIX = """{"automixPreviewVideoRenderer":{"content":{"automixPlaylistVideoRenderer":
            {"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"autoplay"}}}}}}"""

        const val LYRICS = """{"responseContext":{},"contents":{"sectionListRenderer":{"contents":[
            {"musicDescriptionShelfRenderer":{"description":{"runs":[{"text":"la la la"}]}}}]}}}"""

        fun next(contents: String) = """{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":
            {"watchNextTabbedResultsRenderer":{"tabs":[
            {"tabRenderer":{"content":{"musicQueueRenderer":{"content":{"playlistPanelRenderer":{"contents":[$contents]}}}}}},
            {"tabRenderer":{"endpoint":{"browseEndpoint":{"browseId":"MPLYt"}}}}]}}}}}"""
    }
}
