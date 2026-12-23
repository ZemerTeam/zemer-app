package com.jtech.zemer.yidscreen

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.random.Random

/** The player as a paired home sees it. Called on the main thread; a seam so [YidScreenSession] is JVM-testable. */
internal interface YidScreenPlayer {
    /** Emits whenever [state] may read differently. */
    val changes: Flow<*>

    fun state(allowControl: Boolean): YidScreenState

    fun run(command: YidScreenCommand)

    /** The current song's cover, ready to send. */
    suspend fun cover(): ByteArray?
}

/** What the settings screen says about the connection. */
enum class YidScreenStatus { CONNECTING, CONNECTED, UNREACHABLE, RESTING, WAITING_FOR_WIFI, OFFLINE, PAUSED }

/**
 * One connection to a paired home: a request the hub holds until a button is pressed, and a state report on every
 * change, at most once a second. Confined to the caller's (main) thread. The phone only ever calls out.
 */
internal class YidScreenSession(
    private val client: YidScreenClient,
    private val pairing: YidScreenPairing,
    private val player: YidScreenPlayer,
    private val allowControl: Boolean,
    private val elapsedMs: () -> Long,
    private val onStatus: (YidScreenStatus) -> Unit,
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val ready = MutableStateFlow(false)
    private var epoch: String? = null
    private var covers = true
    private var lastCommand: String? = null
    private var handled = emptyList<String>()

    private var sent: YidScreenState? = null
    private var sentAtMs = 0L
    private var coveredTrack: String? = null
    private var coverJob: Job? = null

    /** Runs until cancelled, or returns when the household has removed this phone. */
    suspend fun run() {
        onStatus(YidScreenStatus.CONNECTING)
        coroutineScope {
            val reporting = launch { report() }
            val watching = launch { player.changes.collect { wake.trySend(Unit) } }
            listen()
            reporting.cancel()
            watching.cancel()
        }
    }

    private suspend fun listen() {
        var failures = 0
        while (true) {
            // The first request is not held: it says at once whether the home answers, and its epoch.
            val wait = if (ready.value) HOLD_SECONDS else 0
            val askedAtMs = elapsedMs()
            val answer = client.commands(pairing, wait)
            val tookMs = elapsedMs() - askedAtMs
            val batch = (answer as? HubAnswer.Ok)?.let { YidScreenProtocol.batch(it.body) }
            if (answer is HubAnswer.Revoked) return
            if (batch == null) {
                ready.value = false
                onStatus(YidScreenStatus.UNREACHABLE)
                delay(YidScreenProtocol.retryDelayMs(failures++, (answer as? HubAnswer.Failed)?.retryAfterSeconds, Random.nextDouble()))
                continue
            }
            failures = 0
            covers = batch.covers
            if (batch.epoch != epoch) {
                // A hub that restarted remembers nothing: tell it everything again.
                epoch = batch.epoch
                sent = null
                coveredTrack = null
            }
            if (batch.sleepSeconds != null) {
                ready.value = false
                onStatus(YidScreenStatus.RESTING)
                delay(batch.sleepSeconds * 1000)
                continue
            }
            ready.value = true
            onStatus(YidScreenStatus.CONNECTED)
            // An answer that sat unread while the phone slept is an old press: music must not start hours later.
            batch.commands.forEach { obey(it, fresh = tookMs <= MAX_ANSWER_AGE_MS) }
            wake.trySend(Unit)
            // A server that doesn't hold the request must not be asked in a tight loop.
            if (wait > 0 && tookMs < MIN_POLL_MS) delay(MIN_POLL_MS - tookMs)
        }
    }

    private fun obey(command: YidScreenCommand, fresh: Boolean) {
        // A hub may repeat a press until it sees it confirmed.
        if (command.id in handled) return
        handled = (handled + command.id).takeLast(HANDLED_KEPT)
        // Confirmed even when refused or too old: it did arrive.
        lastCommand = command.id
        if (fresh && command.type in player.state(allowControl).can) player.run(command)
    }

    private suspend fun report() = coroutineScope {
        var failures = 0
        while (true) {
            wake.receive()
            ready.first { it }
            val state = player.state(allowControl).copy(lastCommand = lastCommand)
            if (!YidScreenProtocol.needsSending(sent, sentAtMs, state, elapsedMs())) {
                // The home may have asked for covers, or woken, since the last report.
                sendCover(state.track?.id)
                continue
            }
            val sentEpoch = epoch
            val atMs = elapsedMs()
            val answer = client.state(pairing, state)
            if (answer is HubAnswer.Ok) {
                failures = 0
                // A hub that restarted meanwhile has already asked for everything again.
                if (epoch == sentEpoch) {
                    sent = state
                    sentAtMs = atMs
                    sendCover(state.track?.id)
                }
                delay(MIN_REPORT_MS)
            } else {
                // Revoked is acted on by listen(), which hears it on its own request.
                delay(YidScreenProtocol.retryDelayMs(failures++, (answer as? HubAnswer.Failed)?.retryAfterSeconds, Random.nextDouble()))
                wake.trySend(Unit)
            }
        }
    }

    /** Best effort, once per song: a cover that fails is not worth a retry. */
    private fun CoroutineScope.sendCover(trackId: String?) {
        if (!ready.value || !covers || trackId == null || trackId == coveredTrack) return
        coveredTrack = trackId
        coverJob?.cancel()
        coverJob = launch {
            val jpeg = player.cover() ?: return@launch
            // The home went to rest while the cover loaded: it goes out when the home is back.
            if (!ready.value) coveredTrack = null else if (player.state(allowControl).track?.id == trackId) client.cover(pairing, trackId, jpeg)
        }
    }

    private companion object {
        const val HOLD_SECONDS = 25
        const val HANDLED_KEPT = 50
        const val MAX_ANSWER_AGE_MS = 40_000L
        const val MIN_POLL_MS = 1_000L
        const val MIN_REPORT_MS = 1_000L
    }
}
