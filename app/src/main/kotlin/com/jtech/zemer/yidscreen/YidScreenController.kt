package com.jtech.zemer.yidscreen

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.core.content.getSystemService
import com.jtech.zemer.R
import com.jtech.zemer.constants.YidScreenAllowControlKey
import com.jtech.zemer.constants.YidScreenPausedKey
import com.jtech.zemer.constants.YidScreenWifiOnlyKey
import com.jtech.zemer.extensions.toast
import com.jtech.zemer.playback.MusicService
import com.jtech.zemer.utils.dataStore
import com.jtech.zemer.utils.reportException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps this phone connected to its paired YidScreen home for as long as the playback service lives, so the wall
 * and the dashboard keep working with the screen off. Without a pairing it does nothing at all.
 */
class YidScreenController(private val service: MusicService, private val link: YidScreenLink) {
    private data class Preferences(val allowControl: Boolean, val wifiOnly: Boolean, val paused: Boolean)

    /** [id] tells one network from the next, so moving to another one reconnects at once. */
    private data class Net(val id: Long?, val wifi: Boolean)

    private data class Setup(val pairing: YidScreenPairing, val preferences: Preferences, val net: Net)

    private var job: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        job = service.scope.launch {
            link.pairing
                .flatMapLatest { state ->
                    val pairing = (state as? YidScreenPairingState.Paired)?.pairing ?: return@flatMapLatest flowOf(null)
                    combine(preferences(), networks()) { preferences, net -> Setup(pairing, preferences, net) }
                }
                .distinctUntilChanged()
                .collectLatest { it?.let { setup -> connect(setup) } }
        }
    }

    /** The service's scope outlives the service, so this must be called when it is destroyed. */
    fun stop() {
        job?.cancel()
    }

    private suspend fun connect(setup: Setup) {
        val wasConnected = link.status.value == YidScreenStatus.CONNECTED
        val allowedNet = setup.net.wifi || !setup.preferences.wifiOnly
        link.status.value = when {
            setup.preferences.paused -> {
                // Off the wall now, not when the home notices the phone went quiet.
                if (wasConnected && allowedNet) service.scope.launch { link.client.state(setup.pairing, YidScreenState.NOTHING) }
                YidScreenStatus.PAUSED
            }
            setup.net.id == null -> YidScreenStatus.OFFLINE
            !allowedNet -> YidScreenStatus.WAITING_FOR_WIFI
            else -> {
                YidScreenSession(
                    client = link.client,
                    pairing = setup.pairing,
                    player = ServiceYidScreenPlayer(service),
                    allowControl = setup.preferences.allowControl,
                    elapsedMs = SystemClock::elapsedRealtime,
                    onStatus = { link.status.value = it },
                ).run()
                // run() returns only when the household removed this phone.
                link.onRevoked(setup.pairing)
                service.toast(R.string.yidscreen_removed, long = true)
                return
            }
        }
    }

    private fun preferences(): Flow<Preferences> = service.dataStore.data.map {
        Preferences(
            allowControl = it[YidScreenAllowControlKey] ?: true,
            wifiOnly = it[YidScreenWifiOnlyKey] ?: true,
            paused = it[YidScreenPausedKey] ?: false,
        )
    }

    private fun networks(): Flow<Net> = callbackFlow {
        val manager = service.getSystemService<ConnectivityManager>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                // A VPN (most phone filters are one) reports the transports of the network under it.
                val wifi = networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                trySend(Net(network.networkHandle, wifi))
            }

            override fun onLost(network: Network) {
                trySend(Net(null, wifi = false))
            }
        }
        // No network at start brings no callback at all.
        if (manager?.activeNetwork == null) trySend(Net(null, wifi = false))
        val registered = runCatching { manager?.registerDefaultNetworkCallback(callback) }.onFailure(::reportException).isSuccess
        awaitClose { if (registered) manager?.unregisterNetworkCallback(callback) }
    }.conflate()
}
