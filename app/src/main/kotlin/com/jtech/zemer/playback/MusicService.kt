@file:Suppress("DEPRECATION")

package com.jtech.zemer.playback

import androidx.core.util.AtomicFile
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.LoudnessEnhancer
import android.net.ConnectivityManager
import android.os.Binder
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION
import androidx.media3.common.Player.EVENT_MEDIA_METADATA_CHANGED
import androidx.media3.common.Player.EVENT_POSITION_DISCONTINUITY
import androidx.media3.common.Player.EVENT_TIMELINE_CHANGED
import androidx.media3.common.Player.REPEAT_MODE_ALL
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Player.REPEAT_MODE_ONE
import androidx.media3.common.Player.STATE_ENDED
import androidx.media3.common.Player.STATE_IDLE
import androidx.media3.common.Timeline
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.PlaybackStats
import androidx.media3.exoplayer.analytics.PlaybackStatsListener
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import android.database.SQLException
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.ogg.OggExtractor
import timber.log.Timber
import androidx.media3.session.CommandButton
import androidx.core.app.NotificationManagerCompat
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import androidx.media3.session.SessionToken
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.utils.ResilientDns
import com.metrolist.innertube.models.SongItem
import com.metrolist.innertube.models.WatchEndpoint
import com.jtech.zemer.MainActivity
import com.jtech.zemer.R
import com.jtech.zemer.extensions.toast
import com.jtech.zemer.constants.AndroidAutoTargetPlaylistKey
import com.jtech.zemer.constants.AudioNormalizationKey
import com.jtech.zemer.constants.PlaybackMode
import com.jtech.zemer.constants.PlaybackModeKey
import com.jtech.zemer.constants.StreamSabrKey
import com.jtech.zemer.constants.StreamSabrWebRemixKey
import com.jtech.zemer.constants.StreamSabrVisionOSKey
import com.jtech.zemer.constants.StreamSabrTVHTML5Key
import com.jtech.zemer.playback.relay.RelayDataSourceFactory
import com.jtech.zemer.playback.relay.RelayDeviceId
import com.jtech.zemer.constants.AudioOffload
import com.jtech.zemer.constants.AudioQualityKey
import com.jtech.zemer.constants.AutoDownloadOnLikeKey
import com.jtech.zemer.constants.AutoLoadMoreKey
import com.jtech.zemer.constants.AutoSkipNextOnErrorKey
import com.jtech.zemer.constants.DisableLoadMoreWhenRepeatAllKey
import com.jtech.zemer.constants.HistoryDuration
import com.jtech.zemer.constants.MediaSessionConstants
import com.jtech.zemer.constants.MediaSessionConstants.CommandAddToTargetPlaylist
import com.jtech.zemer.constants.MediaSessionConstants.CommandToggleLike
import com.jtech.zemer.constants.MediaSessionConstants.CommandToggleRepeatMode
import com.jtech.zemer.constants.MediaSessionConstants.CommandToggleShuffle
import com.jtech.zemer.constants.MediaSessionConstants.CommandToggleStartRadio
import com.jtech.zemer.constants.PauseListenHistoryKey
import com.jtech.zemer.constants.PersistentQueueKey
import com.jtech.zemer.constants.StopMusicOnTaskClearKey
import com.jtech.zemer.constants.PlayerVolumeKey
import com.jtech.zemer.constants.RepeatModeKey
import com.jtech.zemer.constants.LyricsChainGenerationKey
import com.jtech.zemer.constants.SkipSilenceKey
import com.jtech.zemer.db.MusicDatabase
import com.jtech.zemer.db.entities.Event
import com.jtech.zemer.db.entities.FormatEntity
import com.jtech.zemer.db.entities.LyricsEntity
import com.jtech.zemer.di.DownloadCache
import com.jtech.zemer.di.PlayerCache
import com.jtech.zemer.extensions.SilentHandler
import com.jtech.zemer.extensions.collect
import com.jtech.zemer.extensions.collectLatest
import com.jtech.zemer.extensions.repeatModeContentDescriptionRes
import com.jtech.zemer.extensions.cookieHasSession
import com.jtech.zemer.extensions.currentMetadata
import com.jtech.zemer.extensions.findNextMediaItemById
import com.jtech.zemer.extensions.mediaItems
import com.jtech.zemer.extensions.metadata
import com.jtech.zemer.extensions.repeatModeIconRes
import com.jtech.zemer.extensions.shuffleIconRes
import com.jtech.zemer.extensions.setOffloadEnabled
import com.jtech.zemer.extensions.toMediaItem
import com.jtech.zemer.extensions.toPersistQueue
import com.jtech.zemer.extensions.toQueue
import com.jtech.zemer.extensions.toast
import com.jtech.zemer.lyrics.LyricsStore
import com.jtech.zemer.models.MediaMetadata
import com.jtech.zemer.models.PersistPlayerState
import com.jtech.zemer.models.PersistQueue
import com.jtech.zemer.models.toMediaMetadata
import com.jtech.zemer.playback.queues.EmptyQueue
import com.jtech.zemer.playback.queues.Queue
import com.jtech.zemer.playback.queues.StationQueue
import com.jtech.zemer.search.STATION_MAX_DRIFT_MS
import com.jtech.zemer.search.STATION_RETUNE_MIN_INTERVAL_MS
import com.jtech.zemer.search.StationResync
import com.jtech.zemer.search.StationSlotState
import com.jtech.zemer.search.stationResync
import com.jtech.zemer.search.stationRetuneDelayMs
import com.jtech.zemer.playback.queues.YouTubeQueue
import com.jtech.zemer.playback.queues.ZemerRadioQueue
import com.jtech.zemer.playback.queues.continuationItemsToAppend
import com.jtech.zemer.playback.queues.filterBlockedEpisodes
import com.jtech.zemer.sync.PodcastSyncLogic
import com.jtech.zemer.utils.ContentFilterState
import com.jtech.zemer.tracking.Tracker
import com.jtech.zemer.utils.CoilBitmapLoader
import com.jtech.zemer.utils.filterWhitelisted
import com.jtech.zemer.utils.NetworkConnectivityObserver
import com.jtech.zemer.utils.SyncUtils
import com.jtech.zemer.utils.YTPlayerUtils
import com.zemer.cipher.CipherDeobfuscator
import com.jtech.zemer.utils.dataStore
import com.jtech.zemer.utils.hasNotificationPermission
import com.jtech.zemer.widget.MusicWidget
import com.jtech.zemer.utils.enumPreference
import com.jtech.zemer.utils.enumPreferenceFlow
import com.jtech.zemer.utils.get
import com.jtech.zemer.utils.reportException
import com.jtech.zemer.yidscreen.YidScreenController
import com.jtech.zemer.yidscreen.YidScreenLink
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.FileNotFoundException
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.util.concurrent.Executor
import java.time.LocalDateTime
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import org.fcast.sender_sdk.*

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@AndroidEntryPoint
class MusicService :
    MediaLibraryService(),
    Player.Listener,
    PlaybackStatsListener.Callback {
    @Inject
    lateinit var databaseLazy: dagger.Lazy<MusicDatabase>
    val database: MusicDatabase
        get() = databaseLazy.get()

    @Inject
    lateinit var lyricsStore: LyricsStore

    @Inject
    lateinit var syncUtils: SyncUtils

    @Inject
    lateinit var downloadUtil: DownloadUtil

    @Inject
    lateinit var mediaLibrarySessionCallback: MediaLibrarySessionCallback

    @Inject
    lateinit var yidScreenLink: YidScreenLink
    private val yidScreenController by lazy { YidScreenController(this, yidScreenLink) }

    private var deviceDiscoverer: NsdDeviceDiscoverer? = null
    val discoveryHandler = FCastDiscoveryHandler()

    // The FCast native lib is downloaded on demand (not bundled). Lazy so it is built after the service's
    // base context is attached; its init applies the libraryOverride if a verified copy is already cached.
    val castLibLoader by lazy { CastNativeLibLoader(this) }

    // The cast control plane (auto-advance detectors + receiver reload + disconnect recovery), owned by
    // the (process-scoped) service so casting keeps advancing through its queue even after the UI Activity
    // is destroyed. Lazily built on first cast use; its init wires the detectors and the onDisconnect hook.
    val castController by lazy { CastController(this, scope) }

    // Orchestration for a user-initiated connect from the picker: stream resolve + click-time NSD
    // address re-resolve + awaiting the receiver's Connected/Disconnected outcome (see CastConnector).
    val castConnector by lazy { CastConnector(this) }

    // On-demand rebuild of the picker's device list (discovery burst + re-resolve + prune) — the SDK's
    // own discoverer never re-checks a device once found (see CastDeviceRefresher).
    val castDeviceRefresher by lazy { CastDeviceRefresher(this, discoveryHandler) }

    // The audio↔video rendition swap for the current item (the in-player Song/Video toggle). Service-
    // scoped like the cast control plane so its cast/block auto-revert works even with no UI bound.
    val videoModeController by lazy { VideoModeController(this, scope) }

    // Podcast-episode resume (persist position + seek back on the next open). Extracted from this service
    // so the resume policy lives in one place; no-ops for songs and while casting.
    private val episodePositionTracker by lazy {
        EpisodePositionTracker(player, scope, database) { discoveryHandler.isConnected }
    }

    // Adapts the real media3 Player to the reporter's PlaybackProbe seam (read-only; each member
    // returns exactly what the reporter read from the Player directly - the extraction is
    // behavior-preserving and lets the reporter's event/state machine be JVM-unit-tested with a fake).
    private val watchTimeProbe = object : PlaybackProbe {
        override val positionMs get() = player.currentPosition
        override val isPlaying get() = player.isPlaying
        override val playbackState get() = player.playbackState
        override val playWhenReady get() = player.playWhenReady
        override val currentMediaId get() = player.currentMediaItem?.mediaId
        override val hasCurrentMetadata get() = player.currentMediaItem?.metadata != null
        override val volume get() = player.volume
    }

    // The YouTube playback-stats session per DIRECT listen (playback ping at start + real watchtime
    // pings; music, video-songs and episodes alike). Never relay, never while casting.
    private val watchTimeReporter by lazy {
        WatchTimeReporter(
            probe = watchTimeProbe,
            scope = scope,
            isCasting = { discoveryHandler.isConnected },
            // Fail-safe on the unresolved (null) cold-start window: only DIRECT (relayModeNow == false)
            // may beacon. The spec's hard rule is "never in relay" — an unknown relay state must NOT
            // open a beaconing session (the factory resolves the flag synchronously before playback, so
            // DIRECT users still beacon their first track).
            isRelay = { relayModeNow != false },
            // The sync DataStore accessor must stay off the main thread (the documented exception).
            historyPaused = { withContext(Dispatchers.IO) { dataStore.get(PauseListenHistoryKey, false) } },
            fetchTracking = { videoId ->
                YTPlayerUtils.playerResponseForMetadata(videoId, null).getOrNull()?.playbackTracking
            },
            // A genuine OFFLINE listen the live session could not report is queued and re-pushed on
            // reconnect (additive; the live path is untouched — see DeferredStatsQueue).
            onOfflineListen = { deferredStatsQueue.enqueue(it) },
        )
    }

    // Single-threaded, off-main scope for the deferred-stats queue (file I/O + fire-and-forget beacons);
    // all queue access is confined here, mirroring the telemetry Tracker's dispatcher confinement.
    private val deferredStatsScope =
        CoroutineScope(Dispatchers.IO.limitedParallelism(1) + SupervisorJob())

    // Single-threaded, off-main scope for queue persistence. saveQueueToDisk() snapshots the player on
    // the caller (main) thread, but the Java-serialization + disk writes ran there too — on a small
    // heap / slow flash device that main-thread spike every 10s (the periodic save, over a now-larger
    // seed-first radio queue) stalls the UI and compounds GC pressure (issue #515). limitedParallelism(1)
    // serializes writes so the two files (queue + player state) can never be written concurrently —
    // which is why the teardown write must go THROUGH this scope too (join), never inline beside it.
    private val queuePersistScope =
        CoroutineScope(Dispatchers.IO.limitedParallelism(1) + SupervisorJob())

    // Content signature of the last-persisted queue (see QueuePersist). The heavy queue
    // file is re-serialized only when its content changes; the tiny player-state file carries
    // position on every save, and restore seeks from THAT file, not the queue file. Touched only from
    // saveQueueToDisk on the caller (main) thread. (Trade-off: the signature is recorded before the
    // async write runs, so if that write fails (reported, not retried) and no further change or clean
    // teardown follows, the queue file stays one edit stale — a graceful resume-an-older-queue
    // degradation, never a crash; teardown and the next edit both heal it.)
    private var lastPersistedQueueSignature: String? = null
    private var lastPersistedPlayerState: PersistPlayerState? = null

    // The offline/cached-play recovery queue: captures listens the live watch-time session drops (no
    // network → no tracking URLs) and re-pushes them as a deferred stats session on reconnect. JSONL
    // under filesDir (no Room), reusing TrackingQueue + FlushSchedule.
    private val deferredStatsQueue by lazy {
        DeferredStatsQueue(
            file = java.io.File(filesDir, "deferred-stats.jsonl"),
            scope = deferredStatsScope,
            isConnected = { isNetworkConnected.value },
            push = { record ->
                pushDeferredStats(
                    record = record,
                    fetchTracking = { videoId ->
                        YTPlayerUtils.playerResponseForMetadata(videoId, null).getOrNull()?.playbackTracking
                    },
                    cpn = YouTube.generateCpn(),
                    sendPlayback = { url, cpn, cmt ->
                        YouTube.registerPlayback(playbackTracking = url, cpn = cpn, cmt = cmt, final = false)
                            .beaconStatus()
                    },
                    sendWatchtime = { url, cpn, rec ->
                        YouTube.registerWatchtime(
                            watchtimeTracking = url, cpn = cpn,
                            st = rec.st, et = rec.et, cmt = rec.cmt, rt = rec.rt, final = true,
                        ).beaconStatus()
                    },
                )
            },
        )
    }

    // The beacon HTTP status, whether the call succeeded (2xx — the InnerTube client is expectSuccess,
    // so only 2xx returns normally) or threw on a non-2xx (a ResponseException carries the real status,
    // e.g. a 400 that must classify as DROP, not the null-shaped RETRY a bare getOrNull would yield).
    private fun Result<io.ktor.client.statement.HttpResponse>.beaconStatus(): Int? = fold(
        onSuccess = { it.status.value },
        onFailure = { (it as? io.ktor.client.plugins.ResponseException)?.response?.status?.value },
    )

    private lateinit var audioManager: AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var lastAudioFocusState = AudioManager.AUDIOFOCUS_NONE
    private var wasPlayingBeforeAudioFocusLoss = false
    private var hasAudioFocus = false

    // Service-lifetime scope. Also used by the cast picker to launch connects: an Activity-bound scope
    // would be cancelled by onStop mid-connect, stranding the picker's spinner and skipping the
    // timeout abort (CastConnector's TIMED_OUT handler.disconnect()).
    val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var startRadioJob: Job? = null
    private val binder = MusicBinder()

    private lateinit var connectivityManager: ConnectivityManager
    lateinit var connectivityObserver: NetworkConnectivityObserver
    val waitingForNetworkConnection = MutableStateFlow(false)
    // Non-private so VideoModeController (same package) can gate the streaming Song/Video toggle on it
    // (a SELF/COUNTERPART rendition streams — never offer it offline; a downloaded muxed LOCAL file is
    // the only offline video path). Updated by the connectivityObserver collector in onCreate.
    val isNetworkConnected = MutableStateFlow(false)

    private val audioQualityFlow = enumPreferenceFlow(
        this,
        AudioQualityKey,
        com.jtech.zemer.constants.AudioQuality.AUTO
    )
    private var audioQuality = com.jtech.zemer.constants.AudioQuality.AUTO

    private var currentQueue: Queue = EmptyQueue
        set(value) {
            field = value
            // Broadcast semantics ride on the queue TYPE: the session player mask strips the
            // skip/seek commands for every controller surface (notification, Auto, Bluetooth), and
            // the flag drives the in-app transport gating via PlayerConnection.
            val station = value is StationQueue
            isStationBroadcast.value = station
            if (::sessionPlayer.isInitialized && sessionPlayer.maskTransportForStation != station) {
                sessionPlayer.maskTransportForStation = station
                // Push the changed command set to every connected controller - media3 caches them.
                sessionPlayer.notifyStationMaskChanged()
            }
        }

    /** True while a Zemer Station broadcast is the active queue (see [StationQueue]). */
    val isStationBroadcast = MutableStateFlow(false)
    var queueTitle: String? = null

    val currentMediaMetadata = MutableStateFlow<com.jtech.zemer.models.MediaMetadata?>(null)
    val currentSong =
        currentMediaMetadata
            .flatMapLatest { mediaMetadata ->
                database.song(mediaMetadata?.id)
            }.stateIn(scope, SharingStarted.Lazily, null)
    private val currentFormat =
        currentMediaMetadata.flatMapLatest { mediaMetadata ->
            database.format(mediaMetadata?.id)
        }

    val playerVolume = MutableStateFlow(dataStore.get(PlayerVolumeKey, 1f).coerceIn(0f, 1f))

    lateinit var sleepTimer: SleepTimer

    @Inject
    @PlayerCache
    lateinit var playerCache: SimpleCache

    @Inject
    @DownloadCache
    lateinit var downloadCache: SimpleCache

    lateinit var player: ExoPlayer
    private lateinit var mediaSession: MediaLibrarySession
    lateinit var sessionPlayer: CastAwarePlayer
        private set

    private var isAudioEffectSessionOpened = false
    private var loudnessEnhancer: LoudnessEnhancer? = null

    // Audio session whose effect engine refused the enhancer: normalization stays off for it instead of
    // recreating (and failing) on every track.
    private var loudnessUnsupportedSessionId = C.AUDIO_SESSION_ID_UNSET

    private val corruptMediaRetry = CorruptMediaRetry()

    private var lastPlaybackSpeed = 1.0f
    // Tracks whether the item that just finished was a podcast episode, so episode playback speed can be
    // reset ONLY when leaving an episode — never on an ordinary music-to-music transition (which would
    // wipe a tempo the user set via the player's Tempo & Pitch dialog).
    private var previousItemWasEpisode = false

    // MIME of the resolved stream per mediaId, populated by resolveStreamUrl — the cast receiver needs
    // the real container (webm/opus vs mp4), not the local decoder's (often-null) output format.
    private val songMimeCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun streamContentType(mediaId: String): String = songMimeCache[mediaId] ?: "audio/mp4"

    /**
     * Stage 2 of the cast-403 fix: the receiver fetches googlevideo *through the phone*, so the
     * fetching network identity equals the minting one by construction (googlevideo binds stream URLs
     * to the minter's address and 403s other identities past the first free MiB — receivers behind
     * CGNAT IPv4 or on a different v6 prefix can never fetch our URLs directly). The resolver runs on
     * relay worker threads, never the main thread, so blocking on the resolve is fine.
     */
    val castStreamRelay = CastStreamRelay { mediaId, forceRefresh ->
        if (forceRefresh) invalidateStreamCache(mediaId)
        runBlocking { resolveStreamUrl(mediaId) }?.let { RelayUpstream(it, streamContentType(mediaId)) }
    }

    // lazy: a Service has no Context until attachBaseContext, and stopping the relay on a session that
    // never acquired must not eagerly construct the system-service locks just to no-op release them.
    private val castSessionLocks by lazy { CastSessionLocks(this) }

    /**
     * The URL the cast receiver should be handed for [mediaId]: the relay URL when the relay can
     * serve, else [rawUrl] (direct googlevideo — Stage 1's error-recovery ladder still backs that up).
     * Runs the relay's socket bind + route probe on IO.
     */
    suspend fun relayedStreamUrl(mediaId: String, rawUrl: String): String = withContext(Dispatchers.IO) {
        val relayed = runCatching { castStreamRelay.urlFor(mediaId) }
            .onFailure { reportException(it, "Cast relay URL") }
            .getOrNull()
        if (relayed != null) {
            castSessionLocks.acquire()
            relayed
        } else {
            Timber.tag("CastRelay").w("Relay unavailable — handing the receiver the direct URL for %s", mediaId)
            rawUrl
        }
    }

    /** Tears down the relay + its Wi-Fi/CPU locks; called when a cast session is truly over. */
    fun stopCastRelay() {
        castStreamRelay.stop()
        castSessionLocks.release()
    }

    /** Cast-lib state for the picker UI (downloading / failed / ready); the native lib isn't bundled. */
    val castLibState get() = castLibLoader.state

    /**
     * Start NSD discovery if the FCast native lib is already present — never downloads it (that needs
     * explicit consent via [downloadCastLib]; the lib is ~5 MB and not bundled). No-op until ready, and
     * idempotent: sender-sdk 0.4.0's NsdDeviceDiscoverer has no stop API, so discovery then runs until
     * the process dies.
     */
    fun startDiscovery() {
        if (deviceDiscoverer == null && castLibLoader.isReady) {
            deviceDiscoverer = NsdDeviceDiscoverer(this, discoveryHandler)
        }
    }

    /**
     * User-consented one-time download of the FCast native lib (not bundled, to save ~5 MB). Download
     * only — discovery is started separately by [startDiscovery] when the picker is open and ready, so
     * consenting from Settings doesn't kick off background NSD discovery. Progress/failure via
     * [castLibState]; safe to call repeatedly (no-op when ready or already downloading).
     */
    fun downloadCastLib() {
        if (castLibLoader.isReady || castLibState.value is CastLibState.Downloading) return
        scope.launch { withContext(Dispatchers.IO) { castLibLoader.ensure() } }
    }

    val currentStreamUrl: String?
        get() = player.currentMediaItem?.mediaId?.let { id ->
            songUrlCache[id]?.takeIf { it.second > System.currentTimeMillis() }?.first
        }

    // The cast receiver needs the real container MIME (populated by resolveStreamUrl). Do NOT fall back
    // to player.audioFormat.sampleMimeType — that is the decoder's codec MIME (e.g. audio/mp4a-latm,
    // audio/opus), the wrong granularity for a container, which makes the receiver reject the stream.
    // Delegates to streamContentType so the cache lookup + default container MIME live in one place.
    val currentContentType: String?
        get() = player.currentMediaItem?.mediaId?.let { streamContentType(it) }

    private val errorSkipGuard = ErrorSkipGuard()

    // Playback's stream URL cache (DownloadUtil.sharedUrlCache); downloads never read or write it.
    private val songUrlCache get() = DownloadUtil.sharedUrlCache

    override fun onCreate() {
        super.onCreate()
        // The SABR spool dir (disk-backed reassembly buffers + the persistent replay cache) — idempotent.
        com.jtech.zemer.playback.sabr.SabrSpool.init(cacheDir)
        // Cast discovery is started lazily by startDiscovery() the first time the user opens the cast
        // picker — not here — so we don't run NSD discovery on every launch.
        // Media3's MediaLibraryService handles foreground notification automatically
        setMediaNotificationProvider(
            ForegroundSafeNotificationProvider(
                DefaultMediaNotificationProvider(
                    this,
                    { NOTIFICATION_ID },
                    CHANNEL_ID,
                    R.string.music_player
                )
                    .apply {
                        setSmallIcon(R.drawable.small_icon)
                    },
            ),
        )
        player =
            ExoPlayer
                .Builder(this)
                .setMediaSourceFactory(createMediaSourceFactory())
                .setRenderersFactory(createRenderersFactory())
                .setLoadControl(
                    // media3 1.8.0 defaults, except start playback once ~750ms is buffered (vs the
                    // 1000ms default) so the first audio is audible sooner. Min/max (50_000) and
                    // after-rebuffer (2_000) are left at the actual media3 1.8.0 defaults, so
                    // buffering/rebuffer recovery is unchanged (no stutter regression). Video-mode
                    // stutter is handled by the rebuffer guard (quality downgrade), NOT by widening
                    // this shared buffer — which would regress audio/RELAY rebuffer latency.
                    DefaultLoadControl
                        .Builder()
                        .setBufferDurationsMs(50_000, 50_000, 750, 2_000)
                        .build(),
                )
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    false,
                ).setSeekBackIncrementMs(5000)
                .setSeekForwardIncrementMs(5000)
                .build()
                .apply {
                    addListener(this@MusicService)
                    sleepTimer = SleepTimer(scope, this@MusicService)
                    addListener(sleepTimer)
                    addAnalyticsListener(PlaybackStatsListener(false, this@MusicService))
                    setOffloadEnabled(dataStore.get(AudioOffload, false))
                }

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        setupAudioFocusRequest()

        mediaLibrarySessionCallback.apply {
            toggleLike = ::toggleLike
            toggleStartRadio = ::toggleStartRadio
            toggleLibrary = ::toggleLibrary
            addToTargetPlaylist = ::addToTargetPlaylist
        }
        sessionPlayer = CastAwarePlayer(player, discoveryHandler, scope)
        mediaSession =
            MediaLibrarySession
                .Builder(this, sessionPlayer, mediaLibrarySessionCallback)
                .setSessionActivity(
                    PendingIntent.getActivity(
                        this,
                        0,
                        Intent(this, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE,
                    ),
                ).setBitmapLoader(CoilBitmapLoader(this, scope))
                .build()
        player.repeatMode = dataStore.get(RepeatModeKey, REPEAT_MODE_OFF)

        // Keep a connected controller so that notification works (deferred to avoid blocking)
        val sessionToken = SessionToken(this, ComponentName(this, MusicService::class.java))
        scope.launch(Dispatchers.Default) {
            try {
                MediaController.Builder(this@MusicService, sessionToken).buildAsync().get()
            } catch (e: Exception) {
            }
        }

        connectivityManager = getSystemService<ConnectivityManager>()
            ?: throw IllegalStateException("ConnectivityManager not available on this device")
        connectivityObserver = NetworkConnectivityObserver(this)

        // Initialize audioQuality from preference
        scope.launch {
            audioQualityFlow.collect { quality ->
                audioQuality = quality
            }
        }

        // Mirror the RELAY playback-mode flag into a synchronous field read by the data-source dispatcher.
        // DIRECT (every normal user) is the seed and the default, so the relay path is inert until a user
        // explicitly opts in; this collector only ever flips the one boolean.
        scope.launch {
            enumPreferenceFlow(this@MusicService, PlaybackModeKey, PlaybackMode.DIRECT).collect {
                relayModeNow = it == PlaybackMode.RELAY
                // Close the cold-start race: if relay resolves AFTER the first track's metadata event
                // already fired, persist the current song now so an immediate like/history write finds
                // its row. Idempotent (guarded by lastRelayPersistedId); a no-op in DIRECT.
                if (relayModeNow == true) persistRelaySongIfNeeded(currentMediaMetadata.value)
            }
        }
        // Mirror StreamSabrKey the same way, so VideoModeController can read "SABR mode?" synchronously
        // on the main thread (a user's video toggle) without a blocking DataStore read. Default off.
        scope.launch {
            dataStore.data.map { it[StreamSabrKey] ?: false }.distinctUntilChanged().collect {
                sabrModeNow = it
            }
        }
        scope.launch {
            dataStore.data.map { it[AutoSkipNextOnErrorKey] ?: false }.distinctUntilChanged().collect {
                autoSkipOnErrorNow = it
            }
        }

        // Keep YTPlayerUtils in sync with the stream source toggles
        scope.launch {
            dataStore.data.collect { prefs ->
                val disabled = mutableSetOf<String>()
                if (prefs[com.jtech.zemer.constants.StreamSourceWebRemixKey] == false) disabled += "WEB_REMIX"
                if (prefs[com.jtech.zemer.constants.StreamSourceTVHTML5Key]   == false) disabled += setOf("TVHTML5", "TVHTML5_SIMPLY")
                if (prefs[com.jtech.zemer.constants.StreamSourceVisionOSKey]  == false) disabled += "VISIONOS"
                if (prefs[com.jtech.zemer.constants.StreamSourceWebCreatorKey] == false) disabled += "WEB_CREATOR"
                YTPlayerUtils.disabledStreamClients = disabled
            }
        }

        scope.launch {
            connectivityObserver.networkStatus.collect { isConnected ->
                val reconnected = isConnected && !isNetworkConnected.value
                isNetworkConnected.value = isConnected
                // Flush any offline listens queued while disconnected, the moment the network returns.
                if (reconnected) deferredStatsQueue.onFlushTrigger()
                if (isConnected && waitingForNetworkConnection.value) {
                    // Simple auto-play logic like OuterTune
                    waitingForNetworkConnection.value = false
                    if (player.currentMediaItem != null && player.playWhenReady) {
                        player.prepare()
                        player.play()
                    }
                }
            }
        }

        playerVolume.collectLatest(scope) {
            player.volume = it
        }

        playerVolume.debounce(1000).collect(scope) { volume ->
            dataStore.edit { settings ->
                settings[PlayerVolumeKey] = volume
            }
        }

        currentSong.debounce(1000).collect(scope) { song ->
            updateNotification()
            updateWidget()
        }

        // The widget otherwise repaints only from local-player callbacks, which are silent while casting
        // (the local player stays paused): repaint on remote connect/play/pause edges so its icon always
        // matches what a tap will do, and run the seek-bar ticker off the remote clock while it plays.
        combine(
            discoveryHandler.remoteConnectionState,
            discoveryHandler.remotePlaybackState,
        ) { _, state -> discoveryHandler.isConnected && CastPlayback.isPlaying(state) }
            .distinctUntilChanged()
            // Skip the initial not-casting emission: repainting at service start would flash an empty
            // widget before the restored queue's metadata lands. Cast edges all come later.
            .drop(1)
            .collect(scope) { remotePlaying ->
                if (remotePlaying) startWidgetTicker() else updateWidget()
            }

        // Data-only cache refresh (no schema change), once per lyrics chain generation: when the chain learns
        // new sources or new sync, the rows it could improve (not found, auto-cached plain) are dropped so
        // those songs walk the chain again when next opened. Synced, manual and legacy rows are kept.
        scope.launch {
            if ((dataStore.data.first()[LyricsChainGenerationKey] ?: 0) < LyricsEntity.CHAIN_GENERATION) {
                database.query { purgeRefreshableLyrics() }
                dataStore.edit { it[LyricsChainGenerationKey] = LyricsEntity.CHAIN_GENERATION }
            }
        }

        currentMediaMetadata.distinctUntilChangedBy { it?.id }.collectLatest(scope) { mediaMetadata ->
            // Lyrics PREFETCH: warm the cache for this song and the next one on every track start, pane open or
            // not, so opening the pane later is instant. The cache decision, the chain and the row policy are
            // LyricsStore's (one path with the lyrics screen and Refetch); it also skips episodes. A short
            // deferral keeps the chain off the first seconds of the stream resolution (a coarse yield, not a
            // readiness gate: a slow or failing resolve must not hold the lyrics back); collectLatest cancels a
            // pending prefetch when the track changes first (a fast skip costs nothing).
            if (mediaMetadata == null) return@collectLatest
            delay(LYRICS_PREFETCH_DELAY_MS)
            val next = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { player.getMediaItemAt(it).metadata }
            lyricsStore.prefetch(mediaMetadata, next, isNetworkConnected.value)
        }

        dataStore.data
            .map { it[SkipSilenceKey] ?: true }
            .distinctUntilChanged()
            .collectLatest(scope) {
                player.skipSilenceEnabled = it
            }

        combine(
            currentFormat,
            dataStore.data
                .map { it[AudioNormalizationKey] ?: true }
                .distinctUntilChanged(),
        ) { format, normalizeAudio ->
            format to normalizeAudio
        }.collectLatest(scope) { (format, normalizeAudio) -> setupLoudnessEnhancer()}

        // Observe authentication state changes to keep MusicService in sync
        scope.launch {
            dataStore.data
                .map { it[com.jtech.zemer.constants.InnerTubeCookieKey] }
                .distinctUntilChanged()
                .collect { cookie ->
                    // Update YouTube auth context in MusicService when it changes
                    YouTube.cookie = cookie

                    // Clear stream cache when auth changes to force fresh URLs with new auth
                    songUrlCache.clear()
                    // Keep the cast-MIME cache in lockstep with the URL cache it's populated alongside.
                    songMimeCache.clear()

                    // Log authentication state change for debugging
                    val isLoggedIn = cookie.cookieHasSession()
                    android.util.Log.d("MusicService", "Auth state changed: isLoggedIn=$isLoggedIn")
                }
        }

        if (dataStore.get(PersistentQueueKey, true)) {
            // AtomicFile.openRead pairs with the atomic writer: it recovers the previous good file
            // if a write was interrupted. A restore FAILURE is reported (silent queue loss was
            // invisible — the one signal for every corruption/incompatibility bug in this path);
            // only a missing file (fresh install / first run) is expected and stays quiet.
            runCatching {
                ObjectInputStream(AtomicFile(filesDir.resolve(PERSISTENT_QUEUE_FILE)).openRead()).use { ois ->
                    ois.readObject() as PersistQueue
                }
            }.onSuccess { queue ->
                // Convert back to proper queue type
                val restoredQueue = queue.toQueue()
                // The restore is asynchronous: a resume-shortcut command that arrives before it lands
                // parks on this flag (resumePlayback) instead of racing a timer.
                queueRestoreInFlight = true
                playQueue(
                    queue = restoredQueue,
                    playWhenReady = false,
                    onLoaded = ::onQueueRestored,
                )
            }.onFailure {
                discardUnreadablePersistFile(PERSISTENT_QUEUE_FILE, it)
            }

            // Restore player state
            runCatching {
                ObjectInputStream(AtomicFile(filesDir.resolve(PERSISTENT_PLAYER_STATE_FILE)).openRead()).use { ois ->
                    ois.readObject() as PersistPlayerState
                }
            }.onSuccess { playerState ->
                // Restore player settings after queue is loaded
                scope.launch {
                    delay(1000) // Wait for queue to be loaded
                    player.repeatMode = playerState.repeatMode
                    player.shuffleModeEnabled = playerState.shuffleModeEnabled
                    player.volume = playerState.volume

                    // Restore position if it's still valid
                    if (playerState.currentMediaItemIndex < player.mediaItemCount) {
                        player.seekTo(playerState.currentMediaItemIndex, playerState.currentPosition)
                    }
                }
            }.onFailure {
                discardUnreadablePersistFile(PERSISTENT_PLAYER_STATE_FILE, it)
            }
        }

        yidScreenController.start()

        // Save queue periodically to prevent queue loss from crash or force kill
        scope.launch {
            while (isActive) {
                delay(30.seconds)
                if (dataStore.get(PersistentQueueKey, true)) {
                    saveQueueToDisk()
                }
            }
        }

        // Save queue more frequently when playing to ensure state is preserved
        scope.launch {
            while (isActive) {
                delay(10.seconds)
                if (dataStore.get(PersistentQueueKey, true) && player.isPlaying) {
                    saveQueueToDisk()
                }
            }
        }
    }

    private fun setupAudioFocusRequest() {
        audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener { focusChange ->
                handleAudioFocusChange(focusChange)
            }
            .setAcceptsDelayedFocusGain(true)
            .build()
    }

    private fun handleAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true

                if (wasPlayingBeforeAudioFocusLoss) {
                    player.play()
                    wasPlayingBeforeAudioFocusLoss = false
                }

                player.volume = playerVolume.value

                lastAudioFocusState = focusChange
            }

            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                wasPlayingBeforeAudioFocusLoss = false

                if (player.isPlaying) {
                    player.pause()
                }

                abandonAudioFocus()

                lastAudioFocusState = focusChange
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasAudioFocus = false
                wasPlayingBeforeAudioFocusLoss = player.isPlaying

                if (player.isPlaying) {
                    player.pause()
                }

                lastAudioFocusState = focusChange
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {

                hasAudioFocus = false

                wasPlayingBeforeAudioFocusLoss = player.isPlaying

                if (player.isPlaying) {
                    player.volume = (playerVolume.value * 0.2f)
                }

                lastAudioFocusState = focusChange
            }

            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT -> {

                hasAudioFocus = true

                if (wasPlayingBeforeAudioFocusLoss) {
                    player.play()
                    wasPlayingBeforeAudioFocusLoss = false
                }

                player.volume = playerVolume.value

                lastAudioFocusState = focusChange
            }

            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK -> {
                hasAudioFocus = true

                player.volume = playerVolume.value

                lastAudioFocusState = focusChange
            }
        }
    }

    private fun requestAudioFocus(): Boolean {
        if (hasAudioFocus) return true

        audioFocusRequest?.let { request ->
            val result = audioManager.requestAudioFocus(request)
            hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            return hasAudioFocus
        }
        return false
    }

    private fun abandonAudioFocus() {
        // Abandon the request regardless of hasAudioFocus. The AUDIOFOCUS_LOSS branch
        // clears the flag before calling this, so a guard on hasAudioFocus would skip the actual
        // abandon and leak the request + listener for the service's life. Abandoning a request we do
        // not hold is a harmless no-op on the framework side.
        audioFocusRequest?.let { request ->
            audioManager.abandonAudioFocusRequest(request)
        }
        hasAudioFocus = false
    }

    private fun waitOnNetworkError() {
        waitingForNetworkConnection.value = true
    }

    /**
     * Skips to the next item after an error, or pauses (returning false) at the end of the queue or once
     * [errorSkipGuard] stops a run of failures, so the user has to act. [played]: the failed track played first.
     */
    private fun skipOnError(played: Boolean = false): Boolean {
        val nextWindowIndex = player.nextMediaItemIndex
        if (errorSkipGuard.shouldSkip(played) && nextWindowIndex != C.INDEX_UNSET) {
            player.seekTo(nextWindowIndex, C.TIME_UNSET)
            player.prepare()
            player.play()
            return true
        }

        player.pause()
        errorSkipGuard.reset()
        return false
    }

    private fun stopOnError() {
        player.pause()
    }

    private var widgetTickerJob: Job? = null

    /** The playing state the widget should render — the receiver's while casting, else the local player's. */
    private fun widgetIsPlaying(): Boolean =
        if (discoveryHandler.isConnected) discoveryHandler.isRemotePlaying() else player.isPlaying

    private fun updateWidget() {
        scope.launch {
            // While casting the local player is deliberately paused and its clock frozen, so render the
            // remote state/clock instead — otherwise the widget's icon contradicts what a tap does
            // (its ACTION_PLAY_PAUSE routes to the receiver).
            val casting = discoveryHandler.isConnected
            val metadata = currentMediaMetadata.value
            val isPlaying = widgetIsPlaying()
            val title = metadata?.title ?: getString(R.string.app_name)
            val artist = metadata?.artists?.joinToString(", ") { it.name } ?: ""
            val albumArtUrl = metadata?.thumbnailUrl
            val positionMs =
                (if (casting) CastPlayback.remoteSecondsToMs(discoveryHandler.interpolatedRemoteTimeSec()) else player.currentPosition)
                    .coerceAtLeast(0L)
            val durationMs =
                (if (casting) CastPlayback.remoteSecondsToMs(discoveryHandler.remoteDuration.value) else player.duration)
                    .takeIf { it > 0L } ?: 0L

            MusicWidget.updateWidget(
                context = this@MusicService,
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                albumArtUrl = albumArtUrl,
                positionMs = positionMs,
                durationMs = durationMs,
            )
        }
    }

    /** While playing, refresh the widget's seek bar/time once a second. Self-stops when paused. */
    private fun startWidgetTicker() {
        if (widgetTickerJob?.isActive == true) return
        widgetTickerJob = scope.launch {
            // Only spin the per-second ticker when a widget is actually placed — checked once per
            // playback session rather than every tick, so users with no widget pay nothing.
            if (!MusicWidget.hasPlacedWidget(this@MusicService)) return@launch
            while (isActive && widgetIsPlaying()) {
                updateWidget()
                delay(1000)
            }
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
            startWidgetTicker()
        } else {
            updateWidget()
        }
        episodePositionTracker.onIsPlayingChanged(isPlaying)
        watchTimeReporter.onIsPlayingChanged(isPlaying)
        errorSkipGuard.onPlaying(isPlaying)
    }

    private fun updateNotification() {
        mediaSession.setCustomLayout(
            listOf(
                CommandButton
                    .Builder()
                    .setDisplayName(
                        getString(
                            // isSavedForPlayer, not `liked`: an episode's saved state is inLibrary
                            // (what toggleLike() flips for episodes) — reading `liked` left the
                            // notification heart permanently empty for saved episodes.
                            if (currentSong.value?.song?.isSavedForPlayer ==
                                true
                            ) {
                                R.string.action_remove_like
                            } else {
                                R.string.action_like
                            },
                        ),
                    )
                    .setIconResId(if (currentSong.value?.song?.isSavedForPlayer == true) R.drawable.favorite else R.drawable.favorite_border)
                    .setSessionCommand(CommandToggleLike)
                    .setEnabled(currentSong.value != null)
                    .build(),
                CommandButton
                    .Builder()
                    .setDisplayName(
                        getString(
                            repeatModeContentDescriptionRes(player.repeatMode),
                        ),
                    ).setIconResId(repeatModeIconRes(player.repeatMode))
                    .setSessionCommand(CommandToggleRepeatMode)
                    // A broadcast has no repeat/shuffle/personal-radio: the buttons disable while a
                    // station plays (updateNotification re-runs whenever the current song changes).
                    .setEnabled(currentQueue !is StationQueue)
                    .build(),
                CommandButton
                    .Builder()
                    .setDisplayName(getString(if (player.shuffleModeEnabled) R.string.action_shuffle_off else R.string.action_shuffle_on))
                    .setIconResId(shuffleIconRes(player.shuffleModeEnabled))
                    .setSessionCommand(CommandToggleShuffle)
                    .setEnabled(currentQueue !is StationQueue)
                    .build(),
                CommandButton.Builder()
                    .setDisplayName(getString(R.string.start_radio))
                    .setIconResId(R.drawable.radio)
                    .setSessionCommand(CommandToggleStartRadio)
                    // Disabled for episodes too: an episode must never seed music radio (the
                    // ListQueue.episode rule) — startRadioSeamlessly() also early-returns.
                    .setEnabled(
                        currentSong.value != null &&
                            currentSong.value?.song?.isEpisode != true &&
                            currentQueue !is StationQueue,
                    )
                    .build(),
                CommandButton.Builder()
                    .setDisplayName(getString(R.string.android_auto_target_playlist))
                    .setIconResId(R.drawable.playlist_add)
                    .setSessionCommand(CommandAddToTargetPlaylist)
                    .setEnabled(currentSong.value != null)
                    .build(),
            ),
        )
    }

    private suspend fun recoverSong(
        mediaId: String,
        playbackData: YTPlayerUtils.PlaybackData? = null
    ) {
        val song = database.song(mediaId).first()
        val mediaMetadata = withContext(Dispatchers.Main) {
            player.findNextMediaItemById(mediaId)?.metadata
        } ?: return
        val duration = song?.song?.duration?.takeIf { it != -1 }
            ?: mediaMetadata.duration.takeIf { it != -1 }
            ?: (playbackData?.videoDetails ?: YTPlayerUtils.playerResponseForMetadata(mediaId)
                .getOrNull()?.videoDetails)?.lengthSeconds?.toInt()
            ?: -1
        database.query {
            if (song == null) insert(mediaMetadata.copy(duration = duration))
            else if (song.song.duration == -1) update(song.song.copy(duration = duration))
        }
        // Episodes never enter the music discovery rows — don't run the related-songs pipeline for
        // them (it would plant music recommendations keyed on an episode id, plus a wasted round trip).
        if (mediaMetadata.isEpisode) return
        if (!database.hasRelatedSongs(mediaId)) {
            val nextResult = YouTube.next(WatchEndpoint(videoId = mediaId)).getOrNull()
            // Video mode: passively fold in any song→video counterpart the response carries (free — this
            // next() already runs for related songs). Empty for the common wrapper-less response.
            nextResult?.counterparts?.let { videoModeController.recordCounterparts(it) }
            val relatedEndpoint = nextResult?.relatedEndpoint ?: return
            val relatedPage = YouTube.related(relatedEndpoint).getOrNull() ?: return
            val filteredSongs = relatedPage.songs.filterWhitelisted(database).filterIsInstance<SongItem>()
            database.query { insertRelatedSongs(mediaId, filteredSongs.map(SongItem::toMediaMetadata)) }
        }
    }

    /**
     * The playback-side Block Podcasts gate (shared decision: [PodcastSyncLogic.podcastCategoryAllowed]).
     * [ContentFilterState] is seeded from DataStore at startup and kept live by App's collector, so a
     * blocked user is enforced from the first restored queue on — no episode may enter the player from
     * ANY path (tap, restore, play-next, continuation) while blocked.
     */
    private fun podcastsBlocked(): Boolean = ContentFilterState.current.let {
        !PodcastSyncLogic.podcastCategoryAllowed(it.filtersEnabled, it.blockPodcasts)
    }

    fun playQueue(
        queue: Queue,
        playWhenReady: Boolean = true,
        onLoaded: (() -> Unit)? = null,
    ) {
        val previousQueue = currentQueue
        stationWaitJob?.cancel()
        currentQueue = queue
        queueTitle = null
        player.shuffleModeEnabled = false
        // A broadcast has exactly one order and no looping: a persisted REPEAT_ONE would otherwise
        // trap the station on a single slot (the repeat transition reason skips the runway top-up).
        if (queue is StationQueue) player.repeatMode = REPEAT_MODE_OFF
        // Tracking: the tapped/preloaded item is always user-chosen context for this queue.
        Tracker.playSources.onQueueStarted(queue.playSource, listOfNotNull(queue.preloadItem?.id))
        // A blocked-podcasts user's episode tap/restore never reaches the player.
        queue.preloadItem?.takeUnless { podcastsBlocked() && it.isEpisode }?.let { preloadItem ->
            player.setMediaItem(preloadItem.toMediaItem())
            player.prepare()
            // While casting, the receiver is the one that plays: onMediaItemTransition() (via
            // CastController) pauses local and triggers the remote load. Never let local playback
            // start on top of it.
            player.playWhenReady = CastPlayback.shouldStartLocalPlayback(playWhenReady, discoveryHandler.isConnected)
        }
        scope.launch(SilentHandler) {
            try {
                val initialStatus =
                    try {
                        withContext(Dispatchers.IO) {
                            queue.getInitialStatus()
                                .filterBlockedPodcasts(podcastsBlocked())
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // A failed fetch must never be silent. Without a preload nothing plays: tell the
                        // user and hand auto-continuation back to the queue that was playing (its player
                        // items are untouched — only the pointer was swapped). With a preload the tapped
                        // song IS playing but the radio fill failed: say so (a one-song queue reads as
                        // broken) and KEEP this queue — its nextPage retries the seed page on a later
                        // transition, so the radio can still start once the network recovers.
                        reportException(e)
                        if (currentQueue === queue) {
                            if (queue.preloadItem == null) currentQueue = previousQueue
                            onStartRadioFailed()
                        }
                        return@launch
                    }
                // Tracking: initial items keep the queue's source when they are the chosen context
                // (album/playlist tracks); a radio queue's fill beyond the tapped song reports "radio".
                // Guarded: a slow-loading queue the user already replaced must not register its items
                // over the newer queue's registrations.
                if (currentQueue === queue) {
                    initialStatus.items.map { it.mediaId }.let { ids ->
                        if (queue.initialItemsAreContext) {
                            Tracker.playSources.registerContext(queue.playSource, ids)
                        } else {
                            Tracker.playSources.registerRadio(ids)
                        }
                    }
                }
                if (queue.preloadItem != null && player.playbackState == STATE_IDLE) return@launch
                if (initialStatus.title != null) {
                    queueTitle = initialStatus.title
                }
                if (initialStatus.items.isEmpty()) return@launch
                if (queue.preloadItem != null) {
                    player.addMediaItems(
                        0,
                        initialStatus.items.subList(0, initialStatus.mediaItemIndex)
                    )
                    player.addMediaItems(
                        initialStatus.items.subList(
                            initialStatus.mediaItemIndex + 1,
                            initialStatus.items.size
                        )
                    )
                } else {
                    player.setMediaItems(
                        initialStatus.items,
                        if (initialStatus.mediaItemIndex >
                            0
                        ) {
                            initialStatus.mediaItemIndex
                        } else {
                            0
                        },
                        initialStatus.position,
                    )
                    player.prepare()
                    // Same cast guard as the preload branch above.
                    player.playWhenReady = CastPlayback.shouldStartLocalPlayback(playWhenReady, discoveryHandler.isConnected)
                }
            } finally {
                // Fires on every exit (success, a failed fetch, an empty queue) so a caller
                // waiting on this load - the resume shortcut's parked command - always hears back.
                if (isActive) onLoaded?.invoke()
            }
        }
    }

    fun startRadioSeamlessly() {
        // A live station IS radio: swapping the shared broadcast for a personal /radio queue from
        // the same button would be a confusing silent exit - the affordance is hidden/disabled on
        // every surface, and this chokepoint guard covers any stale controller.
        if (currentQueue is StationQueue) return
        // Ignore re-taps while a radio fetch is in flight — two concurrent runs would both
        // append their radio items, duplicating the queue (#89).
        if (startRadioJob?.isActive == true) return
        val currentMediaMetadata = player.currentMetadata ?: return
        // An episode must never seed music radio around its videoId (the ListQueue.episode rule) —
        // the affordances are hidden for episodes, and this chokepoint covers any stale controller.
        if (currentMediaMetadata.isEpisode) return

        // The queue swap itself is invisible on the Now Playing screen (Android Auto included),
        // so surface a transient session message as immediate feedback (#89). INFO_CANCELLED is
        // media3's non-fatal informational code — controllers show the message and move on.
        mediaSession.sendError(
            SessionError(SessionError.INFO_CANCELLED, getString(R.string.starting_radio)),
        )

        startRadioJob = scope.launch(SilentHandler) {
            val radioQueue = ZemerRadioQueue(
                kind = "song",
                seed = currentMediaMetadata.id,
                context = this@MusicService,
            )
            val initialStatus = try {
                radioQueue.getInitialStatus()
            } catch (e: Exception) {
                reportException(e)
                onStartRadioFailed()
                return@launch
            }
            // Exclude the seed (currently-playing) song by id so it isn't queued twice — the Zemer radio
            // may or may not lead with the seed.
            val radioItems = initialStatus.items.filterNot { it.mediaId == currentMediaMetadata.id }
            if (radioItems.isEmpty()) {
                // Fetch came back empty (e.g. everything whitelist-filtered) — leave the
                // existing queue alone instead of having wiped it for nothing.
                onStartRadioFailed()
                return@launch
            }
            // The user may have skipped to another song during the fetch — don't replace
            // their queue with a radio seeded from the previous song.
            if (player.currentMetadata?.id != currentMediaMetadata.id) return@launch

            // Only now, with radio items in hand, drop the rest of the old queue. Doing this
            // before the fetch stranded the user on a 1-song queue whenever it failed (#89).
            if (player.currentMediaItemIndex > 0) {
                player.removeMediaItems(0, player.currentMediaItemIndex)
            }
            if (player.currentMediaItemIndex < player.mediaItemCount - 1) {
                player.removeMediaItems(player.currentMediaItemIndex + 1, player.mediaItemCount)
            }

            if (initialStatus.title != null) {
                queueTitle = initialStatus.title
            }
            player.addMediaItems(radioItems)
            // Tracking: only the ADDED items are autoplay — the currently-playing song must
            // keep whatever source it already had (registerRadio would flip an unregistered
            // current song to "radio" mid-listen).
            Tracker.playSources.registerRadio(radioItems.map { it.mediaId })
            currentQueue = radioQueue
        }
    }

    private fun onStartRadioFailed() {
        // Car screens don't show toasts — the session error is what Android Auto displays.
        mediaSession.sendError(
            SessionError(SessionError.ERROR_IO, getString(R.string.radio_start_failed)),
        )
        this.toast(getString(R.string.radio_start_failed))
    }

    fun playNext(rawItems: List<MediaItem>) {
        val items = rawItems.filterBlockedEpisodes(podcastsBlocked())
        if (items.isEmpty()) return
        exitStationOnQueueMutation()
        // If queue is empty or player is idle, play immediately instead
        if (player.mediaItemCount == 0 || player.playbackState == STATE_IDLE) {
            player.setMediaItems(items)
            player.prepare()
            player.play()
            return
        }

        val insertIndex = player.currentMediaItemIndex + 1
        val shuffleEnabled = player.shuffleModeEnabled

        // Insert items immediately after the current item in the window/index space
        player.addMediaItems(insertIndex, items)
        player.prepare()

        if (shuffleEnabled) {
            // Rebuild shuffle order so that newly inserted items are played next
            val timeline = player.currentTimeline
            if (!timeline.isEmpty) {
                val size = timeline.windowCount
                val currentIndex = player.currentMediaItemIndex

                // Newly inserted indices are a contiguous range [insertIndex, insertIndex + items.size)
                val newIndices = (insertIndex until (insertIndex + items.size)).toSet()

                // Collect existing shuffle traversal order excluding current index
                val orderAfter = mutableListOf<Int>()
                var idx = currentIndex
                while (true) {
                    idx = timeline.getNextWindowIndex(idx, Player.REPEAT_MODE_OFF, /*shuffleModeEnabled=*/true)
                    if (idx == C.INDEX_UNSET) break
                    if (idx != currentIndex) orderAfter.add(idx)
                }

                val prevList = mutableListOf<Int>()
                var pIdx = currentIndex
                while (true) {
                    pIdx = timeline.getPreviousWindowIndex(pIdx, Player.REPEAT_MODE_OFF, /*shuffleModeEnabled=*/true)
                    if (pIdx == C.INDEX_UNSET) break
                    if (pIdx != currentIndex) prevList.add(pIdx)
                }
                prevList.reverse() // preserve original forward order

                val existingOrder = (prevList + orderAfter).filter { it != currentIndex && it !in newIndices }

                // Build new shuffle order: current -> newly inserted (in insertion order) -> rest
                val nextBlock = (insertIndex until (insertIndex + items.size)).toList()
                val finalOrder = IntArray(size)
                var pos = 0
                finalOrder[pos++] = currentIndex
                nextBlock.forEach { if (it in 0 until size) finalOrder[pos++] = it }
                existingOrder.forEach { if (pos < size) finalOrder[pos++] = it }

                // Fill any missing indices (safety) to ensure a full permutation
                if (pos < size) {
                    for (i in 0 until size) {
                        if (!finalOrder.contains(i)) {
                            finalOrder[pos++] = i
                            if (pos == size) break
                        }
                    }
                }

                player.setShuffleOrder(DefaultShuffleOrder(finalOrder, System.currentTimeMillis()))
            }
        }
    }

    fun addToQueue(rawItems: List<MediaItem>) {
        val items = rawItems.filterBlockedEpisodes(podcastsBlocked())
        if (items.isEmpty()) return
        exitStationOnQueueMutation()
        player.addMediaItems(items)
        player.prepare()
    }

    private fun toggleLibrary() {
        database.query {
            currentSong.value?.let {
                update(it.song.toggleLibrary())
            }
        }
    }

    fun toggleLike() {
        val songData = currentSong.value ?: return

        // THE shared heart write (SyncUtils.toggleSavedForPlayer): episode = save-for-later
        // (inLibrary + VLSE sync), song = local liked flip + likeSong — never hand-branch this.
        syncUtils.toggleSavedForPlayer(songData.song)

        // Auto-download on like is this surface's extra, songs only. Inside query{} so the blocking
        // DataStore read stays off the main thread; `!liked` = the song just BECAME liked.
        if (!songData.song.isEpisode) {
            database.query {
                if (dataStore.get(AutoDownloadOnLikeKey, false) && !songData.song.liked) {
                    // Trigger download for the liked song (use video download if isVideo)
                    if (songData.song.isVideo) {
                        downloadUtil.downloadVideoToMediaStore(songData, fromUser = false)
                    } else {
                        downloadUtil.downloadToMediaStore(songData, fromUser = false)
                    }
                }
            }
        }
    }

    fun toggleStartRadio() {
        startRadioSeamlessly()
    }

    fun addToTargetPlaylist() {
        scope.launch {
            val current = currentSong.value ?: return@launch
            val targetPlaylistId = dataStore.get(
                AndroidAutoTargetPlaylistKey,
                MediaSessionConstants.TARGET_PLAYLIST_AUTO,
            )

            if (targetPlaylistId == MediaSessionConstants.TARGET_PLAYLIST_AUTO) {
                this@MusicService.toast(getString(R.string.android_auto_target_playlist_not_set))
                return@launch
            }

            val targetPlaylist = withContext(Dispatchers.IO) {
                database.playlist(targetPlaylistId).first()
            } ?: return@launch

            database.query {
                addSongToPlaylist(targetPlaylist, listOf(current.id))
            }
        }
    }

    private fun setupLoudnessEnhancer() {
        val audioSessionId = player.audioSessionId

        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0 ||
            audioSessionId == loudnessUnsupportedSessionId
        ) {
            return
        }

        // Create or recreate enhancer if needed
        if (loudnessEnhancer == null) {
            try {
                loudnessEnhancer = LoudnessEnhancer(audioSessionId)
            } catch (e: Exception) {
                disableLoudnessForSession(audioSessionId, e)
                return
            }
        }

        // Turning the effect off can throw on the same engines that reject it on.
        fun disableEnhancer() = try {
            loudnessEnhancer?.enabled = false
        } catch (e: Exception) {
            disableLoudnessForSession(audioSessionId, e)
        }

        scope.launch {
            try {
                val currentMediaId = withContext(Dispatchers.Main) {
                    player.currentMediaItem?.mediaId
                }

                val normalizeAudio = withContext(Dispatchers.IO) {
                    dataStore.data.map { it[AudioNormalizationKey] ?: true }.first()
                }

                if (normalizeAudio && currentMediaId != null) {
                    val format = withContext(Dispatchers.IO) {
                        database.format(currentMediaId).first()
                    }

                    val loudnessDb = format?.loudnessDb

                    withContext(Dispatchers.Main) {
                        if (loudnessDb != null) {
                            val targetGain = (-loudnessDb * 100).toInt()
                            val clampedGain = targetGain.coerceIn(MIN_GAIN_MB, MAX_GAIN_MB)
                            try {
                                loudnessEnhancer?.setTargetGain(clampedGain)
                                loudnessEnhancer?.enabled = true
                            } catch (e: Exception) {
                                disableLoudnessForSession(audioSessionId, e)
                            }
                        } else {
                            disableEnhancer()
                        }
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        disableEnhancer()
                    }
                }
            } catch (e: Exception) {
                reportException(e)
                releaseLoudnessEnhancer()
            }
        }
    }


    // Some devices' audio effect engines reject the enhancer or its gain: a device limitation, not a bug.
    private fun disableLoudnessForSession(audioSessionId: Int, e: Exception) {
        Timber.w(e, "Loudness normalization unavailable for audio session %d", audioSessionId)
        loudnessUnsupportedSessionId = audioSessionId
        releaseLoudnessEnhancer()
    }

    private fun releaseLoudnessEnhancer() {
        try {
            loudnessEnhancer?.release()
        } catch (e: Exception) {
            reportException(e)
        } finally {
            loudnessEnhancer = null
        }
    }

    private fun openAudioEffectSession() {
        if (isAudioEffectSessionOpened) return
        isAudioEffectSessionOpened = true
        setupLoudnessEnhancer()
        sendBroadcast(
            Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, player.audioSessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            },
        )
    }

    private fun closeAudioEffectSession() {
        if (!isAudioEffectSessionOpened) return
        isAudioEffectSessionOpened = false
        releaseLoudnessEnhancer()
        sendBroadcast(
            Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, player.audioSessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            },
        )
    }

    /**
     * Resolves a playable stream URL (and caches its MIME) for the cast path. Reuses the validated
     * YTPlayerUtils.playerResponseForPlayback() — the same cipher/poToken resolution the local player
     * goes through — so streaming correctness is shared, not a second implementation. It deliberately
     * skips the local-only FormatEntity persistence and recoverSong backfill that createDataSourceFactory
     * does: the receiver only needs a URL + container, not the song-details metadata.
     */
    suspend fun resolveStreamUrl(mediaId: String): String? {
        // Trust the cached URL only when its container MIME is cached too. songUrlCache is the shared
        // cache also populated by local playback, which may not have recorded the MIME; returning a URL
        // whose MIME then defaults to "audio/mp4" makes the receiver reject an opus/webm stream.
        songUrlCache[mediaId]?.takeIf { it.second > System.currentTimeMillis() }?.let { cached ->
            if (songMimeCache.containsKey(mediaId)) return cached.first
        }

        return withContext(Dispatchers.IO) {
            val playbackData = YTPlayerUtils.playerResponseForPlayback(
                mediaId,
                audioQuality = audioQuality,
                connectivityManager = connectivityManager,
            ).getOrNull()

            val streamUrl = playbackData?.streamUrl
            if (streamUrl != null) {
                songUrlCache[mediaId] =
                    streamUrl to System.currentTimeMillis() + (playbackData.streamExpiresInSeconds * 1000L)
                songMimeCache[mediaId] = playbackData.format.mimeType.split(";")[0]
            }
            streamUrl
        }
    }

    /**
     * Drops the cached stream URL + MIME for [mediaId] so the next [resolveStreamUrl] fetches a fresh
     * one — used by the cast error recovery when the receiver repeatedly fails to fetch the cached URL.
     */
    fun invalidateStreamCache(mediaId: String) {
        songUrlCache.remove(mediaId)
        songMimeCache.remove(mediaId)
    }

    override fun onMediaItemTransition(
        mediaItem: MediaItem?,
        reason: Int,
    ) {
        // Video mode: our own rendition swap surfaces here as a same-item transition — skip ALL the
        // real-transition side effects (cast reload, auto-load-more, save-queue) and keep video mode. A
        // real track change instead reverts video to audio (I2) inside the controller, then falls through
        // to the normal handling below. onEvents still updates currentMediaMetadata either way.
        if (videoModeController.onMediaItemTransition(mediaItem, reason)) {
            // Same listen (one cpn) continues, but neutralise any transition state so a LATER real
            // transition can't inherit it: a repeat-one loop's captured end position (would fabricate an
            // unplayed range) and the now-ambiguous single-itag fmt (would report the wrong itag).
            watchTimeReporter.onOwnSwapTransition()
            return
        }

        // A REAL track change ends the departed listen's watch-time session (final=1) and arms the
        // next one — after the own-swap early-return above, so an audio↔video swap keeps its session.
        watchTimeReporter.onTransition()
        corruptMediaRetry.onItemChanged(mediaItem?.mediaId)
        // RELAY: a track that played through (to the next, or looped by repeat-one) ends an error streak
        // (scattered flaky-egress errors must not pause a healthy queue); an error after it played does too
        // (skipOnError). Relay-gated: DIRECT's guard is unchanged.
        errorSkipGuard.onTrackChanged(
            playedThrough = relayModeNow == true &&
                (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT),
        )

        lastPlaybackSpeed = -1.0f // force update song

        setupLoudnessEnhancer()
        updateWidget()

        // The cast receiver reload on a track change is owned by the (process-scoped) CastController, so it
        // runs whether or not a PlayerConnection is currently bound — auto-advance survives the UI Activity
        // being destroyed mid-cast. It is the single owner (PlayerConnection no longer reloads), so the
        // receiver is loaded exactly once per transition.
        castController.onMediaItemTransition(mediaItem, reason)

        // Episode playback speed must never leak into music, but a music tempo set via Tempo & Pitch must
        // persist across music tracks. So reset to 1x ONLY when leaving an episode for a non-episode —
        // never on every non-episode transition.
        val nowEpisode = mediaItem?.metadata?.isEpisode == true
        if (previousItemWasEpisode && !nowEpisode && player.playbackParameters.speed != 1f) {
            player.setPlaybackSpeed(1f)
        }
        previousItemWasEpisode = nowEpisode

        // Episode resume: flush the outgoing episode's position and, for an incoming episode, seek back
        // to where the user left off (local playback only). All the resume policy lives in the tracker.
        episodePositionTracker.onTransition(mediaItem)

        // Station boundary sync (handoff par. 4) - bidirectional (seek forward when behind, wait when
        // ahead, re-tune when nothing queued is on-air), never mid-track.
        (currentQueue as? StationQueue)?.let { resyncStationPlayback(it) }

        // Auto load more songs. A station's runway top-up is NOT optional: it ignores the user's
        // Auto-load-more preference (a broadcast that silently ends after six slots is broken, not
        // configured); the repeat guards never fire for it (repeat is forced off for stations).
        if ((dataStore.get(AutoLoadMoreKey, true) || currentQueue is StationQueue) &&
            reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT &&
            player.mediaItemCount - player.currentMediaItemIndex <= 5 &&
            currentQueue.hasNextPage() &&
            !(dataStore.get(DisableLoadMoreWhenRepeatAllKey, false) && player.repeatMode == REPEAT_MODE_ALL)
        ) {
            scope.launch(SilentHandler) {
                val page =
                    currentQueue.nextPage()
                        .filterBlockedEpisodes(podcastsBlocked())
                // Append only what isn't queued yet: YouTube-style pages lead with the already-queued
                // current item, Zemer /radio pages are pure fresh tracks — the old blanket drop(1)
                // silently discarded the first (top-ranked) track of every Zemer page.
                val queuedIds = (0 until player.mediaItemCount)
                    .mapTo(mutableSetOf()) { player.getMediaItemAt(it).mediaId }
                val mediaItems = continuationItemsToAppend(queuedIds, page)
                // Tracking: a chosen playlist's later pages are still the chosen context (spec:
                // tracks continuing from an originally-chosen context KEEP its source); only a
                // radio queue's pages are autoplay.
                mediaItems.map { it.mediaId }.let { ids ->
                    if (currentQueue.continuationIsContext) {
                        Tracker.playSources.registerContext(currentQueue.playSource, ids)
                    } else {
                        Tracker.playSources.registerRadio(ids)
                    }
                }
                if (player.playbackState != STATE_IDLE) {
                    player.addMediaItems(mediaItems)
                }
            }
        }

        // Save state when media item changes
        if (dataStore.get(PersistentQueueKey, true)) {
            saveQueueToDisk()
        }
    }

    override fun onPlaybackStateChanged(
        @Player.State playbackState: Int,
    ) {
        // Video-mode rebuffer guard: repeated mid-play stalls on a streaming rendition downgrade one
        // quality rung (the controller ignores seeks and non-video playback).
        videoModeController.onPlaybackStateChanged(playbackState)
        // A broadcast never ends: reaching STATE_ENDED means the runway ran out (top-up lost a
        // race) - re-tune to the live schedule instead of parking in silence.
        if (playbackState == Player.STATE_ENDED) {
            (currentQueue as? StationQueue)?.let { resyncStationPlayback(it) }
            // The last queue item ran out: no transition fires, so the watch-time session's final
            // ping is sent from here.
            watchTimeReporter.onPlaybackEnded()
        }
        // Save state when playback state changes
        if (dataStore.get(PersistentQueueKey, true)) {
            saveQueueToDisk()
        }
        updateWidget()
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        // A user seek legitimately buffers — the rebuffer guard must not count it as a stall.
        if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
            videoModeController.onSeekDiscontinuity()
        }
        // Watch-time honesty: a seek closes the watched segment at the departed position (seeking is
        // never watched time), and an item change captures where the old listen really ended.
        watchTimeReporter.onPositionDiscontinuity(
            oldMediaItemIndex = oldPosition.mediaItemIndex,
            oldPositionMs = oldPosition.positionMs,
            oldMediaId = oldPosition.mediaItem?.mediaId,
            newMediaItemIndex = newPosition.mediaItemIndex,
            newPositionMs = newPosition.positionMs,
            reason = reason,
        )
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) {
            markUserIntent() // a play from anywhere (headset, Auto, the resume chip) is intent
            setupLoudnessEnhancer()
            resyncStationOnResume()
        }
        updateWidget()
    }

    override fun onEvents(
        player: Player,
        events: Player.Events,
    ) {
        if (events.containsAny(
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED
            )
        ) {
            val isBufferingOrReady =
                player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY
            if (isBufferingOrReady && player.playWhenReady) {
                val focusGranted = requestAudioFocus()
                if (focusGranted) {
                    openAudioEffectSession()
                }
            } else {
                closeAudioEffectSession()
            }
        }
        if (
            events.containsAny(
                EVENT_MEDIA_METADATA_CHANGED,
                EVENT_MEDIA_ITEM_TRANSITION,
                EVENT_TIMELINE_CHANGED,
                EVENT_POSITION_DISCONTINUITY
            )
        ) {
            currentMediaMetadata.value = player.currentMetadata
            // Same-stack availability republish: the Song/Video pill state must change atomically with
            // the current item — the async combine's dispatch hops flashed it in mid player-open.
            videoModeController.recomputeNow()
            persistRelaySongIfNeeded(player.currentMetadata)
        }
    }

    /**
     * RELAY isolation fix. A corpus song played in RELAY mode was never browsed/saved, so it has no
     * local `song` row — which silently breaks every per-song action that reads/writes that row (like,
     * library, download-mark all no-op on the absent row) and FK-crashes the play-history `Event` /
     * add-to-playlist inserts. Persist a minimal row (insert-if-missing) the moment a relay track
     * becomes current, so those SHARED paths work exactly as in DIRECT without any change to them.
     *
     * Strictly isolated: gated on `relayModeNow == true`, so DIRECT / anonymous-login playback never
     * reaches here. The write is `insert(MediaMetadata)` whose `SongEntity` insert is
     * `OnConflictStrategy.IGNORE`, so it NEVER clobbers an existing row's liked/inLibrary/download
     * state — it only fills in the parent row a relay song lacks. It carries no account/login state
     * (liked stays false; the remote like-sync is separately gated on a personal account).
     */
    private fun persistRelaySongIfNeeded(metadata: com.jtech.zemer.models.MediaMetadata?) {
        if (relayModeNow != true || metadata == null) return
        if (metadata.id == lastRelayPersistedId) return
        lastRelayPersistedId = metadata.id
        database.query { insert(metadata) }
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
        updateNotification()
        if (shuffleModeEnabled) {
            // If queue is empty, don't shuffle
            if (player.mediaItemCount == 0) return

            val shuffledIndices = IntArray(player.mediaItemCount) { it }
            shuffledIndices.shuffle()
            shuffledIndices[shuffledIndices.indexOf(player.currentMediaItemIndex)] =
                shuffledIndices[0]
            shuffledIndices[0] = player.currentMediaItemIndex
            player.setShuffleOrder(DefaultShuffleOrder(shuffledIndices, System.currentTimeMillis()))
        }

        // Save state when shuffle mode changes
        if (dataStore.get(PersistentQueueKey, true)) {
            saveQueueToDisk()
        }
    }

    override fun onRepeatModeChanged(repeatMode: Int) {
        updateNotification()
        scope.launch {
            dataStore.edit { settings ->
                settings[RepeatModeKey] = repeatMode
            }
        }

        // Save state when repeat mode changes
        if (dataStore.get(PersistentQueueKey, true)) {
            saveQueueToDisk()
        }
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
        super.onPlaybackParametersChanged(playbackParameters)
        lastPlaybackSpeed = playbackParameters.speed
    }

    override fun onPlayerError(error: PlaybackException) {
        super.onPlayerError(error)
        Timber.w(error, "Player error occurred: ${error.message}")

        // Video mode (I8): a video-rendition failure reverts to audio at the captured position and surfaces
        // a snackbar. Must run BEFORE the audio 403-refresh path — that operates on the real id and would
        // invalidate the wrong (audio) cache entry and loop.
        if (videoModeController.onPlayerError(error)) return

        // Check for expired URL (403 error) - needs immediate URL refresh. RELAY is excluded: a relay URL
        // is deterministic, so the YouTube cipher/URL-refresh path would re-resolve to the SAME url and 403
        // again, looping forever instead of advancing. A relay 403 falls through to the relay skip in
        // handleUnrecoverablePlayerError.
        if (PlaybackErrors.isExpiredStreamUrl(error) && relayModeNow != true) {
            Timber.d("Expired URL detected (403), refreshing stream URL")
            handleExpiredUrlError()
            return
        }

        // Bytes the extractor cannot parse, a range past the end of a changed resource (416), or a read that ran
        // off the cached spans: drop this item's cached spans and fetch it fresh, once. A downloaded
        // file and RELAY are left to the paths below (a file is not re-fetched here; relay has no cache).
        val failedId = player.currentMediaItem?.mediaId
        // SABR keeps its own stream registry and replay spool, which this cache purge would not reach.
        if (failedId != null && relayModeNow != true && sabrModeNow != true && currentQueue !is StationQueue &&
            playbackSourceIsLocal[failedId] != true && corruptMediaRetry.shouldRetry(failedId, error)
        ) {
            Timber.w("Unparseable media or stale range for $failedId; refetching it once")
            runCatching { playerCache.removeResource(failedId) }
            DownloadUtil.invalidateUrl(failedId)
            player.seekTo(player.currentMediaItemIndex, player.currentPosition)
            player.prepare()
            return
        }

        // A downloaded file that stops reading or parsing mid-play (damaged, or removed or replaced under the
        // player): the rest of this play is streamed, restarted here so a fresh extractor reads the stream (a
        // stream is another container than the file). The file is skipped for the rest of the session and
        // never deleted: one failed read does not prove it is damaged.
        if (failedId != null && currentQueue !is StationQueue && playbackSourceIsLocal[failedId] == true &&
            PlaybackErrors.isSourceErrorCode(error.errorCode) && unreadableLocalFiles.add(failedId)
        ) {
            Timber.w("Downloaded file of $failedId failed mid-play; streaming this play instead")
            // PlayerConnection leaves this to the service (a refetch class); a damaged download stays visible.
            if (PlaybackErrors.serviceReports(error, relayModeNow)) reportException(error)
            playbackSourceIsLocal[failedId] = false
            runCatching { playerCache.removeResource(failedId) }
            videoModeController.onPlaybackSourceResolved()
            player.seekTo(player.currentMediaItemIndex, player.currentPosition)
            player.prepare()
            return
        }

        // A video→audio revert (backgrounding, cast/block revert) just re-prepared the bare-id audio,
        // which had to re-fetch bytes from a region the audio cache never held (video bytes live in
        // the isolated video:/videoaudio: namespaces). That fetch can fail transiently — a stale/absent
        // URL, or the network constrained during an app-switch — and it is NOT a clean 403, so without
        // this it would fall through to stopOnError() and the player would park in an error the user
        // sees on return. Route it to the same URL-refresh recovery so audio keeps playing. RELAY is
        // excluded (deterministic URL — refreshing loops); a station never reverts from video.
        if (relayModeNow != true && currentQueue !is StationQueue &&
            videoModeController.revertedToAudioWithin(REVERT_RECOVERY_WINDOW_MS)
        ) {
            Timber.d("Player error within the video->audio revert window; refreshing audio URL and re-preparing")
            handleExpiredUrlError()
            return
        }

        // A STREAMING item whose downloaded file exists hands playback over to the file instead of
        // failing — most importantly when the device went offline after a mid-play download (the
        // sticky source keeps streaming until the item restarts; without this the app would wait for
        // network with a perfectly good file on disk). Safe because seekTo+prepare re-initializes the
        // extractor, so the file is read from a fresh state, never under a stream-fed extractor (the
        // container-mix corruption class); the sticky flip + purge make every later open serve ONLY
        // file bytes. Stations keep their own slot recovery below.
        //
        // Async, not runBlocking: onPlayerError is a Player.Listener callback dispatched on the
        // application/main thread (no custom playback looper is set), so a blocking DB read + file
        // I/O here would stall the UI on every playback error — exactly what "never runBlocking on a
        // UI path" forbids. The fallback error handling below is shared via [handleUnrecoverablePlayerError]
        // so both the synchronous "can't possibly recover" path and the async "checked, no file" path
        // run the identical sequence.
        val mediaId = player.currentMediaItem?.mediaId
        if (currentQueue !is StationQueue && mediaId != null && playbackSourceIsLocal[mediaId] != true) {
            scope.launch {
                val mediaStoreUri = withContext(Dispatchers.IO) {
                    database.song(mediaId).first()?.song?.mediaStoreUri
                }
                if (mediaStoreUri != null && mediaId !in unreadableLocalFiles && downloadedFileOpens(mediaStoreUri)) {
                    Timber.w("Player error while a downloaded file exists for $mediaId; handing over to the local file")
                    playbackSourceIsLocal[mediaId] = true
                    runCatching { playerCache.removeResource(mediaId) }
                    // The player may have moved on (skip, another error already handled) while this
                    // check was in flight — only apply the recovery to the item it was checked for.
                    if (player.currentMediaItem?.mediaId == mediaId) {
                        player.seekTo(player.currentMediaItemIndex, player.currentPosition)
                        player.prepare()
                        player.playWhenReady = true
                    }
                } else {
                    handleUnrecoverablePlayerError(error)
                }
            }
            return
        }

        handleUnrecoverablePlayerError(error)
    }

    /** The shared tail of [onPlayerError] once no local-file recovery is possible or found. */
    private fun handleUnrecoverablePlayerError(error: PlaybackException) {
        // PlayerConnection leaves what a refetch fixes to the refetch above; one that was not refetched (a second
        // in a row, SABR, a station) is reported here. In RELAY it already reports every error.
        if (PlaybackErrors.serviceReports(error, relayModeNow)) reportException(error)
        // RELAY: surface the relay's own HTTP errors with the contracted user messages (server doc §4).
        // A video-URL 404 for an audio-only id is handled earlier by videoModeController.onPlayerError
        // (revert to audio), so it never reaches here. Runs on the main thread (see onPlayerError).
        if (relayModeNow == true) {
            when (PlaybackErrors.httpStatus(error)) {
                404 -> toast(R.string.relay_error_unavailable)
                502, 503 -> toast(R.string.relay_error_retry)
            }
        }

        val isConnectionError = (error.cause?.cause is PlaybackException) &&
                (error.cause?.cause as PlaybackException).errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED

        // Don't treat 403 as network error - it needs URL refresh, not network wait
        if (!isNetworkConnected.value || isConnectionError) {
            waitOnNetworkError()
            return
        }

        // A broadcast never stops for one bad slot: an unstreamable scheduled track (CDN 403 past
        // the wall, region block) is marked unplayable (so the resync can never seek back into it),
        // skipped, and the resync rejoins the wall clock - waiting out the gap if the next slot
        // hasn't started, so the listener is never left permanently ahead. Handoff-settled; the
        // zero-play-time guard already keeps the failed slot out of the play stats.
        (currentQueue as? StationQueue)?.let { station ->
            player.currentMediaItem?.mediaId?.let(station::markUnplayable)
            skipOnError()
            resyncStationPlayback(station)
            return
        }

        // RELAY: streams are cache-free over a flaky rotating-proxy egress, so an unavailable (404) or
        // transiently-failing (502/503/timeout) track must never halt the queue - continuous playback
        // is the whole point of a radio. Advance to the next song (the shared skipOnError carries the
        // consecutive-error runaway guard, so a bad batch still pauses eventually) instead of pausing on
        // the AutoSkip-off default - the same "never stop for one bad slot" policy stations use above.
        // Isolated: DIRECT still honors the AutoSkip preference below.
        // A stop is reported here: with no screen open (PlayerConnection reports relay errors) a stuck queue
        // would otherwise stay invisible.
        if (relayModeNow == true) {
            if (!skipOnError(played = errorSkipGuard.playedEnough())) reportException(error)
            return
        }

        if (autoSkipOnErrorNow) {
            skipOnError()
        } else {
            stopOnError()
        }
    }

    /**
     * Handles expired URL errors by clearing the cached URL and immediately retrying.
     */
    private fun handleExpiredUrlError() {
        val mediaId = player.currentMediaItem?.mediaId
        if (mediaId != null) {
            // If this was a WEB_REMIX stream that 403d on GET, mark it so the next
            // resolution skips WEB_REMIX and falls through to the fallback-client chain.
            YTPlayerUtils.markWebRemixFailed(mediaId)
            // Clear the cached URL so it will be refreshed on next request
            DownloadUtil.invalidateUrl(mediaId)
            Timber.d("Cleared cached URL for $mediaId, marked WEB_REMIX as failed")
            // A 403 can also mean the cipher produced a wrong-but-non-throwing signature from a
            // stale/wrong player config. Ask the cipher to re-fetch its config (rate-limited); if
            // that corrects the table, the cipher rebuilds its WebView on the next decipher, so we
            // clear the WEB_REMIX failure set to let playback return to WEB_REMIX — no app restart.
            scope.launch {
                if (CipherDeobfuscator.onStreamRejected()) {
                    Timber.d("Player config changed after stream rejection — restoring WEB_REMIX")
                    YTPlayerUtils.clearWebRemixFailures()
                }
            }
        }

        // Seek to current position to force URL re-resolution
        val currentPosition = player.currentPosition
        player.seekTo(player.currentMediaItemIndex, currentPosition)
        player.prepare()
        // Let playWhenReady handle playback resume
    }

    private fun createCacheDataSource(): CacheDataSource.Factory =
        CacheDataSource
            .Factory()
            .setCache(downloadCache)
            .setUpstreamDataSourceFactory(
                CacheDataSource
                    .Factory()
                    .setCache(playerCache)
                    .setUpstreamDataSourceFactory(
                        DefaultDataSource.Factory(
                            this,
                            OkHttpDataSource.Factory(
                            OkHttpClient
                                .Builder()
                                .dns(ResilientDns())
                                .build(),
                            ),
                        ),
                    ),
            ).setCacheWriteDataSinkFactory(null)
            .setFlags(FLAG_IGNORE_CACHE_ON_ERROR)

    /** Per-media-item source decision, made at the position-0 open that starts playback: true = playing
     *  the local downloaded file, false/absent = streaming. Later opens (seeks, cache-span re-opens)
     *  honor this so a song that started streaming never switches to the local file mid-playback when its
     *  download finishes (the "source switching during download" bug, commit 1f48d89), while a song that
     *  was already downloaded when playback began uses the local file at every position so seeks work.
     *
     *  KNOWN LIMITATION (accepted, not a TODO bandaid to "fix in place"): this is a per-byte
     *  source decision inside a streaming `ResolvingDataSource`, so it cannot reconcile the fact that a
     *  MediaStore download (m4a, Ogg, or a relay .opus) can be a DIFFERENT container than the stream.
     *  The one path it does NOT make perfect: if you DOWNLOAD a song WHILE actively listening to that
     *  same song, that playing instance stays on the stream (it won't switch to the local file until the
     *  song is re-selected), so offline it can only play as far as the stream cached. It does not crash;
     *  re-tapping the song plays it from the local file. Every other path (download then play later,
     *  seek a downloaded song, offline playback of a downloaded song, restart/resume) works.
     *  The complete fix is architectural — route a downloaded song as a LOCAL `MediaItem` (content://
     *  URI) at queue-build time so it never enters the stream pipeline (Media3-standard), instead of
     *  guessing per read here. Deliberately deferred; do not "fix" this map/probe further — replace it. */
    private val playbackSourceIsLocal = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** Whether [mediaId] is currently playing from its downloaded local file (drives the LOCAL video rendition). */
    fun playbackSourceIsLocalFile(mediaId: String): Boolean = playbackSourceIsLocal[mediaId] == true

    /** Ids whose downloaded file failed to read or parse mid-play this session; they stream until the next start. */
    private val unreadableLocalFiles = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Whether the downloaded file at [uriString] actually opens. Returns false on ANY failure to open
     *  (ENOENT / null descriptor / FileNotFound / a SecurityException or other resolver error) so that
     *  playback falls back to STREAMING rather than handing ExoPlayer a URI we just failed to open
     *  (which would only fail again). Worst case for a present-but-momentarily-unreadable file is one
     *  streamed play + a self-repair re-download — never a hard playback failure. We never delete the
     *  download here — the flag is the user's, not ours to silently drop. */
    private fun downloadedFileOpens(uriString: String): Boolean =
        try {
            contentResolver.openFileDescriptor(uriString.toUri(), "r")?.use { true }
                ?: run {
                    Timber.w("Downloaded file probe returned null descriptor for uri=$uriString; will stream")
                    false
                }
        } catch (e: java.io.FileNotFoundException) {
            Timber.w("Downloaded file MISSING (FileNotFound) for uri=$uriString; will stream")
            false
        } catch (e: Exception) {
            Timber.w(e, "Could not open downloaded file $uriString; streaming instead of handing over a dead URI")
            false
        }

    /**
     * The shared "should this open play the downloaded LOCAL file?" decision, used by BOTH the DIRECT and
     * RELAY resolvers so they behave identically. Returns the local MediaStore uri to play, or null to
     * stream. Decides the source ONCE at position 0 and honors it on later opens (no mid-track switch to a
     * just-completed download — the corruption commit 1f48d89 fixed), purges the id's cached span, nudges
     * video-mode availability, backfills via recoverSong, and self-repairs a stale/missing downloaded file
     * by re-enqueueing its download while streaming this play. Blocking read: ResolvingDataSource requires
     * synchronous code and this runs on ExoPlayer's loading thread, not the main thread.
     */
    private fun resolveDownloadedFileUri(mediaId: String, position: Long): String? {
        val song = runBlocking(Dispatchers.IO) { database.song(mediaId).first() }
        val mediaStoreUri = song?.song?.mediaStoreUri
        val unreadable = mediaId in unreadableLocalFiles
        val fileOpens = mediaStoreUri != null && !unreadable && downloadedFileOpens(mediaStoreUri)
        // An item that STARTED from its file but can no longer read it (removed or replaced mid-play) must not
        // carry on as a stream under the file's extractor: the stream is another container. Failing the open
        // sends it to onPlayerError, which restarts the item as a stream.
        if (position != 0L && !fileOpens && playbackSourceIsLocal[mediaId] == true) {
            throw java.io.IOException("The downloaded file of $mediaId is no longer readable mid-play")
        }
        if (mediaStoreUri == null) return null
        if (position == 0L) {
            playbackSourceIsLocal[mediaId] = fileOpens
            videoModeController.onPlaybackSourceResolved()
            if (fileOpens) {
                runCatching { playerCache.removeResource(mediaId) }
                scope.launch(Dispatchers.IO) { recoverSong(mediaId) }
                return mediaStoreUri
            }
            // Stale "downloaded" row (file gone): stream this play and self-repair, unless a re-download
            // already FAILED this session (else a permanently-dead source re-downloads on every play).
            val liveStatus = downloadUtil.mediaStoreDownloadState(mediaId)?.status
            if (unreadable) {
                Timber.w("Downloaded file of $mediaId failed mid-play this session; streaming without re-enqueueing")
            } else if (liveStatus == MediaStoreDownloadManager.DownloadState.Status.FAILED) {
                Timber.w("Downloaded file missing for $mediaId but its re-download already FAILED this session; streaming without re-enqueueing")
            } else {
                Timber.w("Downloaded file missing for $mediaId; re-downloading to self-repair and streaming this play")
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        if (song.song.isVideo) downloadUtil.downloadVideoToMediaStore(song, fromUser = false)
                        else downloadUtil.downloadToMediaStore(song, fromUser = false)
                    }
                }
            }
            return null
        } else if (fileOpens && playbackSourceIsLocal[mediaId] == true) {
            // Later open (seek / cache-span re-open) of an item that STARTED local -> keep the file.
            scope.launch(Dispatchers.IO) { recoverSong(mediaId) }
            return mediaStoreUri
        }
        return null
    }

    /**
     * Stamp the listen's shared cpn onto a DIRECT googlevideo media URL, matching the official web
     * client (base.js `cpn=${videoData.clientPlaybackNonce}`) so the watch-time beacon session
     * correlates with real byte delivery. The cpn is the SAME one [watchTimeReporter] beacons under
     * for this listen (keyed by base videoId, so audio/video/merge-audio renditions share it). Applied
     * ONLY to googlevideo stream URLs in the DIRECT factory — never to a downloaded local file uri, a
     * cache hit (no fetch), or the RELAY factory (which has its own resolver and never calls this).
     */
    private fun stampCpn(url: String, mediaId: String): String =
        PlaybackNonceRegistry.appendCpn(url, watchTimeReporter.mediaCpnFor(VideoRendition.baseVideoId(mediaId)))

    private fun createDataSourceFactory(): DataSource.Factory {
        return ResolvingDataSource.Factory(createCacheDataSource()) { dataSpec ->
            val mediaId = dataSpec.key ?: error("No media id")

            // Video-mode rendition: a `video:<id>` key resolves its video stream via the same
            // YTPlayerUtils path as audio (preferVideo=true), bypassing all the audio-only machinery —
            // the local-file/downloadCache branch, the FormatEntity upsert, recoverSong, and the
            // Tracker.onStreamResolved record (a transient rendition must never pollute the formats table
            // or the listen's stream record). Its own namespaced cache entries (songUrlCache[videoKey] +
            // playerCache keyed on the video: key) keep video bytes isolated from the audio cache.
            if (VideoRendition.isVideoKey(mediaId)) {
                val renditionId = VideoRendition.renditionId(mediaId)
                // An explicit quality rung encodes its itag IN the key (`video:<id>:p18` /
                // `video:<id>:q137`), so each rung's bytes cache under their own key and a quality
                // switch can never mix containers in one resource (the corruption class the
                // position-0 purge exists for). Plain `video:<id>` stays the automatic pick.
                val renditionItag = VideoRendition.renditionItag(mediaId)
                if (playerCache.isCached(mediaId, dataSpec.position, CHUNK_LENGTH)) {
                    return@Factory dataSpec
                }
                songUrlCache[mediaId]?.takeIf { it.second > System.currentTimeMillis() }?.let {
                    return@Factory dataSpec.withUri(stampCpn(it.first, mediaId).toUri())
                }
                // The shared metered-aware cap (one policy with muxed downloads — VideoRendition).
                // Governs only the AUTOMATIC pick: an explicit rung is the user's own choice.
                val maxVideoBitrateKbps = VideoRendition.defaultMaxBitrateKbps(connectivityManager.isActiveNetworkMetered)
                val videoPlayback = runBlocking(Dispatchers.IO) {
                    YTPlayerUtils.playerResponseForPlayback(
                        renditionId,
                        audioQuality = com.jtech.zemer.constants.AudioQuality.HIGH,
                        connectivityManager = connectivityManager,
                        preferVideo = true,
                        maxVideoBitrateKbps = maxVideoBitrateKbps,
                        videoItag = renditionItag,
                    )
                }.getOrElse { throwable ->
                    when (throwable) {
                        is PlaybackException -> throw throwable
                        else -> throw PlaybackException(
                            getString(R.string.error_unknown), throwable, PlaybackException.ERROR_CODE_REMOTE_ERROR
                        )
                    }
                }
                val nonNullVideo = requireNotNull(videoPlayback) { getString(R.string.error_unknown) }
                // Publish the response's quality ladder — the in-player switcher's data source. The
                // resolved itag lets the controller skip a redundant re-swap when the automatic pick
                // already streams the target rung.
                videoModeController.onVideoQualitiesResolved(
                    renditionId, nonNullVideo.videoQualities, nonNullVideo.format.itag,
                )
                val videoUrl = nonNullVideo.streamUrl
                val videoExpiry = System.currentTimeMillis() + (nonNullVideo.streamExpiresInSeconds * 1000L)
                // The PLAIN `video:<id>` key (automatic pick, renditionItag == null) has no itag in its
                // key, but its resolved itag flips with metered state (18 metered / 22 unmetered) — so
                // it gets the same drift purge as the merge-audio key; an explicit rung key can't drift.
                if (renditionItag == null) {
                    seedPlainVideoKey(renditionId, videoUrl, nonNullVideo.format.itag, videoExpiry)
                } else {
                    songUrlCache[mediaId] = videoUrl to videoExpiry
                }
                // One resolution seeds EVERY rung's URL + the merge-audio partner, so a quality
                // switch (and the adaptive rung's audio track) never pays another round-trip.
                seedVideoUrlCaches(renditionId, nonNullVideo)
                return@Factory dataSpec.withUri(stampCpn(videoUrl, mediaId).toUri()).subrange(dataSpec.uriPositionOffset, CHUNK_LENGTH)
            }

            // The audio half of an adaptive (video-only) quality rung — the MergingMediaSource's
            // second track (see createMediaSourceFactory). Its own `videoaudio:<id>` namespace keeps
            // these bytes out of the bare id's cache spans (which may hold a different itag/container)
            // and, like the video branch, bypasses the audio-only machinery (local file, FormatEntity,
            // Tracker, recoverSong) — the ordinary audio path already owns those for this id.
            if (VideoRendition.isMergeAudioKey(mediaId)) {
                val audioId = mediaId.removePrefix("videoaudio:")
                if (playerCache.isCached(mediaId, dataSpec.position, CHUNK_LENGTH)) {
                    return@Factory dataSpec
                }
                songUrlCache[mediaId]?.takeIf { it.second > System.currentTimeMillis() }?.let {
                    return@Factory dataSpec.withUri(stampCpn(it.first, mediaId).toUri())
                }
                val mergeAudio = runBlocking(Dispatchers.IO) {
                    YTPlayerUtils.playerResponseForPlayback(
                        audioId,
                        // ALWAYS HIGH for the merge partner — the seed (video branch), this live
                        // branch, and prefetch must agree, or a non-HIGH user's audio itag flips
                        // between them and the drift purge thrashes / corrupts mid-stream.
                        audioQuality = com.jtech.zemer.constants.AudioQuality.HIGH,
                        connectivityManager = connectivityManager,
                    )
                }.getOrElse { throwable ->
                    when (throwable) {
                        is PlaybackException -> throw throwable
                        else -> throw PlaybackException(
                            getString(R.string.error_unknown), throwable, PlaybackException.ERROR_CODE_REMOTE_ERROR
                        )
                    }
                }
                val nonNullAudio = requireNotNull(mergeAudio) { getString(R.string.error_unknown) }
                // The merge-audio key carries no itag — purge the key's cached spans whenever the resolved
                // itag is unknown (fresh process) or changed, so two containers can never share the
                // resource (the same corruption class the itag-suffixed video keys prevent).
                val previousAudioItag = mergeAudioItagCache.put(mediaId, nonNullAudio.format.itag)
                if (previousAudioItag != nonNullAudio.format.itag) {
                    runCatching { playerCache.removeResource(mediaId) }
                }
                songUrlCache[mediaId] =
                    nonNullAudio.streamUrl to System.currentTimeMillis() + (nonNullAudio.streamExpiresInSeconds * 1000L)
                return@Factory dataSpec.withUri(stampCpn(nonNullAudio.streamUrl, mediaId).toUri()).subrange(dataSpec.uriPositionOffset, CHUNK_LENGTH)
            }

            // Downloaded local file? Decide once at position 0 and honor it later; self-repair a stale
            // file. Shared with the RELAY resolver via [resolveDownloadedFileUri].
            resolveDownloadedFileUri(mediaId, dataSpec.position)?.let {
                return@Factory dataSpec.withUri(it.toUri())
            }

            if (downloadCache.isCached(
                    mediaId,
                    dataSpec.position,
                    if (dataSpec.length >= 0) dataSpec.length else 1
                ) ||
                playerCache.isCached(mediaId, dataSpec.position, CHUNK_LENGTH)
            ) {
                // Cached playback skips the stream resolution that records musicVideoType, so kick the
                // on-demand probe NOW (deduped, one light call per unknown id per session) — the
                // Song/Video toggle is then already decided by the time the player is expanded,
                // instead of appearing a beat after (the probe's old expand-time trigger remains as
                // the fallback for items that start mid-span).
                videoModeController.requestVideoAvailability(mediaId)
                scope.launch(Dispatchers.IO) { recoverSong(mediaId) }
                return@Factory dataSpec
            }

            songUrlCache[mediaId]?.takeIf { it.second > System.currentTimeMillis() }?.let {
                scope.launch(Dispatchers.IO) { recoverSong(mediaId) }
                return@Factory dataSpec.withUri(stampCpn(it.first, mediaId).toUri())
            }

            val currentAuthCookie = YouTube.cookie
            val isLoggedIn = currentAuthCookie.cookieHasSession()

            val playbackData = runBlocking(Dispatchers.IO) {
                YTPlayerUtils.playerResponseForPlayback(
                    mediaId,
                    audioQuality = audioQuality,
                    connectivityManager = connectivityManager,
                )
            }.getOrElse { throwable ->
                when (throwable) {
                    is PlaybackException -> throw throwable

                    is java.net.ConnectException, is java.net.UnknownHostException -> {
                        throw PlaybackException(
                            getString(R.string.error_no_internet),
                            throwable,
                            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                        )
                    }

                    is java.net.SocketTimeoutException -> {
                        throw PlaybackException(
                            getString(R.string.error_timeout),
                            throwable,
                            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                        )
                    }

                    else -> throw PlaybackException(
                        getString(R.string.error_unknown),
                        throwable,
                        PlaybackException.ERROR_CODE_REMOTE_ERROR
                    )
                }
            }

            val nonNullPlayback = requireNotNull(playbackData) {
                getString(R.string.error_unknown)
            }
            // Watch-time: hand the playback response's stats URLs + the resolved itag to the reporter
            // so the session opens without a second /player round-trip (cached/local plays fall back
            // to one) and `fmt` carries the real streamed format.
            watchTimeReporter.onTrackingResolved(mediaId, nonNullPlayback.playbackTracking, nonNullPlayback.format.itag)
            run {
                val format = nonNullPlayback.format

                val contentLength = format.contentLength ?: -1L
                database.query {
                    upsert(
                        FormatEntity(
                            id = mediaId,
                            itag = format.itag,
                            mimeType = format.mimeType.split(";")[0],
                            codecs = format.mimeType.split("codecs=")[1].removeSurrounding("\""),
                            bitrate = format.bitrate,
                            sampleRate = format.audioSampleRate,
                            contentLength = contentLength,
                            loudnessDb = nonNullPlayback.audioConfig?.loudnessDb,
                            playbackUrl = nonNullPlayback.playbackTracking?.videostatsPlaybackUrl?.baseUrl,
                            streamClient = nonNullPlayback.streamClient,
                        )
                    )
                }
                // Telemetry: remember which client (and, for deciphered web clients, which player
                // hash) served this stream, so the listen's `play` event can carry it.
                Tracker.onStreamResolved(
                    mediaId,
                    nonNullPlayback.streamClient,
                    playerHash = if (nonNullPlayback.streamClient in WEB_STREAM_CLIENTS) {
                        CipherDeobfuscator.lastUsedPlayerHash
                    } else {
                        null
                    },
                )
                // Video mode: remember this item's music-video type (ATV song vs OMV/UGC video) so the
                // Song/Video toggle knows whether a SELF video rendition exists — free, from the audio
                // resolution the item already needed.
                videoModeController.recordMusicVideoType(mediaId, nonNullPlayback.videoDetails?.musicVideoType)
                scope.launch(Dispatchers.IO) { recoverSong(mediaId, nonNullPlayback) }

                val streamUrl = nonNullPlayback.streamUrl

                songUrlCache[mediaId] =
                    streamUrl to System.currentTimeMillis() + (nonNullPlayback.streamExpiresInSeconds * 1000L)
                // Keep the cast-MIME cache coherent with the URL cache it's written alongside, so a song
                // played locally first then cast carries its real container (not the "audio/mp4" default).
                songMimeCache[mediaId] = format.mimeType.split(";")[0]
                return@Factory dataSpec.withUri(stampCpn(streamUrl, mediaId).toUri()).subrange(dataSpec.uriPositionOffset, CHUNK_LENGTH)
            }
        }
    }

    private val dataSourceFactory: DataSource.Factory by lazy {
        createDataSourceFactory()
    }

    // ---- RELAY playback mode (opt-in; see RelayDataSourceFactory / the handoff doc). Isolated: none of
    // this runs when RELAY is off, and the DIRECT factory is used verbatim.
    // Mirror of PlaybackModeKey; null = not yet observed (the dispatcher resolves that below).
    @Volatile
    private var relayModeNow: Boolean? = null

    /** False in RELAY, whose URLs are deterministic: an expired-URL error there is skipped, not re-resolved. */
    val reResolvesExpiredUrls: Boolean get() = relayModeNow != true

    // Issue #109: media3 posts the media notification for ANY prepared player with a queue, and the
    // persisted queue is restored + prepared on EVERY creation - including the post-boot
    // media-resumption bind from SystemUI that no user asked for (creating intent
    // android.media.browse.MediaBrowserService, reproduced on an API 30 emulator: a "paused"
    // notification + launcher badge for an app nobody opened). The notification is vetoed through
    // the pure NotificationGate until USER INTENT: the app's own UI bound (onBind handing out the
    // in-app binder), an explicit start command (onStartCommand: widget tap, media button, the
    // activity's own start, a sticky restart), or playback starting. A controller merely connecting
    // (onGetSession) is not intent. Main-thread only, like every media3 service callback.
    private var userIntentSeen = false

    // The other half of #109: raised by onTaskRemoved BEFORE it pauses, so media3's asynchronous
    // paused-notification post is never scheduled onto the service that is being stopped. Dropped
    // again by any later user engagement: stopSelf() does not destroy a service another client
    // (Android Auto, a headset app) still has bound, and that client's next play or the user's
    // return must behave exactly as before the task clear.
    private var stoppingOnTaskClear = false

    private fun markUserIntent() {
        // Re-engagement after a task clear whose service lingered (a client stayed bound) ends the
        // task-clear veto AND re-posts the paused notification the task clear removed, exactly as
        // a freshly created service posts it on the user's first engagement.
        val resumingAfterTaskClear = stoppingOnTaskClear
        stoppingOnTaskClear = false
        if (userIntentSeen && !resumingAfterTaskClear) return
        userIntentSeen = true
        // Post the paused notification the veto held back - the pre-fix behaviour on opening the
        // app with a restored queue. media3 re-evaluates whether there is anything to show.
        if (player.mediaItemCount > 0) onUpdateNotification(mediaSession, /* startInForegroundRequired = */ false)
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        if (!NotificationGate.shouldPost(userIntentSeen, session.player.playWhenReady, startInForegroundRequired, stoppingOnTaskClear)) return
        super.onUpdateNotification(session, startInForegroundRequired)
    }

    /** Whether playback is currently routed through the RELAY source (fixed server-side rendition). */
    fun isRelayPlaybackMode(): Boolean = relayModeNow == true

    /** SABR playback mode (opt-in, off by default), mirrored synchronously for VideoModeController. */
    @Volatile private var sabrModeNow: Boolean? = null
    fun isSabrPlaybackMode(): Boolean = sabrModeNow == true

    /** Metered-network state for the SABR AUTO quality pick (DIRECT's automatic pick uses the same cap). */
    fun isMeteredNetwork(): Boolean = connectivityManager.isActiveNetworkMetered

    /**
     * The watch-time cpn for [videoId]'s listen (DIRECT stampCpn parity): the SABR media POST is stamped
     * with the SAME cpn the stats-beacon session uses, keyed by the base video id so audio/video/merge
     * renditions of one listen share it. The reporter mints per listen and releases on finish.
     */
    fun sabrCpnFor(videoId: String): String =
        watchTimeReporter.mediaCpnFor(VideoRendition.baseVideoId(videoId))

    /** The enabled SABR clients from settings (read off the main thread, e.g. a resolver coroutine). */
    fun sabrEnabledClients(): Set<String> = buildSet {
        if (dataStore.get(StreamSabrWebRemixKey, true)) add(com.jtech.zemer.playback.sabr.SabrPlayerResolver.KEY_WEB_REMIX)
        if (dataStore.get(StreamSabrVisionOSKey, true)) add(com.jtech.zemer.playback.sabr.SabrPlayerResolver.KEY_VISIONOS)
        if (dataStore.get(StreamSabrTVHTML5Key, true)) add(com.jtech.zemer.playback.sabr.SabrPlayerResolver.KEY_TVHTML5_SIMPLY)
    }

    // The last-resolved audio itag per `videoaudio:<id>` merge key, and the last-resolved video itag
    // per PLAIN `video:<id>` key — both drive the container-drift purge in their resolver branches
    // (the itag-suffixed rung keys can't drift; these two keys can, so they are guarded).
    private val mergeAudioItagCache = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val videoKeyItagCache = java.util.concurrent.ConcurrentHashMap<String, Int>()

    // Video renditions currently being prefetched (dedupe) — see prefetchVideoRendition.
    private val videoPrefetchInFlight =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /**
     * Seed the PLAIN `video:<id>` key from an automatic-pick resolution, purging its cached spans on
     * an itag change (the automatic pick's itag flips with metered state). Shared by the resolver's
     * own plain-key path and [prefetchVideoRendition] so the drift guard can't be bypassed.
     */
    private fun seedPlainVideoKey(renditionId: String, streamUrl: String, itag: Int, expiry: Long) {
        val plainKey = VideoRendition.key(renditionId)
        val previous = videoKeyItagCache.put(plainKey, itag)
        if (previous != null && previous != itag) {
            runCatching { playerCache.removeResource(plainKey) }
        }
        songUrlCache[plainKey] = streamUrl to expiry
    }

    /**
     * Seed the shared URL cache with EVERY quality rung's URL + the merge-audio partner from one
     * video resolution — the fast-switch backbone: a quality swap (or the adaptive rung's audio
     * track) then resolves entirely from cache, no second player round-trip. The merge-audio seed
     * runs the same itag-drift purge as the live merge branch so cached spans can never mix
     * containers.
     */
    private fun seedVideoUrlCaches(renditionId: String, data: YTPlayerUtils.PlaybackData) {
        val expiry = System.currentTimeMillis() + (data.streamExpiresInSeconds * 1000L)
        data.videoRungUrls.forEach { (itag, url) ->
            // Skip the AUTOMATIC pick's own itag: it is already cached under the plain `video:<id>`
            // key (seedPlainVideoKey), so also seeding it under `video:<id>:p<itag>` would duplicate
            // the cache entry, and a tap of that rung's label already no-ops against the plain key
            // (currentRenditionItag) — never streaming those bytes twice under a second key.
            if (itag == data.format.itag) return@forEach
            val rung = data.videoQualities.firstOrNull { it.itag == itag } ?: return@forEach
            songUrlCache[VideoRendition.key(renditionId, itag, rung.progressive)] = url to expiry
        }
        val audioUrl = data.mergeAudioUrl
        val audioItag = data.mergeAudioItag
        if (audioUrl != null && audioItag != null) {
            val audioKey = VideoRendition.mergeAudioKey(renditionId)
            val previous = mergeAudioItagCache.put(audioKey, audioItag)
            if (previous != audioItag) {
                runCatching { playerCache.removeResource(audioKey) }
            }
            songUrlCache[audioKey] = audioUrl to expiry
        }
    }

    /**
     * Background warm-up of a video-capable item's rendition — fired when the expanded player shows
     * the Song/Video pill, so a Video tap (and the quality ladder behind the switcher) is already
     * resolved by the time the user reaches for it. Skips when RELAY (fixed rendition), when a fresh
     * URL is already cached, or when a prefetch for the id is in flight; failures are silent (the
     * ordinary on-demand resolution path is untouched and runs on the actual tap).
     */
    fun prefetchVideoRendition(videoId: String) {
        // Never prefetch what won't stream: RELAY (fixed rendition), a DOWNLOADED muxed video (LOCAL
        // rendition plays from disk — a resolution would be pure waste, and offline it just fails), or
        // when offline. Mirrors requestVideoAvailability's own network guard.
        if (isRelayPlaybackMode()) return
        if (!isNetworkConnected.value) return
        if (playbackSourceIsLocalFile(videoId)) return
        // SABR prefetch (DIRECT parity): warm the SABR resolve cache (ladder + per-itag formats) while
        // the pill shows, so the Video tap is served with no network round-trip. Never the DIRECT
        // /player prefetch (it fails "all stream sources disabled" when the DIRECT clients are off),
        // and no stream is registered — nothing moves until the tap.
        if (isSabrPlaybackMode()) {
            if (!videoPrefetchInFlight.add(videoId)) return
            scope.launch(Dispatchers.IO) {
                try {
                    com.jtech.zemer.playback.sabr.SabrVideoResolver.prefetch(videoId, sabrEnabledClients())
                } catch (e: Exception) {
                    Timber.tag(TAG).d(e, "SABR video prefetch failed for $videoId")
                } finally {
                    videoPrefetchInFlight.remove(videoId)
                }
            }
            return
        }
        val plainKey = VideoRendition.key(videoId)
        if (songUrlCache[plainKey]?.let { it.second > System.currentTimeMillis() } == true) return
        if (!videoPrefetchInFlight.add(videoId)) return
        scope.launch(Dispatchers.IO) {
            try {
                YTPlayerUtils.playerResponseForPlayback(
                    videoId,
                    // HIGH so the seeded merge-audio itag matches the video-branch and live-branch
                    // resolutions (all preferVideo=true resolutions must agree — see the merge-audio
                    // resolver) and the drift purge never thrashes.
                    audioQuality = com.jtech.zemer.constants.AudioQuality.HIGH,
                    connectivityManager = connectivityManager,
                    preferVideo = true,
                    maxVideoBitrateKbps =
                        VideoRendition.defaultMaxBitrateKbps(connectivityManager.isActiveNetworkMetered),
                ).onSuccess { data ->
                    videoModeController.onVideoQualitiesResolved(
                        videoId, data.videoQualities, data.format.itag,
                    )
                    val expiry = System.currentTimeMillis() + (data.streamExpiresInSeconds * 1000L)
                    seedPlainVideoKey(videoId, data.streamUrl, data.format.itag, expiry)
                    seedVideoUrlCaches(videoId, data)
                }.onFailure {
                    Timber.tag("MusicService").d(it, "Video rendition prefetch failed for %s", videoId)
                }
            } finally {
                videoPrefetchInFlight.remove(videoId)
            }
        }
    }

    // Last relay song id whose local `song` row was ensured (see persistRelaySongIfNeeded) — so the
    // insert-if-missing runs once per relay track, not on every metadata-changed event.
    private var lastRelayPersistedId: String? = null

    // Synchronous mirror of AutoSkipNextOnErrorKey. onPlayerError is a main-thread Player callback; reading
    // the pref there via a blocking DataStore get on every error is a main-thread stall, and the relay path
    // (network-dependent, cache-free) routes far more errors through it, so a burst could trip an ANR.
    @Volatile
    private var autoSkipOnErrorNow = false

    private val relayDataSourceFactory: DataSource.Factory by lazy {
        RelayDataSourceFactory.create(this, RelayDeviceId.getSync(this)) { mediaId, position ->
            resolveDownloadedFileUri(mediaId, position)
        }
    }

    // ---- EXPERIMENTAL SABR playback (opt-in via StreamSabrKey, OFF by default). Isolated exactly like
    // RELAY: a downloaded file still plays from disk; otherwise each open resolves a SABR/UMP
    // stream (playback/sabr/) instead of a progressive URL. Never runs when the flag is off, so the DIRECT
    // path is untouched. The SABR engine is JVM-tested and validated whole-song against the live CDN by
    // tests/sabr-stream.mjs.
    private val sabrDataSourceFactory: DataSource.Factory by lazy {
        ResolvingDataSource.Factory(
            // RELAY parity: DefaultDataSource routes file/content URIs (a downloaded song's local file)
            // to the platform sources and hands only unknown schemes (sabr://) to the SABR source —
            // SabrDataSource itself accepts NOTHING but sabr://, so an unwrapped factory made every
            // downloaded track a player error while SABR mode was on.
            DefaultDataSource.Factory(this, com.jtech.zemer.playback.sabr.SabrStreamResolver.dataSourceFactory())
        ) { dataSpec ->
            val mediaId = dataSpec.key ?: dataSpec.uri.toString()
            resolveDownloadedFileUri(mediaId, dataSpec.position)?.let {
                return@Factory dataSpec.withUri(it.toUri())
            }
            // A LIVE registry stream (a seek's close→reopen, a repeat-one replay) is reused as-is:
            // no second /player + poToken round-trip, no watch-time/telemetry re-seed, no duplicate
            // FormatEntity upsert — the reopen just re-reads the accumulating buffer (SabrAudioStream).
            // A FAILED stream is torn down here (plus the resolve cache) so the fresh resolve below
            // never replays the dead config — DIRECT's error-refresh discipline.
            com.jtech.zemer.playback.sabr.SabrStreamRegistry.stream(mediaId)?.let { live ->
                if (live.usable()) {
                    return@Factory dataSpec.withUri(com.jtech.zemer.playback.sabr.SabrStreamRegistry.uri(mediaId))
                }
                // A failed SPOOL-backed replay means the cached file itself is bad — evict it so the
                // lookup below can't hand back the same corrupt entry in a loop.
                if (live.fromSpool) com.jtech.zemer.playback.sabr.SabrSpool.evict(mediaId)
                com.jtech.zemer.playback.sabr.SabrStreamRegistry.remove(mediaId)
                com.jtech.zemer.playback.sabr.SabrPlayerResolver.invalidate(mediaId)
            }
            // The persistent spool replay cache (DIRECT's playerCache parity): a COMPLETE previous drain
            // of this id serves the whole play from disk — zero network. The watch-time reporter falls
            // back to its one metadata fetch exactly like a DIRECT cached play (and its offline branch
            // captures a no-network replay for the deferred stats queue).
            com.jtech.zemer.playback.sabr.SabrSpool.lookup(mediaId)?.let { entry ->
                val stream = com.jtech.zemer.playback.sabr.SabrAudioStream.fromSpool(mediaId, entry)
                com.jtech.zemer.playback.sabr.SabrStreamRegistry.installStream(mediaId, stream)
                Timber.tag(TAG).d("SABR spool replay for %s (itag=%d)", mediaId, entry.itag)
                return@Factory dataSpec.withUri(com.jtech.zemer.playback.sabr.SabrStreamRegistry.uri(mediaId))
            }
            val result = runCatching {
                kotlinx.coroutines.runBlocking {
                    com.jtech.zemer.playback.sabr.SabrPlayerResolver.resolve(
                        mediaId,
                        sabrEnabledClients(),
                        // DIRECT parity: the same AudioQuality preference (AUTO follows the metered state).
                        audioQuality = audioQuality,
                        meteredNetwork = connectivityManager.isActiveNetworkMetered,
                        // DIRECT stampCpn parity: the media POST carries the listen's watch-time cpn.
                        cpn = { sabrCpnFor(mediaId) },
                        // Rethrow a network-class failure so the classifier below maps it (DIRECT parity).
                        classifyErrors = true,
                    )
                }
            }.getOrElse { t ->
                // DIRECT parity: a host/connect/timeout/SSL failure becomes a NETWORK_CONNECTION_FAILED
                // PlaybackException so onPlayerError calls waitOnNetworkError instead of skipping the queue.
                when (t) {
                    is java.net.UnknownHostException, is java.net.ConnectException,
                    is java.net.SocketTimeoutException, is javax.net.ssl.SSLException ->
                        throw PlaybackException(getString(R.string.error_no_internet), t, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
                    else -> throw t
                }
            } ?: throw java.io.IOException("SABR resolve failed for $mediaId")
            // DIRECT parity: seed the watch-time reporter from THIS /player response (no second
            // round-trip, truthful fmt) and attribute the stream client (+ player hash for web SABR
            // clients, whose n-transform ran the cipher) to the listen's telemetry.
            watchTimeReporter.onTrackingResolved(mediaId, result.playbackTracking, result.itag)
            Tracker.onStreamResolved(
                mediaId,
                result.streamClient,
                playerHash = if (result.web) CipherDeobfuscator.lastUsedPlayerHash else null,
            )
            // DIRECT parity: insert the SongEntity (+ run the related-songs pipeline) so a SABR listen of
            // a song not yet in the DB records play history / stats — otherwise the listen-end Event
            // insert fails its foreign key to SongEntity and is silently swallowed.
            scope.launch(Dispatchers.IO) { recoverSong(mediaId) }
            // Persist a FormatEntity (overwriting any stale DIRECT one) so the song-details sheet shows the
            // SABR client + format for this play, exactly like the DIRECT resolver above. loudnessDb rides
            // the SAME /player response (DIRECT parity) — audio normalization works under SABR, and a SABR
            // play never clobbers the loudness a DIRECT play stored.
            result.config.let { cfg ->
                database.query {
                    upsert(
                        FormatEntity(
                            id = mediaId,
                            itag = cfg.format.itag,
                            mimeType = cfg.mimeType.substringBefore(";").ifBlank { "audio" },
                            codecs = cfg.mimeType.substringAfter("codecs=\"", "").substringBefore("\"").ifBlank { "opus" },
                            bitrate = cfg.bitrate,
                            sampleRate = cfg.audioSampleRate,
                            contentLength = cfg.format.contentLength,
                            loudnessDb = result.loudnessDb,
                            playbackUrl = result.playbackTracking?.videostatsPlaybackUrl?.baseUrl,
                            streamClient = cfg.streamClientLabel,
                        )
                    )
                }
            }
            dataSpec.withUri(result.uri)
        }
    }

    // Per-open selector: RELAY -> the isolated relay factory; a DIRECT video-rendition key -> the DIRECT
    // factory even under SABR (SABR video mode uses sabrvideo:// URIs, never these keys, so the SABR audio
    // resolver must never receive one); else SABR (opt-in) -> the isolated SABR factory; else DIRECT
    // verbatim. The route is chosen at open(), where the dataSpec key is known — a plain factory lambda
    // only sees createDataSource(). The SABR flag uses the sabrModeNow mirror (a one-time blocking read
    // only until the collector's first emission), matching the relay mirror; both reads land on the
    // ExoPlayer loading thread, never Main. "Takes effect next track" is preserved by the mirror.
    private val playbackDataSourceFactory = DataSource.Factory { RoutingDataSource() }

    @androidx.media3.common.util.UnstableApi
    private inner class RoutingDataSource : androidx.media3.datasource.DataSource {
        private val listeners = ArrayList<androidx.media3.datasource.TransferListener>()
        private var delegate: DataSource? = null

        override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
            listeners.add(transferListener)
            delegate?.addTransferListener(transferListener)
        }

        override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
            val key = dataSpec.key ?: dataSpec.uri.toString()
            val relay = relayModeNow ?: run {
                (dataStore.get(PlaybackModeKey, PlaybackMode.DIRECT.name) == PlaybackMode.RELAY.name).also { relayModeNow = it }
            }
            val factory = when {
                relay -> relayDataSourceFactory
                VideoRendition.isVideoKey(key) || VideoRendition.isMergeAudioKey(key) -> dataSourceFactory
                sabrModeNow ?: run { dataStore.get(StreamSabrKey, false).also { sabrModeNow = it } } -> sabrDataSourceFactory
                else -> dataSourceFactory
            }
            val d = factory.createDataSource()
            listeners.forEach { d.addTransferListener(it) }
            delegate = d
            return d.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            (delegate ?: throw java.io.IOException("RoutingDataSource read before open")).read(buffer, offset, length)

        override fun getUri(): android.net.Uri? = delegate?.uri
        override fun getResponseHeaders(): Map<String, List<String>> = delegate?.responseHeaders ?: emptyMap()
        override fun close() { delegate?.close(); delegate = null }
    }

    private fun createMediaSourceFactory(): MediaSource.Factory {
        val default = DefaultMediaSourceFactory(
            playbackDataSourceFactory,
            ExtractorsFactory {
                // Mp4Extractor added for the video-mode progressive muxed MP4 (plain-moov container the
                // fragmented/mkv extractors can't parse); purely additive (sniffing tries in order), and
                // it also lets a downloaded muxed video file play inside the music queue.
                // MatroskaExtractor also decodes the relay's webm/opus (itag 251) audio.
                // OggExtractor plays a downloaded Ogg/Opus file (the best-quality audio-download path);
                // without it an .ogg/.opus download fails with "Source error" into a re-download loop.
                arrayOf(MatroskaExtractor(), FragmentedMp4Extractor(), Mp4Extractor(), OggExtractor())
            },
        ).setLoadErrorHandlingPolicy(com.jtech.zemer.playback.relay.RelayLoadErrorPolicy)
        // SABR video mode: a `sabrvideo://<id>` item is a dual-track SABR session (video-only + audio,
        // both cache-free, resolved by SabrVideoResolver). Its two children read the isolated SABR-video
        // DataSources (never the DIRECT/relay factory), merged like an adaptive rung. Same extractors
        // (mp4/webm). Gated by the URI scheme, which nothing but SabrVideoResolver produces, so DIRECT is
        // untouched.
        val sabrExtractors = ExtractorsFactory { arrayOf(MatroskaExtractor(), FragmentedMp4Extractor(), Mp4Extractor()) }
        val sabrVideoChild = DefaultMediaSourceFactory(
            com.jtech.zemer.playback.sabr.SabrVideoDataSourceFactory(com.jtech.zemer.playback.sabr.SabrStreamResolver.sharedClient(), video = true),
            sabrExtractors,
        )
        val sabrAudioChild = DefaultMediaSourceFactory(
            com.jtech.zemer.playback.sabr.SabrVideoDataSourceFactory(com.jtech.zemer.playback.sabr.SabrStreamResolver.sharedClient(), video = false),
            sabrExtractors,
        )
        // An adaptive (video-only) quality rung has no audio of its own: its MediaSource MERGES the
        // video rendition with the item's audio stream (`videoaudio:<id>` — resolved by the same
        // ResolvingDataSource, cached under its own namespace). Everything else — plain audio,
        // progressive video rungs, relay, local files — is untouched: only a `:q`-marked key (built
        // exclusively by VideoModeController for a ladder-known adaptive rung, never in RELAY mode)
        // takes this branch. clipDurations trims the merged timeline to the shorter track so a
        // slightly-longer audio tail can't hang the item past the video's end.
        return object : MediaSource.Factory by default {
            // The interface's builder setters delegate to `default` and would return `default` (not
            // this wrapper), so a caller chaining `factory.setX(..).createMediaSource(..)` would lose
            // the merge override. Configure `default` but return THIS so the wrapper always survives.
            override fun setDrmSessionManagerProvider(
                provider: androidx.media3.exoplayer.drm.DrmSessionManagerProvider,
            ): MediaSource.Factory {
                default.setDrmSessionManagerProvider(provider)
                return this
            }

            override fun setLoadErrorHandlingPolicy(
                policy: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy,
            ): MediaSource.Factory {
                default.setLoadErrorHandlingPolicy(policy)
                return this
            }

            override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                val uri = mediaItem.localConfiguration?.uri
                if (uri != null && uri.scheme == com.jtech.zemer.playback.sabr.SabrVideoRegistry.SCHEME_VIDEO) {
                    val id = com.jtech.zemer.playback.sabr.SabrVideoRegistry.mediaId(uri)!!
                    val audioItem = mediaItem.buildUpon()
                        .setUri(com.jtech.zemer.playback.sabr.SabrVideoRegistry.audioUri(id))
                        .setCustomCacheKey(null)
                        .build()
                    return MergingMediaSource(
                        /* adjustPeriodTimeOffsets = */ true,
                        /* clipDurations = */ true,
                        sabrVideoChild.createMediaSource(mediaItem),
                        sabrAudioChild.createMediaSource(audioItem),
                    )
                }
                val key = mediaItem.localConfiguration?.customCacheKey
                if (key != null && VideoRendition.isAdaptiveVideoKey(key)) {
                    val audioKey = VideoRendition.mergeAudioKey(VideoRendition.renditionId(key))
                    val audioItem = mediaItem.buildUpon().setUri(audioKey).setCustomCacheKey(audioKey).build()
                    return MergingMediaSource(
                        /* adjustPeriodTimeOffsets = */ true,
                        /* clipDurations = */ true,
                        default.createMediaSource(mediaItem),
                        default.createMediaSource(audioItem),
                    )
                }
                return default.createMediaSource(mediaItem)
            }
        }
    }

    private fun createRenderersFactory() =
        object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ) = DefaultAudioSink
                .Builder(this@MusicService)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessorChain(
                    DefaultAudioSink.DefaultAudioProcessorChain(
                        emptyArray(),
                        SilenceSkippingAudioProcessor(2_000_000, 20_000, 256),
                        SonicAudioProcessor(),
                    ),
                ).build()
        }

    override fun onPlaybackStatsReady(
        eventTime: AnalyticsListener.EventTime,
        playbackStats: PlaybackStats,
    ) {
        val mediaItem = eventTime.timeline.getWindow(eventTime.windowIndex, Timeline.Window()).mediaItem

        // Video mode (I4): a rendition swap ends this PlaybackStats session mid-listen, firing this
        // callback. The accumulator SUPPRESSES a swap-ended session (stashing its play time) and EMITS
        // the accumulated total once at the real end — so an audio↔video toggle never double-fires the
        // `play` event or the history insert for one listen.
        val listen = videoModeController.onStatsReady(mediaItem.mediaId, playbackStats.totalPlayTimeMs)
        if (listen is ListenAccumulator.Result.Suppress) return
        val totalPlayTimeMs = (listen as ListenAccumulator.Result.Emit).totalMs

        // Anonymous telemetry (docs/tracking/README.md): one event per listen, when it ends —
        // EVERY listen however short (a 5-second skip is the negative signal the algorithm needs;
        // the server applies any qualification gate at analysis time). totalPlayTimeMs is the
        // accumulated actual play time: pauses excluded, seek-backs not double-counted. A session
        // with ZERO play time is not a listen — a restored persisted queue opens a stats session
        // for the current item without the user ever pressing play; those phantoms must not count.
        if (totalPlayTimeMs > 0) {
            Tracker.play(
                videoId = mediaItem.mediaId,
                secs = (totalPlayTimeMs / 1000L).toInt(),
                dur = mediaItem.metadata?.duration?.takeIf { it > 0 },
                source = Tracker.playSources.sourceFor(mediaItem.mediaId),
            )
        }

        if (totalPlayTimeMs >= (
                    dataStore[HistoryDuration]?.times(1000f)
                        ?: 10000f
                    ) &&
            !dataStore.get(PauseListenHistoryKey, false)
        ) {
            database.query {
                incrementTotalPlayTime(songId = mediaItem.mediaId, playTime = totalPlayTimeMs)
                try {
                    insert(
                        Event(
                            songId = mediaItem.mediaId,
                            timestamp = LocalDateTime.now(),
                            playTime = totalPlayTimeMs,
                        ),
                    )
                } catch (_: SQLException) {
                }
            }

            // The view beacon moved to the WatchTimeReporter session (playback ping at play START +
            // watchtime pings, one cpn per listen — the handoff spec). No end-of-listen ping anymore:
            // firing one here would double-report the session.
        }
    }

    /**
     * Broadcast pause = stop: on resume, rejoin the LIVE position (handoff par. 5) - a station that
     * resumes where it paused is a playlist.
     */
    private fun resyncStationOnResume() {
        (currentQueue as? StationQueue)?.let { resyncStationPlayback(it) }
    }

    /**
     * THE bidirectional broadcast resync (every station drift path funnels here - boundary
     * transitions, pause-resume, error skips, STATE_ENDED):
     *  - finds the queued slot that is ON-AIR by wall clock (never scanning backward past the
     *    current index into already-played slots) and seeks to its live offset when off by more
     *    than the drift tolerance;
     *  - if the landing slot has NOT started yet (we ran ahead: an error/blocked skip started it
     *    early), it WAITS - pauses and resumes exactly at the slot's startMs (the addendum's
     *    sanctioned handling), so one bad slot can never leave the listener permanently ahead;
     *  - if the on-air slot cannot be played here, it waits for the next queued slot the same way;
     *  - if NOTHING queued is on-air or still to come (paused past the runway, stale schedule), it
     *    re-tunes ([retuneStation]) - the flow a card tap runs, which also recovers STATE_ENDED.
     * The decision is the pure [stationResync].
     */
    private fun resyncStationPlayback(station: StationQueue) {
        // Its tune-in is still loading: the player holds the previous items, the next load re-syncs.
        if (!station.tunedIn) return
        val nowMs = System.currentTimeMillis()
        val slots = (0 until player.mediaItemCount).map { index ->
            val mediaId = player.getMediaItemAt(index).mediaId
            StationSlotState(station.onAirOffsetMs(mediaId, nowMs), station.msUntilSlotStarts(mediaId, nowMs))
        }
        when (val action = stationResync(slots, player.currentMediaItemIndex, player.currentPosition)) {
            StationResync.Stay -> Unit
            is StationResync.Seek -> player.seekTo(action.index, action.positionMs)
            // Nothing playable is on-air: hold on the next slot until its startMs instead of drifting
            // ahead. That is the current slot when we are ahead (after an error/blocked skip), or a later
            // one when the on-air slot cannot be played here (re-tuning would only rejoin it).
            is StationResync.WaitFor -> {
                if (action.index != player.currentMediaItemIndex) {
                    player.seekTo(action.index, 0)
                    // the failed slot left the player idle (skipOnError pauses once its budget is spent)
                    if (player.playbackState == STATE_IDLE) player.prepare()
                    if (action.untilStartMs <= STATION_MAX_DRIFT_MS) player.play()
                }
                if (action.untilStartMs > STATION_MAX_DRIFT_MS) {
                    val slotId = player.getMediaItemAt(action.index).mediaId
                    player.pause()
                    player.seekTo(0)
                    stationWaitJob?.cancel()
                    stationWaitJob = scope.launch(SilentHandler) {
                        delay(action.untilStartMs)
                        if (currentQueue === station && player.currentMediaItem?.mediaId == slotId) {
                            player.play()
                        }
                    }
                }
            }
            // Past the whole runway (long pause / stale schedule): re-tune exactly like a card tap.
            StationResync.Retune -> retuneStation(station)
        }
    }

    private var stationWaitJob: Job? = null

    /** When the last re-tune started (elapsed realtime), for the minimum gap between re-tunes. */
    private var lastStationRetuneAtMs: Long? = null

    /**
     * Re-tunes [station] (one `/station` fetch), never sooner than [STATION_RETUNE_MIN_INTERVAL_MS] after
     * the previous re-tune: a request inside that window is held and runs once at its end. The new queue
     * inherits the slots that already failed here, so it does not rejoin a dead on-air slot.
     */
    private fun retuneStation(station: StationQueue) {
        val nowMs = SystemClock.elapsedRealtime()
        val delayMs = stationRetuneDelayMs(lastStationRetuneAtMs, nowMs)
        if (delayMs > 0) {
            stationWaitJob?.cancel()
            stationWaitJob = scope.launch(SilentHandler) {
                delay(delayMs)
                if (currentQueue === station) retuneStation(station)
            }
            return
        }
        lastStationRetuneAtMs = nowMs
        playQueue(StationQueue(station.stationId, this, station.unplayableIds()))
    }

    /**
     * A queue mutation (Play next / Add to queue) is incompatible with a broadcast - it turns the
     * player content into an ordinary list, so broadcast mode must END here: without this,
     * currentQueue latched as the station forever (LIVE bar stuck, skips disabled everywhere, and
     * the saveQueueToDisk guard silently disabling queue persistence for the rest of the process).
     */
    private fun exitStationOnQueueMutation() {
        if (currentQueue is StationQueue) {
            stationWaitJob?.cancel()
            currentQueue = EmptyQueue
        }
    }

    /**
     * A persisted snapshot that cannot be read (a layout from an older build, a torn write) is reported
     * once and deleted: left in place it was re-read and re-reported on every launch until a save happened
     * to replace it. A missing file is a first run and stays quiet.
     */
    private fun discardUnreadablePersistFile(name: String, failure: Throwable) {
        if (failure is FileNotFoundException) return
        // a class that no longer exists: the file was written by an old build whose class names were
        // obfuscated. Nothing to fix; the file is dropped like any other unreadable one.
        if (failure !is ClassNotFoundException) reportException(failure)
        runCatching { AtomicFile(filesDir.resolve(name)).delete() }
    }

    /**
     * Persists the queue/player-state snapshots. The player is read on the caller (main)
     * thread; by default the serialization + disk writes are offloaded to [queuePersistScope] so the
     * periodic save never spikes the main thread. [blocking] = true runs the write through that scope
     * and joins it, for teardown ([onDestroy]), where the write must complete before the process ends.
     */
    private fun saveQueueToDisk(blocking: Boolean = false) {
        if (player.mediaItemCount == 0) {
            return
        }
        // A broadcast is never persisted: restoring a station paused at a stale position is the
        // exact "playlist, not a station" failure the contract forbids (pause = stop; resume = live).
        if (currentQueue is StationQueue) {
            return
        }

        // Save current queue with proper type information
        val persistQueue = currentQueue.toPersistQueue(
            title = queueTitle,
            items = player.mediaItems.mapNotNull { it.metadata },
            mediaItemIndex = player.currentMediaItemIndex,
            position = player.currentPosition
        )

        // Save player state
        val persistPlayerState = PersistPlayerState(
            playWhenReady = player.playWhenReady,
            repeatMode = player.repeatMode,
            shuffleModeEnabled = player.shuffleModeEnabled,
            volume = player.volume,
            currentPosition = player.currentPosition,
            currentMediaItemIndex = player.currentMediaItemIndex,
            playbackState = player.playbackState
        )

        // The heavy queue file changes only on a content edit; the tiny player-state file writes
        // whenever the state MOVED (playing advances position every tick; a paused idle service
        // skips both files entirely). Teardown always writes both. Decisions are the pure, tested
        // QueuePersist helpers; the diff basis is always the last WRITTEN snapshot.
        val queueSignature = QueuePersist.signature(persistQueue.items.map { it.id }, persistQueue.title)
        val queueToWrite = persistQueue.takeIf {
            QueuePersist.shouldWrite(blocking, queueSignature, lastPersistedQueueSignature)
        }
        val stateToWrite = persistPlayerState.takeIf {
            blocking || queueToWrite != null ||
                QueuePersist.playerStateChanged(lastPersistedPlayerState, persistPlayerState)
        }
        if (queueToWrite != null) lastPersistedQueueSignature = queueSignature
        if (stateToWrite != null) lastPersistedPlayerState = stateToWrite

        // Snapshots are captured above on the caller (main) thread — player state must be read there.
        // The Java-serialization + disk writes are the expensive part and move off the main thread,
        // except on teardown where the write must finish before the process dies. The teardown write
        // still goes THROUGH the single-threaded scope (joined, not inline): writing inline would
        // race a still-in-flight periodic write — concurrent truncating writes corrupt the file
        // (restore's runCatching silently drops the queue), and a stale async snapshot finishing
        // last would roll the persisted position back. Queued FIFO behind it, neither can happen.
        if (blocking) {
            runBlocking {
                queuePersistScope.launch {
                    writePersistedSnapshots(queueToWrite, stateToWrite)
                }.join()
            }
        } else if (queueToWrite != null || stateToWrite != null) {
            queuePersistScope.launch {
                writePersistedSnapshots(queueToWrite, stateToWrite)
            }
        }
    }

    /**
     * Serializes the queue snapshots to disk. Runs on [queuePersistScope] (single-threaded, off-main),
     * or through it (joined) on teardown. A null [persistQueue]/[persistPlayerState] skips that file
     * (content unchanged since the last write — see the decision helpers in [QueuePersist]).
     */
    private fun writePersistedSnapshots(
        persistQueue: PersistQueue?,
        persistPlayerState: PersistPlayerState?,
    ) {
        if (persistQueue != null) writeSnapshotAtomically(PERSISTENT_QUEUE_FILE, persistQueue)
        if (persistPlayerState != null) writeSnapshotAtomically(PERSISTENT_PLAYER_STATE_FILE, persistPlayerState)
    }

    /**
     * One snapshot write, ATOMIC (write-to-temp + rename via [AtomicFile]): a process kill or power
     * loss mid-write must leave the previous good file behind, never a truncated one — restore's
     * runCatching would otherwise silently drop the queue, the exact loss (issue #515) this
     * persistence exists to prevent. The single-threaded scope serializes writERS; this makes each
     * individual write all-or-nothing. Reads must go through [AtomicFile.openRead] for the rollback.
     */
    private fun writeSnapshotAtomically(fileName: String, payload: Any) {
        val atomicFile = AtomicFile(filesDir.resolve(fileName))
        runCatching {
            val fos = atomicFile.startWrite()
            try {
                val oos = ObjectOutputStream(fos)
                oos.writeObject(payload)
                oos.flush()
                atomicFile.finishWrite(fos)
            } catch (e: Exception) {
                atomicFile.failWrite(fos)
                throw e
            }
        }.onFailure {
            reportException(it)
        }
    }

    override fun onDestroy() {
        // ALWAYS SAVE: flush the current episode's position before the player is released, so a
        // swipe-kill still resumes next time.
        episodePositionTracker.onDestroyFlush()
        yidScreenController.stop()
        // Best-effort final watchtime ping for the in-flight listen (the scope may not outlive us,
        // but the enqueue is synchronous and the consumer usually drains before teardown).
        watchTimeReporter.onDestroy()
        // Do NOT cancel deferredStatsScope here: the offline consumer resumes AFTER onDestroy returns
        // and enqueues onto this scope, so cancelling would silently drop the very offline listen the
        // queue exists to recover. The scope dies with the process anyway (nothing to clean up).
        if (dataStore.get(PersistentQueueKey, true)) {
            saveQueueToDisk(blocking = true)
        }
        // Tear down any active cast session so the receiver doesn't keep playing an orphaned stream
        // after the service dies. Clear onDisconnect first so the async Disconnected callback can't
        // seek/prepare the player we're about to release. (sender-sdk 0.4.0's NsdDeviceDiscoverer has
        // no stop API, so the NSD discovery itself can't be halted here.)
        discoveryHandler.onDisconnect = null
        discoveryHandler.connectedDevice?.let { device ->
            runCatching { device.stopPlayback() }
            runCatching { device.disconnect() }
        }
        // After the receiver is told to stop: nothing will fetch through the relay anymore.
        stopCastRelay()
        connectivityObserver.unregister()
        abandonAudioFocus()
        releaseLoudnessEnhancer()
        // Stop the widget ticker before releasing the player so a stray tick can't touch it.
        widgetTickerJob?.cancel()
        // Issue #109, the in-flight post: media3 builds its notification ASYNCHRONOUSLY, and a
        // callback that lands after this service is gone (the artwork load for a track that had
        // just started, a state change right before a task clear) re-posts a notification nothing
        // can remove. media3 invalidates its pending callbacks only inside its own removal path
        // (it advances the notification sequence there), and that path runs for a session that is
        // no longer added to the service - so remove the session first and let media3 remove the
        // notification itself, before the session is released: its removal path stops the foreground and
        // cancels the notification, plus the invalidation this service cannot do by hand.
        if (isSessionAdded(mediaSession)) {
            removeSession(mediaSession)
            super.onUpdateNotification(mediaSession, /* startInForegroundRequired = */ false)
        }
        mediaSession.release()
        player.removeListener(this)
        player.removeListener(sleepTimer)
        player.release()
        // After the player is gone: destroy any live SABR streams (kills their drain threads and frees
        // their spool buffers). Without this, a service destroy with a stream still registered left
        // a daemon thread POSTing to googlevideo with both buffers pinned for the life of the process.
        com.jtech.zemer.playback.sabr.SabrStreamRegistry.clear()
        com.jtech.zemer.playback.sabr.SabrVideoRegistry.clear()
        stopForeground(STOP_FOREGROUND_REMOVE)
        isRunning = false
        super.onDestroy()
    }

    // Resume-shortcut state (#508), see ResumeShortcut. Main thread only (scope is Main).
    private var queueRestoreInFlight = false
    private var resumeWhenRestored = false

    private fun onQueueRestored() {
        queueRestoreInFlight = false
        if (resumeWhenRestored) {
            resumeWhenRestored = false
            resumePlayback()
        }
    }

    // The skips of every control outside the app's own UI (the widget, a YidScreen home). The local skip
    // advances the queue, whose media-item transition reloads the receiver while casting. A broadcast has no
    // transport, and these reach the raw player past the session's command mask, so they are dropped there.
    fun skipNext() {
        if (currentQueue !is StationQueue) player.seekToNext()
    }

    /**
     * seekToPreviousMediaItem when casting: the local clock is meaningless remotely, so seekToPrevious's
     * "restart current track if >3s in" would misfire.
     */
    fun skipPrevious() {
        if (currentQueue is StationQueue) return
        if (discoveryHandler.isConnected) player.seekToPreviousMediaItem() else player.seekToPrevious()
    }

    /**
     * ACTION_RESUME_PLAYBACK from the launcher shortcut's trampoline (#508), or Play on a YidScreen home:
     * resume in the background without opening the UI. Media3 promotes the service to the foreground once
     * playback starts.
     */
    fun resumePlayback() {
        when (ResumeShortcut.decide(queueRestoreInFlight, player.mediaItemCount)) {
            ResumeShortcut.Action.WAIT_FOR_RESTORE -> resumeWhenRestored = true
            ResumeShortcut.Action.NOTHING_TO_RESUME -> toast(R.string.nothing_to_resume)
            ResumeShortcut.Action.PLAY -> {
                // While casting the receiver plays, not the local player - the same routing the
                // widget's play control uses; a bare local play() would sound alongside the receiver.
                if (discoveryHandler.isConnected) {
                    discoveryHandler.play()
                    return
                }
                // A queue the player dropped (an error) or played to its end needs re-preparing or
                // rewinding before play() does anything.
                when (player.playbackState) {
                    STATE_IDLE -> player.prepare()
                    STATE_ENDED -> player.seekTo(0, 0L)
                }
                player.play()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every explicit start (widget, media button, the activity, a sticky restart) is intent;
        // only a bare bind (the post-boot scanner) is not. See userIntentSeen.
        markUserIntent()
        when (intent?.action) {
            ACTION_RESUME_PLAYBACK -> resumePlayback()
            MusicWidget.ACTION_PLAY_PAUSE -> {
                if (discoveryHandler.isConnected) {
                    // isRemotePlaying falls back to the play intent before the receiver's first state
                    // report, matching the widget's rendered icon (widgetIsPlaying).
                    if (discoveryHandler.isRemotePlaying()) {
                        discoveryHandler.pause()
                    } else {
                        discoveryHandler.play()
                    }
                } else if (player.isPlaying) {
                    player.pause()
                } else {
                    player.play()
                }
            }
            MusicWidget.ACTION_NEXT -> skipNext()
            MusicWidget.ACTION_PREV -> skipPrevious()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    // media3 answers its own session/browser binds (the post-boot scanner among them); only the
    // app's own UI gets the in-app binder, and that IS user intent.
    override fun onBind(intent: Intent?) = super.onBind(intent) ?: binder.also { markUserIntent() }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Issue #109: when "stop music on task clear" is enabled, swiping the app away from recents
        // must stop playback and dismiss the media notification. A foreground media service keeps
        // both alive while playing, so the notification otherwise lingered until force-stop. This is
        // the canonical hook for a recents-swipe (more reliable than the Activity's onDestroy).
        // onDestroy() still persists the queue first, so resume state is kept for next launch.
        if (dataStore.get(StopMusicOnTaskClearKey, false)) {
            // While casting, a bare local pause() leaves the receiver playing (its own socket + the
            // relay keep the stream alive), so end the cast session too — otherwise "stop on task
            // clear" wouldn't actually stop the music. disconnect() stops receiver playback and drops
            // the session; the local player is recovered paused via onDisconnect before it's torn down.
            if (CastPlayback.shouldEndCastOnTaskClear(true, discoveryHandler.isConnected)) {
                discoveryHandler.disconnect()
            }
            // Order matters (issue #109, the "notification doesn't go off" half): media3 builds its
            // notification ASYNCHRONOUSLY, so pause() used to schedule a paused-notification post,
            // stopForeground(REMOVE) removed the foreground one, and the scheduled post then landed
            // on the dead service as a zombie only a force-stop cleared. The veto is raised BEFORE
            // pause() so nothing is scheduled, then the notification is removed both ways media3
            // itself removes one (stopForeground(REMOVE) AND cancel(), needed on all API levels).
            stoppingOnTaskClear = true
            player.pause()
            stopForeground(STOP_FOREGROUND_REMOVE)
            NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
            stopSelf()
            // A post already in flight when the task was cleared (media3's artwork load for a track
            // that had just started) can still land after the cancel above, and the service may
            // outlive stopSelf() while a client stays bound, so onDestroy's invalidation may never
            // run. One bounded second cancel, only while nothing has re-engaged: any bind, start
            // command or play clears the flag first, so a notification the user asked for is never
            // touched by it.
            android.os.Handler(mainLooper).postDelayed(
                { if (stoppingOnTaskClear) NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID) },
                TASK_CLEAR_LATE_POST_WINDOW_MS,
            )
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = mediaSession

    inner class MusicBinder : Binder() {
        val service: MusicService
            get() = this@MusicService
    }

    companion object {
        // Background resume from the launcher shortcut (#508): ResumePlaybackActivity starts the
        // service with this action and finishes, so playback resumes without opening the app UI.
        const val ACTION_RESUME_PLAYBACK = "com.jtech.zemer.action.RESUME_PLAYBACK"
        const val ROOT = "root"
        const val SONG = "song"
        const val ARTIST = "artist"
        const val ALBUM = "album"
        const val PLAYLIST = "playlist"
        const val YOUTUBE_PLAYLIST = "youtube_playlist"
        const val SEARCH = "search"
        const val SHUFFLE_ACTION = "__shuffle__"

        const val CHANNEL_ID = "music_channel_01"
        const val NOTIFICATION_ID = 888

        /** How long after a task clear a media3 post that was already in flight may still land. */
        private const val TASK_CLEAR_LATE_POST_WINDOW_MS = 2_000L
        // Clients whose streams run the cipher — only these have a meaningful player hash to report
        // on the telemetry `play` event (mirrors ShowMediaInfo's isWebStream set).
        val WEB_STREAM_CLIENTS = setOf("WEB_REMIX", "WEB_CREATOR", "TVHTML5", "TVHTML5_SIMPLY", "MWEB", "WEB")
        const val CHUNK_LENGTH = 512 * 1024L
        // How long after a video→audio revert a player error is treated as the revert's own transient
        // re-prepare failure (recover via URL refresh) rather than a normal unrecoverable error.
        private const val REVERT_RECOVERY_WINDOW_MS = 6_000L
        const val PERSISTENT_QUEUE_FILE = "persistent_queue.data"
        const val PERSISTENT_PLAYER_STATE_FILE = "persistent_player_state.data"
        /** Lyrics prefetch yields the first seconds of a track start to the stream resolution (see the collector). */
        const val LYRICS_PREFETCH_DELAY_MS = 3_000L

        // Constants for audio normalization
        private const val MAX_GAIN_MB = 800 // Maximum gain in millibels (8 dB)
        private const val MIN_GAIN_MB = -800 // Minimum gain in millibels (-8 dB)

        private const val TAG = "MusicService"

        @Volatile
        var isRunning: Boolean = false
    }
}
