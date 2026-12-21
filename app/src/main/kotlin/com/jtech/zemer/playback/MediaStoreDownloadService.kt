@file:OptIn(FlowPreview::class)

package com.jtech.zemer.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.jtech.zemer.R
import com.jtech.zemer.utils.hasNotificationPermission
import timber.log.Timber
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.pow

/**
 * Foreground service for MediaStore downloads that shows persistent notifications
 * with download progress and allows user to cancel downloads.
 */
@AndroidEntryPoint
class MediaStoreDownloadService : Service() {

    @Inject
    lateinit var downloadManager: MediaStoreDownloadManager

    @Inject
    lateinit var database: com.jtech.zemer.db.MusicDatabase

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var notificationManager: NotificationManager
    // The progress notification now shown, so a repeated start re-posts it instead of "Preparing".
    @Volatile
    private var ongoing: Notification? = null
    @Volatile
    private var lastStartId = 0
    private var lastCompletedCount = 0

    companion object {
        private const val NOTIFICATION_CHANNEL_ID = "mediastore_download"
        private const val NOTIFICATION_ID = 100

        const val ACTION_CANCEL_DOWNLOAD = "com.jtech.zemer.CANCEL_DOWNLOAD"
        const val EXTRA_SONG_ID = "song_id"

        fun start(context: Context) {
            if (!hasNotificationPermission(context)) {
                Timber.w("Notification permission missing; skipping MediaStoreDownloadService start")
                return
            }
            val intent = Intent(context, MediaStoreDownloadService::class.java)
            kotlin.runCatching { context.startForegroundService(intent) }.onFailure {
                // Android 12+ refuses a foreground start while the app is in the background (a download
                // enqueued from playback or sync): the download still runs, only without the notification.
                if (isForegroundStartRefusal(it)) Timber.w(it, "Download service start not allowed in the background")
                else Timber.e(it, "Failed to start MediaStoreDownloadService")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        if (!hasNotificationPermission(this)) {
            stopSelf()
            return
        }

        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        createNotificationChannel()

        // CRITICAL: Start foreground immediately to avoid ANR
        ensureForegroundService()

        // Observe download states and update notifications
        // Debounce to avoid notification rate limiting (max ~5/sec allowed by Android)
        scope.launch {
            downloadManager.downloadStates
                .debounce(250) // Update at most 4 times per second
                .onEach { states -> updateNotification(states) }
                .collect()
        }
    }

    /**
     * Enters foreground mode. MUST run in onCreate and in EVERY onStartCommand: a startForegroundService()
     * call the system still counts as unanswered kills the app (ForegroundServiceDidNotStartInTimeException),
     * and the service cannot tell which starts those are, so it answers every one.
     */
    private fun ensureForegroundService() {
        runCatching {
            val notification = ongoing ?: createInitialNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            Timber.e(it, "Failed to enter foreground; stopping service to avoid ANR")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // CRITICAL: Must call startForeground immediately to avoid ANR
        ensureForegroundService()
        lastStartId = startId

        // Handle cancel action from notification
        when (intent?.action) {
            ACTION_CANCEL_DOWNLOAD -> {
                val songId = intent.getStringExtra(EXTRA_SONG_ID)
                if (songId != null) {
                    downloadManager.cancelDownload(songId)
                }
            }
        }

        // A start that arrives with nothing left to do (its downloads already failed) gets no state change
        // to stop it, so it stops itself.
        if (downloadManager.downloadStates.value.values.none { it.isActive() }) stopSelf(startId)

        return START_STICKY
    }

    // Android 15+ calls onTimeout once the dataSync foreground time limit is used up; the service must stop
    // within seconds or the process is killed (ForegroundServiceDidNotStopInTimeException). Failed downloads
    // offer Retry, which the user can tap once the app is in the foreground again.
    override fun onTimeout(startId: Int, fgsType: Int) {
        Timber.w("Download service hit the foreground time limit; failing pending downloads")
        downloadManager.failAll(getString(R.string.download_stopped_by_system))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.download_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.download_channel_desc)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun createInitialNotification(): Notification {
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle(getString(R.string.download_preparing))
            .setSmallIcon(R.drawable.download)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun MediaStoreDownloadManager.DownloadState.isActive() =
        status == MediaStoreDownloadManager.DownloadState.Status.DOWNLOADING ||
            status == MediaStoreDownloadManager.DownloadState.Status.QUEUED

    private suspend fun updateNotification(states: Map<String, MediaStoreDownloadManager.DownloadState>) {
        val activeDownloads = states.values.filter { it.isActive() }

        val completedCount = states.values.count { it.status == MediaStoreDownloadManager.DownloadState.Status.COMPLETED }

        if (activeDownloads.isEmpty()) {
            if (completedCount > lastCompletedCount) {
                notificationManager.notify(
                    NOTIFICATION_ID,
                    NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                        .setContentTitle(getString(R.string.downloaded_songs))
                        .setContentText(getString(R.string.download_complete))
                        .setSmallIcon(R.drawable.download)
                        .setAutoCancel(true)
                        .setPriority(NotificationCompat.PRIORITY_LOW)
                        .build()
                )
            }
            lastCompletedCount = completedCount
            ongoing = null
            // Not while a newer start is still on its way: stopping before it has had its startForeground
            // kills the app. The system refuses this stop then, and that start runs the idle check itself.
            // [states] is a debounced snapshot, so the id is read BEFORE the live state is checked: a download
            // queued since then either shows in the live state or arrived with a newer start id.
            val startId = lastStartId
            if (downloadManager.downloadStates.value.values.none { it.isActive() }) stopSelf(startId)
            return
        }

        val notification = if (activeDownloads.size == 1) {
            // Single download - show detailed progress
            createSingleDownloadNotification(activeDownloads.first())
        } else {
            // Multiple downloads - show summary
            createMultipleDownloadsNotification(activeDownloads)
        }

        ongoing = notification
        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    private suspend fun createSingleDownloadNotification(
        state: MediaStoreDownloadManager.DownloadState
    ): Notification {
        val song = database.song(state.songId).first()
        val title = song?.song?.title ?: "Unknown"
        val artist = song?.artists?.firstOrNull()?.name ?: "Unknown Artist"

        val progress = (state.progress * 100).toInt()
        val progressLabel = when {
            state.totalBytes > 0 -> {
                val downloaded = formatBytes(state.bytesDownloaded)
                val total = formatBytes(state.totalBytes)
                "$downloaded / $total"
            }
            state.bytesDownloaded > 0 -> formatBytes(state.bytesDownloaded)
            else -> null
        }

        val cancelIntent = Intent(this, MediaStoreDownloadService::class.java).apply {
            action = ACTION_CANCEL_DOWNLOAD
            putExtra(EXTRA_SONG_ID, state.songId)
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            state.songId.hashCode(),
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusText = when (state.status) {
            MediaStoreDownloadManager.DownloadState.Status.QUEUED -> getString(R.string.download_queued)
            MediaStoreDownloadManager.DownloadState.Status.DOWNLOADING -> getString(R.string.downloading_to_device)
            else -> ""
        }

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(listOfNotNull("$artist • $statusText".takeIf { statusText.isNotEmpty() }, progressLabel).joinToString("  ·  "))
            .setSmallIcon(R.drawable.download)
            .setProgress(100, progress, state.progress == 0f && state.status == MediaStoreDownloadManager.DownloadState.Status.DOWNLOADING)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                R.drawable.close,
                getString(android.R.string.cancel),
                cancelPendingIntent
            )
            .build()
    }

    private fun createMultipleDownloadsNotification(
        downloads: List<MediaStoreDownloadManager.DownloadState>
    ): Notification {
        val downloadingCount = downloads.count { it.status == MediaStoreDownloadManager.DownloadState.Status.DOWNLOADING }
        val queuedCount = downloads.count { it.status == MediaStoreDownloadManager.DownloadState.Status.QUEUED }

        val title = when {
            downloadingCount > 0 && queuedCount > 0 ->
                getString(R.string.downloading_and_queued, downloadingCount, queuedCount)
            downloadingCount > 0 ->
                getString(R.string.downloading_songs, resources.getQuantityString(R.plurals.n_song, downloadingCount, downloadingCount))
            else ->
                getString(R.string.songs_queued, resources.getQuantityString(R.plurals.n_song, queuedCount, queuedCount))
        }

        val avgProgress = downloads
            .filter { it.status == MediaStoreDownloadManager.DownloadState.Status.DOWNLOADING }
            .map { it.progress }
            .average()
            .let { if (it.isNaN()) 0.0 else it }
            .toFloat()

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(getString(R.string.download_in_progress))
            .setSmallIcon(R.drawable.download)
            .setProgress(100, (avgProgress * 100).toInt(), avgProgress == 0f)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(units.indices)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        val formatted = if (value >= 100) "${value.toInt()}" else String.format("%.1f", value)
        return "$formatted ${units[digitGroups]}"
    }
}
