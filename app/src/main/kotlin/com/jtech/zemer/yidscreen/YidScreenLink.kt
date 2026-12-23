package com.jtech.zemer.yidscreen

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.jtech.zemer.di.ApplicationScope
import com.jtech.zemer.utils.KeystoreFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

internal sealed interface YidScreenPairingState {
    data object Loading : YidScreenPairingState

    /** [removed]: the household removed this phone since the app started. */
    data class None(val removed: Boolean = false) : YidScreenPairingState
    data class Paired(val pairing: YidScreenPairing) : YidScreenPairingState
}

internal enum class YidScreenPairResult { PAIRED, WRONG_CODE, TOO_MANY_TRIES, NOT_REACHED, NOT_YID_SCREEN }

/**
 * The pairing itself, shared by the settings screen and the playback service. It is one encrypted file outside
 * backups; never put the address or token in DataStore (backups and usage reports read that) or in a log line.
 */
@Singleton
class YidScreenLink @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val file = KeystoreFile(context, "yidscreen_pairing.bin", "zemer_yidscreen_pairing")
    /** Held while the file and [pairing] change together. */
    private val stored = Mutex()
    internal val client = YidScreenClient()

    private val _pairing = MutableStateFlow<YidScreenPairingState>(YidScreenPairingState.Loading)
    internal val pairing: StateFlow<YidScreenPairingState> = _pairing.asStateFlow()

    /** The live connection's state, written by [YidScreenController]. */
    val status = MutableStateFlow(YidScreenStatus.CONNECTING)

    init {
        scope.launch(Dispatchers.IO) {
            val saved = file.read()?.let(YidScreenPairing::decode)
            _pairing.compareAndSet(
                YidScreenPairingState.Loading,
                saved?.let { YidScreenPairingState.Paired(it) } ?: YidScreenPairingState.None(),
            )
        }
    }

    /** [address] is already normalized. A new pairing replaces the old one, which is told so. */
    internal suspend fun pair(address: String, code: String): YidScreenPairResult {
        val answer = client.pair(address, code, phoneName())
        if (answer !is HubAnswer.Ok) return pairFailure(answer)
        val pairing = YidScreenProtocol.pairing(address, answer.body) ?: return YidScreenPairResult.NOT_YID_SCREEN
        // The home has accepted this phone: leaving the screen now must not leave the pairing half stored.
        withContext(NonCancellable + Dispatchers.IO) {
            stored.withLock {
                val previous = (_pairing.value as? YidScreenPairingState.Paired)?.pairing
                // Kept in memory even if the file can't be written: it then works until the app restarts.
                file.write(YidScreenPairing.encode(pairing))
                _pairing.value = YidScreenPairingState.Paired(pairing)
                previous?.let { scope.launch { client.unpair(it) } }
            }
        }
        return YidScreenPairResult.PAIRED
    }

    /** The user disconnects: forgotten here at once, and the home is told if it can be reached. */
    internal fun unpair() {
        val pairing = (_pairing.value as? YidScreenPairingState.Paired)?.pairing ?: return
        forget(removed = false)
        scope.launch { client.unpair(pairing) }
    }

    /** The household removed this phone ([pairing] guards against forgetting a newer pairing). */
    internal fun onRevoked(pairing: YidScreenPairing) {
        if ((_pairing.value as? YidScreenPairingState.Paired)?.pairing == pairing) forget(removed = true)
    }

    private fun forget(removed: Boolean) {
        _pairing.value = YidScreenPairingState.None(removed)
        scope.launch(Dispatchers.IO) {
            // A pairing made in the meantime has already written its own file.
            stored.withLock { if (_pairing.value is YidScreenPairingState.None) file.delete() }
        }
    }

    private fun phoneName(): String =
        YidScreenProtocol.clean(Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL)

    internal companion object {
        /** A web page or an unknown address answers too; only a hub's own refusal is about the code. */
        fun pairFailure(answer: HubAnswer): YidScreenPairResult {
            val failed = answer as? HubAnswer.Failed
            return when {
                failed == null -> YidScreenPairResult.NOT_YID_SCREEN
                failed.status == null -> YidScreenPairResult.NOT_REACHED
                failed.status == 429 -> YidScreenPairResult.TOO_MANY_TRIES
                failed.status == 403 && failed.isHub -> YidScreenPairResult.WRONG_CODE
                failed.status in 500..599 -> YidScreenPairResult.NOT_REACHED
                else -> YidScreenPairResult.NOT_YID_SCREEN
            }
        }
    }
}
