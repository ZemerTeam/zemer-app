package com.jtech.zemer.sig

import android.content.Context
import com.jtech.zemer.utils.KeystoreFile

/** The install credential at rest ([KeystoreFile]): a restored backup or another device registers again. */
internal class InstallKeyStore(context: Context) {
    private val file = KeystoreFile(context, "install_credential.bin", "zemer_install_credential")

    fun load(versionKeyId: String): InstallCredential? = file.read()?.let { InstallCredential.parse(it, versionKeyId) }

    fun save(credential: InstallCredential): Boolean = file.write(InstallCredential.encode(credential))

    fun clear() = file.delete()
}
