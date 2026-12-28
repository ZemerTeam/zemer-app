package com.jtech.zemer.playback

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Nothing in our code uses this permission, so it looks removable: without it some Android 8 phones crash. */
class BluetoothPermissionTest {
    @Test
    fun `the manifest declares BLUETOOTH up to Android 11`() {
        val permissions = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
            .getElementsByTagName("uses-permission")
        val maxSdk = (0 until permissions.length).map { permissions.item(it).attributes }
            .filter { it.getNamedItem("android:name").nodeValue == "android.permission.BLUETOOTH" }
            .map { it.getNamedItem("android:maxSdkVersion")?.nodeValue }

        assertEquals(listOf("30"), maxSdk)
    }
}
