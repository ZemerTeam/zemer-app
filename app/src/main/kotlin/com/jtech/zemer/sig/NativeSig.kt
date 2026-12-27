package com.jtech.zemer.sig

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.util.zip.ZipFile

/**
 * The native request signer (`libzemersig`, built only when the build has a signing key). The key stays in the
 * library: it returns only the MAC.
 */
internal object NativeSig {
    private val loadError: Throwable? = runCatching { System.loadLibrary("zemersig") }.exceptionOrNull()

    @Volatile
    var available: Boolean = loadError == null
        private set

    /** Why the system could not load the signer although this APK holds it; null when it loaded or there is none. */
    @Volatile
    var loadFailure: Throwable? = null
        private set

    /**
     * Reads the app's signing certificate once, which a release key is bound to (the library reads it itself from
     * the package manager). Call before the first request; nothing is thrown.
     */
    fun bindTo(context: Context) {
        if (!available) loadCopy(context)
        if (available) runCatching { bind(context.applicationContext) }
    }

    /**
     * Installed as a system app, the library may not load from inside the APK, and unsigned requests are refused as
     * an unofficial copy: load it from a private copy instead.
     */
    @SuppressLint("UnsafeDynamicallyLoadedCode")
    private fun loadCopy(context: Context) {
        runCatching {
            val abis = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
            val copy = File(context.codeCacheDir, "libzemersig.so")
            if (!copyLibrary(File(context.applicationInfo.sourceDir), abis.asList(), copy)) return // built without a key
            loadFailure = loadError
            System.load(copy.absolutePath)
            available = true
            ZemerSig.signer = ::hmac
        }.onFailure { loadError?.addSuppressed(it) }
    }

    /** Copies the signer for the first of [abis] that [apk] holds to [to] (replaced whole); false when it has none. */
    internal fun copyLibrary(apk: File, abis: List<String>, to: File): Boolean = ZipFile(apk).use { zip ->
        val entry = abis.firstNotNullOfOrNull { zip.getEntry("lib/$it/libzemersig.so") } ?: return false
        val part = File(to.path + ".part")
        zip.getInputStream(entry).use { input -> part.outputStream().use(input::copyTo) }
        check(part.renameTo(to)) { "Could not replace ${to.name}" }
        true
    }

    @JvmStatic
    private external fun bind(context: Context)

    /**
     * The package manager and the APK's own signing block named different certificates, or (a release build) not
     * the one the key is bound to. Information only ([com.jtech.zemer.net.EnvSignals]); false without the library.
     */
    fun certMismatch(): Boolean = available && runCatching { nativeCertMismatch() }.getOrDefault(false)

    @JvmStatic
    private external fun nativeCertMismatch(): Boolean

    /**
     * The signer's own code differs in memory from the APK it was loaded from (hooked or patched). Information only
     * ([com.jtech.zemer.net.EnvSignals]); false without the library or when it cannot be checked.
     */
    fun codePatched(): Boolean = available && runCatching { nativeCodePatched() == 1 }.getOrDefault(false)

    @JvmStatic
    private external fun nativeCodePatched(): Int

    @JvmStatic
    external fun hmac(message: ByteArray): ByteArray?
}
