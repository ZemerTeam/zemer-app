package com.jtech.zemer.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** A read that starts on cached bytes and runs past them, against real media3 caches. */
class StreamCacheTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "stream-cache-test")
    private val media = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val url = Uri.parse("https://example.invalid/stream?clen=300000")
    private lateinit var downloads: SimpleCache
    private lateinit var player: SimpleCache
    private val resolvedAt = mutableListOf<Long>()

    @Before
    fun setUp() {
        dir.deleteRecursively()
        val database = StandaloneDatabaseProvider(context)
        downloads = SimpleCache(File(dir, "download"), NoOpCacheEvictor(), database)
        player = SimpleCache(File(dir, "player"), NoOpCacheEvictor(), database)
    }

    @After
    fun tearDown() {
        downloads.release()
        player.release()
        dir.deleteRecursively()
    }

    private val resolver = ResolvingDataSource.Resolver { spec ->
        resolvedAt += spec.position
        spec.withUri(url)
    }

    /** The stream itself; like the real network it can open the URL only, never a cache key. */
    private val network = DataSource.Factory {
        ByteArrayDataSource { uri ->
            check(uri == url) { "opened $uri" }
            media
        }
    }

    private fun source(network: DataSource.Factory = this.network) = streamCacheFactory(downloads, player, network, resolver)

    private fun cache(key: String, position: Long, length: Long) =
        CacheWriter(source().createDataSource(), spec(key).buildUpon().setUri(url).setPosition(position).setLength(length).build(), null, null).cache()

    private fun spec(key: String) = DataSpec.Builder().setUri(key).setKey(key).build()

    private fun readAll(key: String, network: DataSource.Factory = this.network): ByteArray {
        val source = source(network).createDataSource()
        return try {
            source.open(spec(key))
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            while (true) {
                val read = source.read(buffer, 0, buffer.size)
                if (read < 0) break
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        } finally {
            source.close()
        }
    }

    @Test
    fun everyKeyCarriesOnFromTheStreamWhereItsCachedBytesEnd() {
        listOf("abcdefghijk", "video:abcdefghijk", "video:abcdefghijk:q137", "videoaudio:abcdefghijk").forEach { key ->
            resolvedAt.clear()
            cache(key, 0, 100_000)
            assertArrayEquals(key, media, readAll(key))
            assertEquals(key, listOf(100_000L), resolvedAt)
        }
    }

    @Test
    fun aGapBetweenCachedPartsIsFilledAndTheWholeItemThenPlaysWithoutTheStream() {
        cache("video:gap", 0, 100_000)
        // To the end, as a stream is read once its first part is in: that records the item's length.
        cache("video:gap", 200_000, C.LENGTH_UNSET.toLong())
        assertArrayEquals(media, readAll("video:gap"))
        assertEquals(listOf(100_000L), resolvedAt)

        resolvedAt.clear()
        val offline = DataSource.Factory { ByteArrayDataSource { error("fully cached: no stream needed") } }
        assertArrayEquals(media, readAll("video:gap", offline))
        assertEquals(emptyList<Long>(), resolvedAt)
    }

    /** Say 480p cached on Wi-Fi and 360p picked on mobile data: the two must never be joined into one file. */
    @Test
    fun aStreamInAnotherFormatDoesNotFollowTheCachedBytes() {
        val key = "video:format"
        cache(key, 0, 100_000)
        cache(key, 200_000, C.LENGTH_UNSET.toLong())
        val other = ByteArray(150_000) { 7 }
        val otherUrl = Uri.parse("https://example.invalid/stream?clen=150000")
        val otherSource = streamCacheFactory(
            downloads, player, { ByteArrayDataSource { other } }, { it.withUri(otherUrl) },
        ).createDataSource()
        val spec = spec(key).buildUpon().setPosition(100_000).build()

        val error = assertThrows(ParserException::class.java) { otherSource.open(spec) }
        otherSource.close()
        assertTrue("fetched afresh, not retried in place", PlaybackErrors.isCorruptMedia(error))
        assertEquals("nothing of the old format is left", 0, player.getCachedSpans(key).size)

        assertEquals(50_000L, otherSource.open(spec))
        otherSource.close()
    }

    @Test
    fun aCachedPartWhoseFileIsGoneIsReadFromTheStream() {
        cache("video:lost", 0, 100_000)
        player.getCachedSpans("video:lost").forEach { it.file!!.delete() }
        val source = source().createDataSource()
        // The first open finds the file gone; the retry the player makes on the same source must not fail again.
        runCatching { source.open(spec("video:lost")) }
        runCatching { source.close() }
        assertEquals(media.size.toLong(), source.open(spec("video:lost")))
        assertEquals(media[0].toInt(), ByteArray(1).also { source.read(it, 0, 1) }[0].toInt())
        source.close()
    }

    /** What the crash reports showed: without the resolver a video key reaches the HTTP source, which rejects it. */
    @Test
    fun aVideoKeyItselfCannotBeOpenedAsAUrl() {
        val http = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(OkHttpClient()))
        val error = assertThrows(HttpDataSource.HttpDataSourceException::class.java) {
            http.createDataSource().open(spec("video:abcdefghijk"))
        }
        assertEquals("Malformed URL", error.message)
    }
}
