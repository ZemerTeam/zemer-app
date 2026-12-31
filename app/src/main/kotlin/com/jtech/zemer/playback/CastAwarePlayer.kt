package com.jtech.zemer.playback

import androidx.media3.common.DeviceInfo
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Wraps the local ExoPlayer for the MediaLibrarySession so that transport from external surfaces
 * (the media notification, lock screen, Android Auto, headset buttons) controls the cast receiver
 * while casting, instead of starting local audio on top of the cast stream. Everything else delegates
 * to the wrapped player, so non-casting behavior is unchanged.
 *
 * Play / pause / seek (including the content position/duration the media-style notification scrubber
 * reads, and seekBack/seekForward/seekTo-index from external surfaces) are routed to the receiver and
 * the remote clock so the notification tracks the cast. The play/pause **state** is mirrored too: while
 * casting the getters report the receiver's state (so the notification shows the right play/pause icon,
 * not the paused local player's), and a remote state change re-notifies the session's listeners so the
 * notification actually refreshes. None of this fires while not casting — non-casting playback and its
 * notification stay pure delegation to the wrapped player.
 */
class CastAwarePlayer(
    player: Player,
    private val discoveryHandler: FCastDiscoveryHandler,
    scope: CoroutineScope,
) : ForwardingPlayer(player) {
    private val casting: Boolean get() = discoveryHandler.isConnected

    /**
     * Station broadcast transport mask (handoff par. 5: play/stop only). While a [StationQueue] is
     * the active queue, every skip/seek command disappears from the SESSION's available commands, so
     * the media notification, Android Auto and Bluetooth AVRCP all drop their skip/scrub affordances
     * in one place. Set by MusicService's currentQueue setter, which then calls
     * [notifyStationMaskChanged].
     */
    @Volatile
    var maskTransportForStation = false
    private val remotePositionMs: Long get() = CastPlayback.remoteSecondsToMs(discoveryHandler.remoteTime.value)
    private val remoteDurationMs: Long get() = CastPlayback.remoteSecondsToMs(discoveryHandler.remoteDuration.value)
    private val remotePlaying: Boolean get() = CastPlayback.isPlaying(discoveryHandler.remotePlaybackState.value)

    // Listeners the MediaLibrarySession registered, tracked here (in addition to the wrapped player's own
    // forwarding) so a remote play-state change can re-notify them — the paused local player never fires
    // those events while casting, so without this the notification icon would stay frozen on "paused".
    private val listeners = mutableListOf<Player.Listener>()

    init {
        // Runs on the service scope (Main = the player's application thread). Only re-notifies while
        // casting; the first remote PLAYING after connect flips the notification to "playing", and a
        // pause/resume from the TV's own remote keeps it in sync.
        scope.launch {
            discoveryHandler.remotePlaybackState.collect {
                if (casting) notifyPlayStateChanged()
            }
        }
        // Tell the session when the volume keys change hands. Before the first cast there is nothing to tell.
        scope.launch {
            combine(discoveryHandler.remoteConnectionState, discoveryHandler.videoPlaybackActive) { _, _ -> remoteVolume }
                .distinctUntilChanged()
                .dropWhile { !it }
                .collect { notifyVolumeDeviceChanged() }
        }
        scope.launch {
            discoveryHandler.remoteVolume.map(CastPlayback::volumeToSteps).distinctUntilChanged().collect { steps ->
                if (remoteVolume) listeners.toList().forEach { it.onDeviceVolumeChanged(steps, false) }
            }
        }
    }

    /**
     * Whether the volume keys belong to the receiver. While true the session reports a remote device, so Android
     * sends it the keys wherever they are pressed (another app, the lock screen, the screen off), not only in Zemer's
     * own windows ([CastVolumeKeys]). Another app that plays its own sound still gets them.
     */
    private val remoteVolume: Boolean get() = casting && !discoveryHandler.videoPlaybackActive.value

    private fun notifyVolumeDeviceChanged() {
        val commands = availableCommands
        listeners.toList().forEach { l ->
            l.onAvailableCommandsChanged(commands)
            l.onDeviceInfoChanged(deviceInfo)
            l.onDeviceVolumeChanged(deviceVolume, isDeviceMuted)
        }
    }

    override fun getDeviceInfo(): DeviceInfo = if (remoteVolume) CAST_DEVICE else super.getDeviceInfo()

    override fun getDeviceVolume(): Int =
        if (remoteVolume) CastPlayback.volumeToSteps(discoveryHandler.remoteVolume.value) else super.getDeviceVolume()

    override fun setDeviceVolume(volume: Int, flags: Int) {
        if (remoteVolume) discoveryHandler.setVolume(CastPlayback.stepsToVolume(volume)) else super.setDeviceVolume(volume, flags)
    }

    override fun increaseDeviceVolume(flags: Int) {
        if (remoteVolume) discoveryHandler.adjustVolume(+1) else super.increaseDeviceVolume(flags)
    }

    override fun decreaseDeviceVolume(flags: Int) {
        if (remoteVolume) discoveryHandler.adjustVolume(-1) else super.decreaseDeviceVolume(flags)
    }

    override fun addListener(listener: Player.Listener) {
        listeners += listener
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        listeners -= listener
        super.removeListener(listener)
    }

    private fun notifyPlayStateChanged() {
        val events = Player.Events(
            FlagSet.Builder()
                .addAll(
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                )
                .build(),
        )
        // Snapshot — a listener may add/remove itself during dispatch. Property reads below hit the
        // overridden (casting) getters, so the session re-reads the receiver's state.
        listeners.toList().forEach { l ->
            l.onPlayWhenReadyChanged(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            l.onPlaybackStateChanged(playbackState)
            l.onIsPlayingChanged(isPlaying)
            l.onEvents(this, events)
        }
    }

    override fun getAvailableCommands(): Player.Commands {
        val commands = super.getAvailableCommands().buildUpon()
        if (remoteVolume) {
            commands.addAll(
                Player.COMMAND_GET_DEVICE_VOLUME,
                Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
                Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
            )
        }
        if (maskTransportForStation) {
            commands.removeAll(
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_FORWARD,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_SET_REPEAT_MODE,
                Player.COMMAND_SET_SHUFFLE_MODE,
            )
        }
        return commands.build()
    }

    override fun isCommandAvailable(command: Int): Boolean = getAvailableCommands().contains(command)

    // While casting, present the receiver's play state so external surfaces show the correct play/pause
    // icon instead of the paused local player's. Kept mutually consistent (READY + playWhenReady) so
    // however the session derives isPlaying, it agrees.
    override fun getPlayWhenReady(): Boolean = if (casting) remotePlaying else super.getPlayWhenReady()
    override fun getPlaybackState(): Int = if (casting) Player.STATE_READY else super.getPlaybackState()
    override fun isPlaying(): Boolean = if (casting) remotePlaying else super.isPlaying()

    override fun play() {
        if (casting) discoveryHandler.play() else super.play()
    }

    override fun pause() {
        if (casting) discoveryHandler.pause() else super.pause()
    }

    override fun seekTo(positionMs: Long) {
        if (maskTransportForStation) return // a broadcast has no transport (stale-controller guard)
        if (casting) discoveryHandler.seek(CastPlayback.msToRemoteSeconds(positionMs)) else super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (maskTransportForStation) return // a broadcast has no transport (stale-controller guard)
        // While casting the receiver only holds the current item, so route the position to it (the
        // index is meaningless remotely). Local cross-item seeks are unaffected.
        if (casting) discoveryHandler.seek(CastPlayback.msToRemoteSeconds(positionMs)) else super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekToNext() { if (!maskTransportForStation) super.seekToNext() }
    override fun seekToNextMediaItem() { if (!maskTransportForStation) super.seekToNextMediaItem() }
    override fun seekToPrevious() { if (!maskTransportForStation) super.seekToPrevious() }
    override fun seekToPreviousMediaItem() { if (!maskTransportForStation) super.seekToPreviousMediaItem() }
    override fun seekToDefaultPosition() { if (!maskTransportForStation) super.seekToDefaultPosition() }
    override fun seekToDefaultPosition(mediaItemIndex: Int) { if (!maskTransportForStation) super.seekToDefaultPosition(mediaItemIndex) }
    override fun setRepeatMode(repeatMode: Int) { if (!maskTransportForStation) super.setRepeatMode(repeatMode) }
    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) { if (!maskTransportForStation) super.setShuffleModeEnabled(shuffleModeEnabled) }

    /**
     * Media3 caches per-controller command sets and only refreshes them on an
     * onAvailableCommandsChanged - a bare field flip would leave every connected controller
     * (notification, Auto, Bluetooth) holding the pre-station commands. Called by MusicService's
     * currentQueue setter whenever the mask changes.
     */
    fun notifyStationMaskChanged() {
        val commands = availableCommands
        listeners.toList().forEach { it.onAvailableCommandsChanged(commands) }
    }

    override fun seekBack() {
        if (casting) seekRemoteBy(-seekBackIncrement) else super.seekBack()
    }

    override fun seekForward() {
        if (casting) seekRemoteBy(seekForwardIncrement) else super.seekForward()
    }

    /** Seek the receiver by [deltaMs] from the remote clock, clamped to [0, duration]. */
    private fun seekRemoteBy(deltaMs: Long) {
        var target = (remotePositionMs + deltaMs).coerceAtLeast(0L)
        val durMs = remoteDurationMs
        if (durMs > 0L) target = target.coerceAtMost(durMs)
        discoveryHandler.seek(CastPlayback.msToRemoteSeconds(target))
    }

    override fun getCurrentPosition(): Long = if (casting) remotePositionMs else super.getCurrentPosition()
    override fun getDuration(): Long = if (casting) remoteDurationMs else super.getDuration()

    // The media-style notification builds its scrubber from the content position/duration, not
    // getCurrentPosition/getDuration — so these must follow the remote clock too, else the scrubber
    // sits at the paused local player's position while casting.
    override fun getContentPosition(): Long = if (casting) remotePositionMs else super.getContentPosition()
    override fun getContentDuration(): Long = if (casting) remoteDurationMs else super.getContentDuration()
    override fun getBufferedPosition(): Long = if (casting) remotePositionMs else super.getBufferedPosition()
    override fun getContentBufferedPosition(): Long = if (casting) remotePositionMs else super.getContentBufferedPosition()

    /**
     * Crash-safe buffered percentage. media3's default (`BasePlayer.getBufferedPercentage` ->
     * `Util.percentInt`) throws `IllegalArgumentException: Out of range` when a data source reports a
     * pathological duration/position (the value overflows Int) — and because the media session polls it
     * on every player-info change (including on RESTORE at launch), one bad value would crash-loop the
     * app on every start with no way out short of clearing data. Computing in double and clamping to
     * 0..100 makes it structurally impossible for a buffered-percentage read to crash the session, for
     * any current or future stream. Uses the same (cast-aware) duration/position getters above.
     */
    override fun getBufferedPercentage(): Int {
        val duration = getDuration()
        val position = getBufferedPosition()
        if (position == androidx.media3.common.C.TIME_UNSET || duration == androidx.media3.common.C.TIME_UNSET || duration <= 0L) return 0
        val pct = position.toDouble() / duration.toDouble() * 100.0
        if (pct.isNaN()) return 0
        return pct.toInt().coerceIn(0, 100)
    }

    private companion object {
        val CAST_DEVICE: DeviceInfo =
            DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMaxVolume(CastPlayback.VOLUME_STEPS).build()
    }
}
