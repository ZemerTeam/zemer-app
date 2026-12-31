package com.jtech.zemer.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable

class MediaStoreHelperTest {
    @Test
    fun `a download saves when the primary volume is present`() {
        assertTrue(MediaStoreHelper.canSaveDownload(primaryVolumePresent = true, video = false, customPath = false))
        assertTrue(MediaStoreHelper.canSaveDownload(primaryVolumePresent = true, video = true, customPath = true))
    }

    @Test
    fun `without the primary volume only an audio download to a custom folder can save`() {
        assertFalse(MediaStoreHelper.canSaveDownload(primaryVolumePresent = false, video = false, customPath = false))
        assertFalse(MediaStoreHelper.canSaveDownload(primaryVolumePresent = false, video = true, customPath = false))
        // video always saves through MediaStore, a custom folder or not
        assertFalse(MediaStoreHelper.canSaveDownload(primaryVolumePresent = false, video = true, customPath = true))
        assertTrue(MediaStoreHelper.canSaveDownload(primaryVolumePresent = false, video = false, customPath = true))
    }

    @Test
    fun `a volume is attached when a query on it answers`() {
        var closed = false
        assertTrue(MediaStoreHelper.volumeAttached(sdk = 28) { Closeable { closed = true } })
        assertTrue(closed)
    }

    @Test
    fun `a volume is not attached when a query on it finds no volume`() {
        assertFalse(MediaStoreHelper.volumeAttached(sdk = 28) { null })
        assertFalse(
            MediaStoreHelper.volumeAttached(sdk = 29) {
                throw IllegalArgumentException("Volume external_primary not found")
            },
        )
    }

    @Test
    fun `any other query failure does not count as a missing volume`() {
        assertTrue(MediaStoreHelper.volumeAttached(sdk = 28) { throw SecurityException("Permission Denial") })
        assertTrue(MediaStoreHelper.volumeAttached(sdk = 29) { null })
    }

    @Test
    fun `only a MediaStore save before Android 10 needs the storage permission`() {
        assertTrue(MediaStoreHelper.needsStoragePermission(sdk = 28, video = false, customPath = false))
        assertTrue(MediaStoreHelper.needsStoragePermission(sdk = 28, video = true, customPath = true))
        assertFalse(MediaStoreHelper.needsStoragePermission(sdk = 28, video = false, customPath = true))
        assertFalse(MediaStoreHelper.needsStoragePermission(sdk = 29, video = false, customPath = false))
        assertFalse(MediaStoreHelper.needsStoragePermission(sdk = 36, video = true, customPath = false))
    }
}
