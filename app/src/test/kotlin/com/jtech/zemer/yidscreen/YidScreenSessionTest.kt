package com.jtech.zemer.yidscreen

import com.jtech.zemer.yidscreen.YidScreenProtocol.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.InputStream
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The whole conversation over real HTTP, against a small stand-in for the home's server. */
class YidScreenSessionTest {
    private class Seen(val method: String, val path: String, val headers: Map<String, String>, val body: String) {
        val json get() = YidScreenProtocol.json.parseToJsonElement(body) as JsonObject
    }

    private class FakePlayer : YidScreenPlayer {
        override val changes = MutableStateFlow(0)
        val ran = CopyOnWriteArrayList<String>()
        var trackId = "t_1"
        var can = listOf("play", "pause", "next")
        var playing = true

        override fun state(allowControl: Boolean) = YidScreenState.NOTHING.copy(
            playing = playing,
            track = YidScreenTrack(trackId, "Song", "Artist", "", "song", 200_000, false),
            can = if (allowControl) can else emptyList(),
        )

        override fun run(command: YidScreenCommand) {
            ran += command.type
        }

        var coverDelayMs = 0L

        override suspend fun cover(): ByteArray {
            delay(coverDelayMs)
            return byteArrayOf(1, 2, 3)
        }
    }

    private lateinit var server: ServerSocket
    private val seen = CopyOnWriteArrayList<Seen>()
    private val player = FakePlayer()
    private val statuses = CopyOnWriteArrayList<YidScreenStatus>()

    /** Answers for held requests, in order; without one a held request waits as a real hub's does. */
    private val held = LinkedBlockingQueue<Pair<Int, String>>()
    @Volatile private var first = 200 to """{"epoch":"e1","commands":[]}"""
    @Volatile private var clockMs: () -> Long = { System.nanoTime() / 1_000_000 }

    private fun pairing() = YidScreenPairing("http://127.0.0.1:${server.localPort}", "ys_zemer_abc", "Home")

