package com.jtech.zemer.yidscreen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.ThumbnailUtils
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.media3.common.C
import androidx.media3.common.Player
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.jtech.zemer.extensions.currentMetadata
import com.jtech.zemer.extensions.getCurrentQueueIndex
import com.jtech.zemer.extensions.metadata
import com.jtech.zemer.models.MediaMetadata
import com.jtech.zemer.playback.CastPlayback
import com.jtech.zemer.playback.MusicService
import com.jtech.zemer.ui.utils.resize
import com.jtech.zemer.utils.reportException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * [YidScreenPlayer] over the playback service. Commands go through the media session's player, the one the
 * notification and Bluetooth buttons use, so casting and stations behave as they do there.
 */
internal class ServiceYidScreenPlayer(private val service: MusicService) : YidScreenPlayer {
    private val player get() = service.player
    private val session get() = service.sessionPlayer
    private val receiver get() = service.discoveryHandler
    private val audio = service.getSystemService<AudioManager>()

    /** The id a song has in this API: made up here, so the video id stays on the phone. */
    private var trackKey: String? = null
    private var trackId = ""

    override val changes: Flow<*> = merge(
        playerEvents(),
        phoneVolumeChanges(),
        service.currentSong,
        service.isStationBroadcast,
        receiver.connectedDeviceFlow,
        receiver.remotePlaybackState,
        receiver.remoteTime,
        receiver.remoteDuration,
        receiver.remoteVolume,
        receiver.volumeTracker.known,
    )

