package com.jtech.zemer.utils

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * A small secret at rest: AES-GCM under the non-exportable Android Keystore key [alias], in `noBackupFilesDir`
 * (a restored backup or another device starts without it). Every failure reads as "none".
 */
internal class KeystoreFile(context: Context, fileName: String, private val alias: String) {
    private val file = AtomicFile(File(context.noBackupFilesDir, fileName))

    fun read(): String? = runCatching {
        val stored = file.readFully()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, existingKey() ?: return null, GCMParameterSpec(128, stored, 0, IV_LEN))
        cipher.doFinal(stored, IV_LEN, stored.size - IV_LEN).decodeToString()
    }.getOrNull()

    fun write(text: String): Boolean = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, existingKey() ?: newKey()) }
        val sealed = cipher.iv + cipher.doFinal(text.toByteArray())
        val out = file.startWrite()
        runCatching { out.write(sealed); file.finishWrite(out) }.onFailure { file.failWrite(out) }.getOrThrow()
    }.isSuccess

    fun delete() {
        runCatching { file.delete() }
    }

    private fun keyStore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? = keyStore().getKey(alias, null) as? SecretKey

    private fun newKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LEN = 12
    }
}