    @Before
    fun start() {
        server = ServerSocket(0)
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    runCatching {
                        // Connections are kept open, as a real hub's are: OkHttp only repeats a request on a reused one.
                        socket.use {
                            while (true) {
                                val request = read(it.getInputStream()) ?: return@use
                                seen += request
                                val (status, body) = answer(request)
                                if (status == DROPPED) return@use
                                val bytes = body.toByteArray()
                                it.getOutputStream().write(
                                    ("HTTP/1.1 $status X\r\nContent-Length: ${bytes.size}\r\n" +
                                        "Location: http://127.0.0.1:${server.localPort}/elsewhere\r\n\r\n").toByteArray() + bytes,
                                )
                                if ("sleepSeconds" in body) return@use
                            }
                        }
                    }
                }
            }
        }
    }

    @After
    fun stop() = server.close()

    private fun answer(request: Seen): Pair<Int, String> = when {
        request.path.endsWith("wait=0") -> first
        "commands" in request.path -> held.poll(30, TimeUnit.SECONDS) ?: (200 to """{"epoch":"e1"}""")
        else -> 200 to """{"ok":true}"""
    }

    private fun read(input: InputStream): Seen? {
        fun line(): String {
            val out = StringBuilder()
            while (true) {
                val c = input.read()
                if (c == -1 || c == '\n'.code) return out.toString().trimEnd('\r')
                out.append(c.toChar())
            }
        }
        val (method, path) = line().split(' ').takeIf { it.size == 3 } ?: return null
        val headers = generateSequence { line().ifEmpty { null } }
            .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val body = input.readNBytes(headers["content-length"]?.toInt() ?: 0).decodeToString()
        return Seen(method, path, headers, body)
    }

    private fun session(allowControl: Boolean = true) = YidScreenSession(
        YidScreenClient(), pairing(), player, allowControl, { clockMs() }, { statuses += it },
    )

    private fun states() = seen.filter { it.path.endsWith("/state") }
    private fun covers() = seen.filter { it.path.endsWith("/cover") }

    private suspend fun until(what: String, condition: () -> Boolean) = try {
        withTimeout(8_000) { while (!condition()) delay(20) }
    } catch (e: Exception) {
        throw AssertionError("never happened: $what", e)
    }

    private fun during(session: YidScreenSession, block: suspend CoroutineScope.() -> Unit) = runBlocking {
        val job = launch { session.run() }
        try {
            block()
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `it connects, reports the state with a cover, and a press comes back confirmed`() = during(session()) {
        until("state and cover") { states().isNotEmpty() && covers().isNotEmpty() }
        assertEquals(YidScreenStatus.CONNECTED, statuses.last())
        assertEquals("t_1", covers().single().json["track"]?.jsonPrimitive?.content)
        assertEquals("AQID", covers().single().json["data"]?.jsonPrimitive?.content)

        held += 200 to """{"epoch":"e1","commands":[{"id":"c1","type":"next"}]}"""
        until("confirmation") { states().last().json["lastCommand"]?.jsonPrimitive?.content == "c1" }
        assertEquals(listOf("next"), player.ran.toList())
        assertEquals("one cover per song", 1, covers().size)
    }

    @Test
    fun `it sends the key and none of Zemer's own headers`() = during(session()) {
        until("state") { states().isNotEmpty() }
        seen.forEach { request ->
            assertEquals("Bearer ys_zemer_abc", request.headers["authorization"])
            assertTrue(request.headers.keys.toString(), request.headers.keys.none { it.startsWith("x-") })
        }
    }

    @Test
    fun `show only refuses every press but still confirms it`() = during(session(allowControl = false)) {
        held += 200 to """{"epoch":"e1","commands":[{"id":"c1","type":"pause"}]}"""
        until("confirmation") { states().lastOrNull()?.json?.get("lastCommand")?.jsonPrimitive?.content == "c1" }
        assertTrue(player.ran.isEmpty())
        assertEquals(0, states().last().json.getValue("can").jsonArray.size)
    }

    @Test
    fun `a press the current song does not allow is refused`() = during(session()) {
        player.can = listOf("play", "pause")
        held += 200 to """{"epoch":"e1","commands":[{"id":"c1","type":"next"},{"id":"c2","type":"unheard of"},{"id":"c3","type":"pause"}]}"""
        until("the allowed press") { player.ran.isNotEmpty() }
        assertEquals(listOf("pause"), player.ran.toList())
    }

    @Test
    fun `an answer that waited out a sleeping phone starts nothing`() {
        var skipMs = 0L
        clockMs = { System.nanoTime() / 1_000_000 + skipMs }
        during(session()) {
            until("a held request") { seen.any { it.path.endsWith("wait=25") } }
            skipMs = 3_600_000
            held += 200 to """{"epoch":"e1","commands":[{"id":"c1","type":"play"}]}"""
            until("the next request") { seen.count { it.path.endsWith("wait=25") } >= 2 }
            assertTrue(player.ran.isEmpty())
            // The same old press again, then a new one.
            held += 200 to """{"epoch":"e1","commands":[{"id":"c1","type":"play"},{"id":"c2","type":"pause"}]}"""
            until("a fresh press") { player.ran.isNotEmpty() }
            assertEquals(listOf("pause"), player.ran.toList())
        }
    }

    @Test
    fun `presses the home repeats run once`() = during(session()) {
        val presses = """{"epoch":"e1","commands":[{"id":"c1","type":"next"},{"id":"c2","type":"pause"}]}"""
        held += 200 to presses
        held += 200 to presses
        held += 200 to """{"epoch":"e1","commands":[{"id":"c3","type":"play"}]}"""
        until("the last press") { "play" in player.ran }
        assertEquals(listOf("next", "pause", "play"), player.ran.toList())
    }

    @Test
    fun `a restarted home is told everything again`() = during(session()) {
        until("first report") { states().size == 1 && covers().size == 1 }
        held += 200 to """{"epoch":"e2","commands":[]}"""
        until("second report") { states().size == 2 && covers().size == 2 }
    }

    @Test
    fun `a held request cut off by a restart is noticed at once`() = during(session()) {
        until("a held request") { seen.any { it.path.endsWith("wait=25") } && states().size == 1 }
        first = 200 to """{"epoch":"e2"}"""
        held += DROPPED to ""
        // Asked again without holding, and never silently repeated by OkHttp.
        until("second report") { states().size == 2 }
        assertEquals(listOf("0", "25", "0"), seen.filter { "wait=" in it.path }.map { it.path.substringAfter("wait=") }.take(3))
    }

    @Test
    fun `nothing is resent while nothing changes, and a change is`() = during(session()) {
        player.playing = false
        until("first report") { states().size == 1 }
        repeat(5) { player.changes.value++; delay(300) }
        assertEquals(1, states().size)
        player.trackId = "t_2"
        player.changes.value++
        until("the new song") { states().size == 2 && covers().size == 2 }
    }

    @Test
    fun `covers off means none are sent`() {
        first = 200 to """{"epoch":"e1","covers":false}"""
        during(session()) {
            until("state") { states().isNotEmpty() }
            delay(300)
            assertTrue(covers().isEmpty())
            held += 200 to """{"epoch":"e1","covers":true}"""
            until("the cover once they are on, though nothing else changed") { covers().size == 1 }
        }
    }

    @Test
    fun `a cover still loading when the home goes to rest waits for it to wake`() {
        player.coverDelayMs = 1_500
        during(session()) {
            until("state") { states().isNotEmpty() }
            first = 200 to """{"epoch":"e1"}"""
            held += 200 to """{"epoch":"e1","sleepSeconds":3}"""
            until("rest") { statuses.lastOrNull() == YidScreenStatus.RESTING }
            delay(2_000)
            assertEquals(YidScreenStatus.RESTING, statuses.last())
            assertTrue(covers().isEmpty())
            until("the cover after the rest") { covers().size == 1 }
        }
    }

    @Test
    fun `on Shabbos it rests and says nothing`() {
        first = 200 to """{"epoch":"e1","commands":[],"sleepSeconds":3600}"""
        during(session()) {
            until("rest") { statuses.lastOrNull() == YidScreenStatus.RESTING }
            player.changes.value++
            delay(500)
            assertEquals(1, seen.size)
        }
    }

    @Test
    fun `it wakes from a rest without an error, though the home closed the idle connection`() {
        first = 200 to """{"epoch":"e1","sleepSeconds":1}"""
        during(session()) {
            until("rest") { statuses.lastOrNull() == YidScreenStatus.RESTING }
            first = 200 to """{"epoch":"e1"}"""
            until("connected") { statuses.last() == YidScreenStatus.CONNECTED }
            assertFalse(YidScreenStatus.UNREACHABLE in statuses)
        }
    }

    @Test
    fun `removed by the household ends the session`() = runBlocking {
        first = 401 to """{"error":"revoked"}"""
        withTimeout(8_000) { session().run() }
        assertFalse(YidScreenStatus.CONNECTED in statuses)
    }

    @Test
    fun `an error page keeps trying, and recovers`() {
        first = 502 to "<html>Bad gateway</html>"
        during(session()) {
            until("unreachable") { statuses.lastOrNull() == YidScreenStatus.UNREACHABLE }
            assertTrue(states().isEmpty())
            first = 200 to """{"epoch":"e1"}"""
            until("connected") { statuses.last() == YidScreenStatus.CONNECTED }
        }
    }

    @Test
    fun `a redirect is never followed`() {
        first = 302 to ""
        during(session()) {
            until("unreachable") { statuses.lastOrNull() == YidScreenStatus.UNREACHABLE }
            assertTrue(seen.none { it.path == "/elsewhere" })
        }
    }

    @Test
    fun `pairing sends the code and reads the key`() = runBlocking {
        val answer = YidScreenClient().pair("http://127.0.0.1:${server.localPort}", "48210937", "Kitchen phone")
        assertTrue(answer is HubAnswer.Ok)
        val request = seen.single()
        assertEquals("POST /zemer/v1/pair", "${request.method} ${request.path}")
        assertEquals("48210937", request.json["code"]?.jsonPrimitive?.content)
        assertEquals("zemer", request.json["app"]?.jsonPrimitive?.content)
        assertNull(request.headers["authorization"])
    }

    private companion object {
        /** In place of a status: the connection is closed with no answer. */
        const val DROPPED = 0
    }
}
