package com.jtech.zemer.sig

import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeSigCopyTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun apk(vararg libs: Pair<String, ByteArray>, method: Int = ZipEntry.STORED): File {
        val file = dir.newFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            libs.forEach { (name, bytes) ->
                zip.putNextEntry(
                    ZipEntry(name).also {
                        it.method = method
                        it.size = bytes.size.toLong()
                        it.crc = CRC32().apply { update(bytes) }.value
                    },
                )
                zip.write(bytes)
            }
        }
        return file
    }

    private val arm64 = ByteArray(20_000) { it.toByte() }
    private val arm32 = ByteArray(9_000) { (it * 3).toByte() }

    @Test
    fun `the library of the process's own ABI is copied, stored or compressed`() {
        for (method in listOf(ZipEntry.STORED, ZipEntry.DEFLATED)) {
            val apk = apk("lib/arm64-v8a/libzemersig.so" to arm64, "lib/armeabi-v7a/libzemersig.so" to arm32, method = method)
            val to = File(dir.root, "libzemersig.so")
            assertTrue(NativeSig.copyLibrary(apk, listOf("arm64-v8a"), to))
            assertArrayEquals(arm64, to.readBytes())
            // a 32-bit process, over the older and longer copy
            assertTrue(NativeSig.copyLibrary(apk, listOf("armeabi-v7a", "armeabi"), to))
            assertArrayEquals(arm32, to.readBytes())
        }
    }

    @Test
    fun `an APK built without a key has nothing to copy`() {
        val to = File(dir.root, "libzemersig.so")
        assertFalse(NativeSig.copyLibrary(apk("lib/arm64-v8a/libother.so" to arm64), listOf("arm64-v8a"), to))
        assertEquals(false, to.exists())
    }
}
