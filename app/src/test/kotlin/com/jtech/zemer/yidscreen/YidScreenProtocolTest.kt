package com.jtech.zemer.yidscreen

import com.jtech.zemer.yidscreen.YidScreenProtocol.allowed
import com.jtech.zemer.yidscreen.YidScreenProtocol.batch
import com.jtech.zemer.yidscreen.YidScreenProtocol.classify
import com.jtech.zemer.yidscreen.YidScreenProtocol.clean
import com.jtech.zemer.yidscreen.YidScreenProtocol.json
import com.jtech.zemer.yidscreen.YidScreenProtocol.needsSending
import com.jtech.zemer.yidscreen.YidScreenProtocol.retryDelayMs
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YidScreenProtocolTest {
    private fun obj(text: String) = json.parseToJsonElement(text) as JsonObject

    @Test
    fun `only the hub's own revoked answer ends the pairing`() {
        assertEquals(HubAnswer.Revoked, classify(401, null, """{"error":"revoked"}"""))
        // A login page in front of the home, a proxy error, or another 401 must keep it.
        listOf(
            401 to "<html>Sign in</html>",
            401 to """{"error":"unauthorized"}""",
            403 to """{"error":"revoked"}""",
            404 to "",
            502 to "<html>Bad gateway</html>",
            302 to "",
        ).forEach { (status, body) -> assertTrue("$status $body", classify(status, null, body) is HubAnswer.Failed) }
    }

    @Test
    fun `a web page with status 200 is not a hub answer`() {
        assertTrue(classify(200, null, "<html>Welcome</html>") is HubAnswer.Failed)
        assertTrue(classify(200, null, "[]") is HubAnswer.Failed)
        assertTrue(classify(200, null, """{"ok":true}""") is HubAnswer.Ok)
    }

    @Test
    fun `Retry-After counts only for 429 and 503, in seconds`() {
        assertEquals(90L, (classify(429, "90", "") as HubAnswer.Failed).retryAfterSeconds)
        assertEquals(90L, (classify(503, " 90 ", "") as HubAnswer.Failed).retryAfterSeconds)
        assertNull((classify(500, "90", "") as HubAnswer.Failed).retryAfterSeconds)
        assertNull((classify(503, "Wed, 23 Dec 2026 10:00:00 GMT", "") as HubAnswer.Failed).retryAfterSeconds)
    }

    @Test
    fun `commands are read, and one this version cannot read is skipped`() {
        val batch = batch(
            obj(
                """{"epoch":"e1","new":1,"commands":[{"id":"a","type":"next","later":{"x":1}},{"type":"no id"},7,
                {"id":"b","type":"volume","value":40},{"id":"c","type":"like","value":true},
                {"id":"d","type":"jump","n":5,"track":"Song"}]}""",
            ),
        )!!
        assertEquals("e1", batch.epoch)
        assertEquals(listOf("a", "b", "c", "d"), batch.commands.map { it.id })
        assertEquals(40, batch.commands[1].value?.intOrNull)
        assertEquals(true, batch.commands[2].value?.booleanOrNull)
        assertEquals(5, batch.commands[3].n)
        assertTrue("covers are on unless the home says otherwise", batch.covers)
        assertNull(batch.sleepSeconds)
    }

    @Test
    fun `covers off, rest, and an answer without an epoch`() {
        assertFalse(batch(obj("""{"epoch":"e","covers":false}"""))!!.covers)
        assertEquals(3600L, batch(obj("""{"epoch":"e","sleepSeconds":3600}"""))!!.sleepSeconds)
        assertEquals("a home can't silence the phone for days", 3600L, batch(obj("""{"epoch":"e","sleepSeconds":999999}"""))!!.sleepSeconds)
        assertNull(batch(obj("""{"epoch":"e","sleepSeconds":0}"""))!!.sleepSeconds)
        assertNull(batch(obj("""{"ok":true}""")))
    }

    @Test
    fun `the state is sent in the agreed shape`() {
        val sent = obj(json.encodeToString(YidScreenState.serializer(), state()))
        assertEquals(
            setOf("playing", "track", "positionMs", "speed", "volume", "shuffle", "repeat", "can", "queue", "castTo", "lastCommand"),
            sent.keys,
        )
        assertEquals(setOf("id", "title", "artist", "album", "kind", "durationMs", "liked"), sent.getValue("track").jsonObject.keys)
        assertEquals("""{"index":0,"total":1,"items":[{"n":0,"title":"Song","artist":"Artist"}]}""", sent["queue"].toString())
        assertEquals("null", sent["castTo"].toString())
    }

    @Test
    fun `a station offers play and pause only, show only offers nothing`() {
        assertEquals(listOf("play", "pause"), allowed(true, true, station = true, hasNext = true, seekable = true, volumeKnown = true, likeable = true))
        assertEquals(emptyList<String>(), allowed(false, true, station = false, hasNext = true, seekable = true, volumeKnown = true, likeable = true))
        assertEquals(emptyList<String>(), allowed(true, false, station = false, hasNext = true, seekable = true, volumeKnown = true, likeable = true))
        assertEquals(
            listOf("play", "pause", "next", "previous", "seek", "volume", "like", "shuffle", "repeat", "jump"),
            allowed(true, true, station = false, hasNext = true, seekable = true, volumeKnown = true, likeable = true),
        )
        assertEquals(
            listOf("play", "pause", "previous", "shuffle", "repeat", "jump"),
            allowed(true, true, station = false, hasNext = false, seekable = false, volumeKnown = false, likeable = false),
        )
    }

    @Test
    fun `ordinary progress is not news, a seek or a stall is`() {
        val sent = state(positionMs = 10_000)
        assertFalse(needsSending(sent, 0, state(positionMs = 40_000), 30_000))
        assertFalse(needsSending(sent.copy(speed = 2f), 0, state(positionMs = 70_000).copy(speed = 2f), 30_000))
        assertTrue("seek", needsSending(sent, 0, state(positionMs = 90_000), 30_000))
        assertTrue("stall", needsSending(sent, 0, state(positionMs = 12_000), 30_000))
        assertFalse("paused", needsSending(sent.copy(playing = false), 0, sent.copy(playing = false), 600_000))
        assertTrue("paused now", needsSending(sent, 0, state(positionMs = 10_000).copy(playing = false), 0))
        assertTrue("a refused press is still confirmed", needsSending(sent, 0, sent.copy(lastCommand = "c1"), 0))
        assertTrue("first", needsSending(null, 0, sent, 0))
    }

    @Test
    fun `text loses control and direction characters and is cut to 200`() {
        assertEquals("שיר (Live)", clean("\u202Eשיר\u0007 \u2068(Live)\u2069\u200F"))
        assertEquals(200, clean("א".repeat(500)).length)
        // the hub cleans what it stores the same way, so a jump's title comes back unchanged
        val title = clean("\u202B" + "x".repeat(300))
        assertEquals(title, clean(title))
    }

    @Test
    fun `retries back off to a minute and never beat Retry-After`() {
        assertEquals(1_600L, retryDelayMs(0, null, 0.0))
        assertEquals(2_400L, retryDelayMs(0, null, 1.0))
        assertEquals(60_000L, retryDelayMs(50, null, 0.5))
        assertEquals(120_000L, retryDelayMs(0, 120, 0.5))
        assertEquals("a bad header can't stop the phone for days", 3_600_000L, retryDelayMs(0, Long.MAX_VALUE, 0.5))
    }

    private fun state(positionMs: Long = 0) = YidScreenState(
        playing = true,
        track = YidScreenTrack("t_1", "Song", "Artist", "Album", "song", 200_000, false),
        positionMs = positionMs,
        speed = 1f,
        volume = 60,
        shuffle = false,
        repeat = "off",
        can = listOf("play"),
        queue = YidScreenQueue(0, 1, listOf(YidScreenQueueItem(0, "Song", "Artist"))),
        castTo = null,
    )
}