    override fun state(allowControl: Boolean): YidScreenState {
        val metadata = player.currentMetadata
        val station = service.isStationBroadcast.value
        val casting = receiver.isConnected
        val durationMs = if (station) null else metadata?.let { durationMs(it, casting) }
        val volume = volume(casting)
        val song = service.currentSong.value?.song?.takeIf { it.id == metadata?.id }
        return YidScreenState(
            playing = metadata != null && if (casting) {
                receiver.isRemotePlaying()
            } else {
                player.playWhenReady && player.playbackState in setOf(Player.STATE_BUFFERING, Player.STATE_READY)
            },
            track = metadata?.let {
                YidScreenTrack(
                    id = trackId(it.id),
                    title = YidScreenProtocol.clean(it.title),
                    artist = artist(it),
                    album = YidScreenProtocol.clean(it.album?.title.orEmpty()),
                    kind = if (station) "station" else if (it.isEpisode) "episode" else "song",
                    durationMs = durationMs,
                    liked = song?.isSavedForPlayer == true,
                )
            },
            positionMs = when {
                metadata == null || station -> 0L
                casting -> CastPlayback.remoteSecondsToMs(receiver.interpolatedRemoteTimeSec())
                else -> player.currentPosition
            }.coerceAtLeast(0L),
            speed = if (casting) 1f else player.playbackParameters.speed,
            volume = volume,
            shuffle = player.shuffleModeEnabled,
            repeat = when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> "one"
                Player.REPEAT_MODE_ALL -> "all"
                else -> "off"
            },
            can = YidScreenProtocol.allowed(
                allowControl = allowControl,
                loaded = metadata != null,
                station = station,
                hasNext = player.hasNextMediaItem(),
                seekable = durationMs != null && (casting || player.isCurrentMediaItemSeekable),
                volumeKnown = volume != null,
                likeable = song != null,
            ),
            queue = YidScreenQueue(
                index = player.getCurrentQueueIndex().coerceAtLeast(0),
                total = player.mediaItemCount,
                items = upcoming().map { it.item },
            ),
            castTo = if (casting) receiver.connectedDeviceFlow.value?.name() else null,
        )
    }

    override fun run(command: YidScreenCommand) {
        when (command.type) {
            "play" -> service.resumePlayback()
            "pause" -> session.pause()
            "next" -> service.skipNext()
            "previous" -> service.skipPrevious()
            "seek" -> command.positionMs?.let { session.seekTo(it.coerceAtLeast(0L)) }
            "volume" -> command.value?.intOrNull?.let { setVolume(it.coerceIn(0, 100)) }
            "like" -> command.value?.booleanOrNull?.let { liked ->
                if (service.currentSong.value?.song?.isSavedForPlayer != liked) service.toggleLike()
            }
            "shuffle" -> command.value?.booleanOrNull?.let { session.shuffleModeEnabled = it }
            "repeat" -> when (command.value?.contentOrNull) {
                "off" -> session.repeatMode = Player.REPEAT_MODE_OFF
                "all" -> session.repeatMode = Player.REPEAT_MODE_ALL
                "one" -> session.repeatMode = Player.REPEAT_MODE_ONE
            }
            "jump" -> jump(command)
        }
    }

    /** Refused when that place no longer holds that song: the queue changed since the dashboard drew it. */
    private fun jump(command: YidScreenCommand) {
        val target = upcoming().firstOrNull { it.item.n == command.n && it.item.title == command.track } ?: return
        if (target.mediaItemIndex != player.currentMediaItemIndex) {
            // While casting, the item change itself loads the receiver, which then follows this intent.
            if (receiver.isConnected) receiver.shouldPlay = true
            session.seekToDefaultPosition(target.mediaItemIndex)
            if (receiver.isConnected) return
        }
        service.resumePlayback()
    }

    private class QueueEntry(val mediaItemIndex: Int, val item: YidScreenQueueItem)

    /** The current song and the ones after it, in the order they will play. */
    private fun upcoming(): List<QueueEntry> {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return emptyList()
        val first = player.getCurrentQueueIndex()
        return generateSequence(player.currentMediaItemIndex) { index ->
            timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled).takeIf { it != C.INDEX_UNSET }
        }.take(YidScreenProtocol.MAX_QUEUE_ITEMS).mapIndexed { offset, index ->
            val metadata = player.getMediaItemAt(index).metadata
            QueueEntry(
                index,
                YidScreenQueueItem(
                    n = first + offset,
                    title = YidScreenProtocol.clean(metadata?.title.orEmpty()),
                    artist = metadata?.let(::artist).orEmpty(),
                ),
            )
        }.toList()
    }

    private fun artist(metadata: MediaMetadata) = YidScreenProtocol.clean(metadata.artists.joinToString(", ") { it.name })

    private fun trackId(mediaId: String): String {
        if (mediaId != trackKey) {
            trackKey = mediaId
            trackId = "t_" + Random.nextLong().toULong().toString(36)
        }
        return trackId
    }

    private fun durationMs(metadata: MediaMetadata, casting: Boolean): Long? {
        val live = if (casting) CastPlayback.remoteSecondsToMs(receiver.remoteDuration.value) else player.duration
        return live.takeIf { it > 0 } ?: (metadata.duration * 1000L).takeIf { it > 0 }
    }

    private fun volume(casting: Boolean): Int? {
        if (casting) return (receiver.remoteVolume.value * 100).roundToInt().takeIf { receiver.volumeTracker.known.value }
        val audio = audio?.takeUnless { it.isVolumeFixed } ?: return null
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).takeIf { it > 0 } ?: return null
        return (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max).roundToInt()
    }

    private fun setVolume(percent: Int) {
        if (receiver.isConnected) {
            receiver.setVolume(percent / 100.0)
            return
        }
        val audio = audio ?: return
        val level = (percent / 100f * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt()
        // Do Not Disturb can refuse a volume change.
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0) }.onFailure(::reportException)
    }

    override suspend fun cover(): ByteArray? {
        val url = player.currentMetadata?.thumbnailUrl ?: return null
        val request = ImageRequest.Builder(service).data(url.resize(COVER_PX, COVER_PX)).allowHardware(false).build()
        return withContext(Dispatchers.IO) {
            val image = (service.imageLoader.execute(request) as? SuccessResult)?.image ?: return@withContext null
            jpeg(ThumbnailUtils.extractThumbnail(image.toBitmap(), COVER_PX, COVER_PX))
        }
    }

    private fun jpeg(cover: Bitmap): ByteArray? = COVER_QUALITIES.firstNotNullOfOrNull { quality ->
        ByteArrayOutputStream()
            .also { cover.compress(Bitmap.CompressFormat.JPEG, quality, it) }
            .toByteArray()
            .takeIf { it.size in 1..MAX_COVER_BYTES }
    }

    private fun playerEvents(): Flow<Unit> = callbackFlow {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                trySend(Unit)
            }
        }
        player.addListener(listener)
        awaitClose { player.removeListener(listener) }
    }

    private fun phoneVolumeChanges(): Flow<Unit> = callbackFlow {
        val broadcasts = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        ContextCompat.registerReceiver(
            service, broadcasts, IntentFilter(VOLUME_CHANGED_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        awaitClose { service.unregisterReceiver(broadcasts) }
    }

    private companion object {
        const val COVER_PX = 320
        const val MAX_COVER_BYTES = 90 * 1024
        val COVER_QUALITIES = listOf(85, 70, 50)

        /** AudioManager's own (hidden) broadcast; media3 listens to the same one. */
        const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
    }
}
