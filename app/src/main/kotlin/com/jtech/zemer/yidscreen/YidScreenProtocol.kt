package com.jtech.zemer.yidscreen

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.longOrNull
import kotlin.math.abs

@Serializable
internal data class YidScreenTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val kind: String,
    val durationMs: Long?,
    val liked: Boolean,
)

@Serializable
internal data class YidScreenQueueItem(val n: Int, val title: String, val artist: String)

@Serializable
internal data class YidScreenQueue(val index: Int, val total: Int, val items: List<YidScreenQueueItem>)

/** What the phone reports: `POST state`. */
@Serializable
internal data class YidScreenState(
    val playing: Boolean,
    val track: YidScreenTrack?,
    val positionMs: Long,
    val speed: Float,
    val volume: Int?,
    val shuffle: Boolean,
    val repeat: String,
    val can: List<String>,
    val queue: YidScreenQueue,
    val castTo: String?,
    val lastCommand: String? = null,
) {
    companion object {
        /** Nothing loaded and no buttons: what a home sees once sharing is paused. */
        val NOTHING = YidScreenState(
            playing = false, track = null, positionMs = 0, speed = 1f, volume = null, shuffle = false, repeat = "off",
            can = emptyList(), queue = YidScreenQueue(index = 0, total = 0, items = emptyList()), castTo = null,
        )
    }
}

/** One press on the dashboard. Only the fields its [type] uses are set. */
@Serializable
internal data class YidScreenCommand(
    val id: String,
    val type: String,
    val value: JsonPrimitive? = null,
    val positionMs: Long? = null,
    val n: Int? = null,
    val track: String? = null,
)

/** An answered `GET commands`. */
internal data class YidScreenBatch(
    val epoch: String,
    val commands: List<YidScreenCommand>,
    val covers: Boolean,
    val sleepSeconds: Long?,
)

/** A hub answer, sorted by what the phone does about it. */
internal sealed interface HubAnswer {
    data class Ok(val body: JsonObject) : HubAnswer

    /** The household removed this phone: the only answer that ends the pairing. */
    data object Revoked : HubAnswer

    /** Anything else, no answer included: keep the pairing and try later. */
    data class Failed(val status: Int?, val retryAfterSeconds: Long? = null, val isHub: Boolean = false) : HubAnswer
}

/** The pure half of the hub API: reading answers, and deciding what to send and when. */
internal object YidScreenProtocol {
    const val MAX_QUEUE_ITEMS = 21
    private const val MAX_TEXT = 200
    private const val POSITION_SLACK_MS = 2_000L
    private const val MAX_WAIT_SECONDS = 3_600L
    private const val MAX_BACKOFF_MS = 60_000L

    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun classify(status: Int, retryAfter: String?, body: String): HubAnswer {
        val answer = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        return when {
            status == 200 && answer != null -> HubAnswer.Ok(answer)
            status == 401 && answer?.text("error") == "revoked" -> HubAnswer.Revoked
            else -> HubAnswer.Failed(
                status = status,
                retryAfterSeconds = retryAfter?.trim()?.toLongOrNull()?.takeIf { status == 429 || status == 503 },
                isHub = answer != null,
            )
        }
    }

    /** Null when the answer is not a `commands` answer at all; a command this version can't read is skipped. */
    fun batch(body: JsonObject): YidScreenBatch? = body.text("epoch")?.let { epoch ->
        YidScreenBatch(
            epoch = epoch,
            commands = (body["commands"] as? JsonArray).orEmpty().mapNotNull {
                runCatching { json.decodeFromJsonElement<YidScreenCommand>(it) }.getOrNull()
            },
            covers = (body["covers"] as? JsonPrimitive)?.booleanOrNull != false,
            sleepSeconds = (body["sleepSeconds"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }?.coerceAtMost(MAX_WAIT_SECONDS),
        )
    }

    fun pairing(address: String, body: JsonObject): YidScreenPairing? {
        val token = body.text("token")?.takeIf { t -> t.length in 1..MAX_TEXT && t.all { it in '!'..'~' } } ?: return null
        return YidScreenPairing(address, token, clean(body.text("home").orEmpty()))
    }

    private fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.contentOrNull

    /**
     * Text as both sides show it: no control or direction-override characters, at most 200 characters.
     * Titles are sent this way, so a `jump`'s title comes back exactly as it was sent.
     */
    fun clean(text: String): String = text.filterNot { it.isISOControl() || it in DIRECTION_CHARS }.take(MAX_TEXT)

    // LRM/RLM/ALM, the embedding/override block and the isolates
    private val DIRECTION_CHARS = setOf('\u200E', '\u200F', '\u061C') + ('\u202A'..'\u202E') + ('\u2066'..'\u2069')

    /** The buttons that work right now; this list is also what the phone obeys. */
    fun allowed(
        allowControl: Boolean,
        loaded: Boolean,
        station: Boolean,
        hasNext: Boolean,
        seekable: Boolean,
        volumeKnown: Boolean,
        likeable: Boolean,
    ): List<String> = when {
        !allowControl || !loaded -> emptyList()
        station -> listOf("play", "pause")
        else -> buildList {
            addAll(listOf("play", "pause"))
            if (hasNext) add("next")
            add("previous")
            if (seekable) add("seek")
            if (volumeKnown) add("volume")
            if (likeable) add("like")
            addAll(listOf("shuffle", "repeat", "jump"))
        }
    }

    /** The wall moves the progress along by itself, so a position is news only when it is not where that lands. */
    fun needsSending(sent: YidScreenState?, sentAtMs: Long, now: YidScreenState, nowMs: Long): Boolean {
        if (sent == null || sent.copy(positionMs = 0) != now.copy(positionMs = 0)) return true
        val expected = sent.positionMs + if (sent.playing) ((nowMs - sentAtMs) * sent.speed).toLong() else 0L
        return abs(now.positionMs - expected) > POSITION_SLACK_MS
    }

    /** 2 s doubling to a minute, spread by [jitter] (0..1), never sooner than the hub's own Retry-After. */
    fun retryDelayMs(failures: Int, retryAfterSeconds: Long?, jitter: Double): Long {
        val backoff = (2_000L shl failures.coerceIn(0, 5)).coerceAtMost(MAX_BACKOFF_MS)
        val asked = (retryAfterSeconds ?: 0L).coerceIn(0L, MAX_WAIT_SECONDS) * 1000
        return maxOf((backoff * (0.8 + 0.4 * jitter)).toLong(), asked)
    }
}
