package com.jtech.zemer.statuses

import com.jtech.zemer.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** JVM coverage of the saved-status record's JSON round-trip (the DataStore persistence format). */
class StatusDownloadTest {

    private fun sample(id: String, kind: String) = StatusDownload(
        id = id, kind = kind, creatorId = "c1", creatorName = "Shira Choir", creatorAvatar = "c1/a.jpg",
        postedAt = "2026-08-01T21:14:32+00:00", caption = "hi", textBody = if (kind == "text") "Shabbat" else null,
        mediaUri = "content://media/external/images/media/42", savedAt = 1_700_000_000_000L,
    )

    @Test
    fun `save is offered only for the kinds the gallery can hold`() {
        assertEquals(setOf("video", "image", "text"), SAVEABLE_STATUS_KINDS)
        assertTrue("audio" !in SAVEABLE_STATUS_KINDS) // v41 crash: Save on an audio status threw
    }

    @Test
    fun `a save without the storage permission says so and is not reported`() {
        val denied = MissingStoragePermission()
        assertEquals(R.string.storage_permission_required, statusSaveMessage(Result.failure<Unit>(denied)))
        assertFalse(isStatusSaveBug(denied)) // v41 on Android 9 reported a raw FileNotFoundException
    }

    @Test
    fun `other save results keep their message, and only real failures are reported`() {
        assertEquals(R.string.status_saved_toast, statusSaveMessage(Result.success(Unit)))
        assertEquals(R.string.status_save_failed, statusSaveMessage(Result.failure<Unit>(MissingStatusMedia())))
        assertEquals(R.string.status_save_failed, statusSaveMessage(Result.failure<Unit>(IOException())))
        assertFalse(isStatusSaveBug(MissingStatusMedia()))
        assertTrue(isStatusSaveBug(IOException()))
    }

    @Test
    fun `encode then decode round-trips every field`() {
        val items = listOf(sample("a", "video"), sample("b", "text"), sample("c", "image"))
        val decoded = StatusDownload.decodeList(StatusDownload.encodeList(items))
        assertEquals(items, decoded)
    }

    @Test
    fun `null caption and textBody survive the round-trip as null`() {
        val d = sample("a", "image").copy(caption = null, textBody = null)
        val decoded = StatusDownload.decodeList(StatusDownload.encodeList(listOf(d))).single()
        assertNull(decoded.caption)
        assertNull(decoded.textBody)
        assertEquals(d, decoded)
    }

    @Test
    fun `malformed or empty blob decodes to an empty list, never throws`() {
        assertTrue(StatusDownload.decodeList(null).isEmpty())
        assertTrue(StatusDownload.decodeList("").isEmpty())
        assertTrue(StatusDownload.decodeList("not json").isEmpty())
        assertTrue(StatusDownload.decodeList("{\"not\":\"an array\"}").isEmpty())
    }
}
