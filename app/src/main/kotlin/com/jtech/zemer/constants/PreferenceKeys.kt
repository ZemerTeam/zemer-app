@file:Suppress("unused")

package com.jtech.zemer.constants

import androidx.annotation.StringRes
import com.jtech.zemer.R
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.time.LocalDateTime
import java.time.ZoneOffset

// Audio source mode. Absent/DIRECT for every normal user (Google + anonymous login); RELAY only when the
// user opts into the login-less "I have a filter" mode. Read as an enum via [PlaybackMode].
val PlaybackModeKey = stringPreferencesKey("playbackMode")

// A random per-install id sent ONLY to the relay (header `x-zemer-device`) so it can count distinct relay
// users per filter. Deliberately SEPARATE from TrackingDeviceIdKey: the relay pairs it with the request's
// filter-egress IP, and keeping it relay-only means that pairing can never join the PII-free zemer-stats
// listening history. See handoff-docs/zemer-app-relay-device-id-request.md (option B).
val RelayDeviceIdKey = stringPreferencesKey("relayDeviceId")

val DynamicThemeKey = booleanPreferencesKey("dynamicTheme")
// Legacy boolean high-refresh toggle. Superseded by [RefreshRateModeKey]; kept declared only so the
// one-time migration can read whether a user had explicitly turned it off. Do not read it elsewhere.
val EnableHighRefreshRateKey = booleanPreferencesKey("enableHighRefreshRate")
// Display refresh-rate policy: SYSTEM (no forced rate, adaptive - the default), STANDARD (~60Hz), or
// HIGH (force the highest rate at the current resolution). Read via [RefreshRateMode].
val RefreshRateModeKey = stringPreferencesKey("refreshRateMode")
val SelectedThemeColorKey = intPreferencesKey("selectedThemeColor")
val DarkModeKey = stringPreferencesKey("darkMode")
val PureBlackKey = booleanPreferencesKey("pureBlack")
val DensityScaleKey = floatPreferencesKey("density_scale_factor")
val CustomDensityScaleKey = floatPreferencesKey("custom_density_scale_value")
val DefaultOpenTabKey = stringPreferencesKey("defaultOpenTab")
val HomeContentTabKey = stringPreferencesKey("homeContentTab")
val BottomNavigationBarEnabledKey = booleanPreferencesKey("bottomNavigationBarEnabled")
val SlimNavBarKey = booleanPreferencesKey("slimNavBar")
val BottomNavigationItemsKey = stringPreferencesKey("bottomNavigationItems")
// One-time flag: the "artists" tab was removed from the default bottom-nav set (surfaced inside Search
// instead). Existing users who explicitly customized their bar keep a saved "artists" entry, so a single
// startup migration strips it once. Re-adding it from Settings afterward sticks (the flag never re-runs).
val BottomNavArtistsRemovedKey = booleanPreferencesKey("bottom_nav_artists_removed")
val RecognizeMusicFabKey = booleanPreferencesKey("recognizeMusicFab")
val GridItemsSizeKey = stringPreferencesKey("gridItemSize")
val SliderStyleKey = stringPreferencesKey("sliderStyle")
val SwipeToSongKey = booleanPreferencesKey("SwipeToSong")
val SwipeToRemoveSongKey = booleanPreferencesKey("SwipeToRemoveSong")
val FloatingMiniPlayerKey = booleanPreferencesKey("floatingMiniPlayerEnabled")
val CastEnabledKey = booleanPreferencesKey("castEnabled")
val YidScreenAllowControlKey = booleanPreferencesKey("yidScreenAllowControl")
val YidScreenWifiOnlyKey = booleanPreferencesKey("yidScreenWifiOnly")
val YidScreenPausedKey = booleanPreferencesKey("yidScreenPaused")
val HidePlayerThumbnailKey = booleanPreferencesKey("hidePlayerThumbnail")
val CropAlbumArtKey = booleanPreferencesKey("cropAlbumArt")
val SeekExtraSeconds = booleanPreferencesKey("seekExtraSeconds")
val ButtonDpadRightKey = intPreferencesKey("buttonDpadRight")
val ButtonDpadLeftKey = intPreferencesKey("buttonDpadLeft")
val ButtonDpadUpKey = intPreferencesKey("buttonDpadUp")
val ButtonDpadDownKey = intPreferencesKey("buttonDpadDown")
val ButtonDpadCenterKey = intPreferencesKey("buttonDpadCenter")

enum class DensityScale(val value: Float, @StringRes val labelRes: Int) {
    NATIVE(1.0f, R.string.density_label_native),
    COMPACT(0.75f, R.string.density_label_compact),
    VERY_COMPACT(0.65f, R.string.density_label_very_compact),
    ULTRA_COMPACT(0.55f, R.string.density_label_ultra_compact),
    CUSTOM(-1f, R.string.density_label_custom);

    companion object {
        fun fromValue(value: Float): DensityScale = entries.find { it.value == value } ?: CUSTOM
    }
}

enum class SliderStyle {
    DEFAULT,
    SQUIGGLY,
    SLIM,
}

// Display refresh-rate policy (see RefreshRateSelection). SYSTEM leaves the rate unforced so the OS
// runs adaptive refresh (high while interacting, low when idle) and is the default; STANDARD pins
// ~60Hz for battery; HIGH forces the highest rate at the current resolution.
enum class RefreshRateMode(@StringRes val labelRes: Int) {
    SYSTEM(R.string.refresh_rate_system),
    STANDARD(R.string.refresh_rate_standard),
    HIGH(R.string.refresh_rate_high),
}

const val SYSTEM_DEFAULT = "SYSTEM_DEFAULT"
val AppLanguageKey = stringPreferencesKey("appLanguage")
val EnableZemerLyricsKey = booleanPreferencesKey("enableZemerLyrics")     // the Zemer resolver (first in the chain)
val EnableSimpMusicKey = booleanPreferencesKey("enableSimpMusic")
val EnableLrcLibKey = booleanPreferencesKey("enableLrclib")
val EnableYouTubeLyricsKey = booleanPreferencesKey("enableYouTubeLyrics")   // YouTube subtitles + the Music lyrics tab (low trust: served only when no trusted provider answered)
val LyricsProviderOrderKey = stringPreferencesKey("lyricsProviderOrder")   // comma-separated LyricsProviderRegistry names; blank = default order
val YtmSyncKey = booleanPreferencesKey("ytmSync")
// Persisted snapshot of the server's blockedContentIds list (newline-joined), loaded at startup so the
// blocklist is active before the first sync of the session and survives offline launches.
val BlockedContentIdsKey = stringPreferencesKey("blockedContentIds")
// Persisted Music Status source config: the raw /status-sources JSON + the last-synced EFFECTIVE integer
// version (endpoint-capped). Loaded at startup so the last-good (server-driven) filter config survives
// restarts / offline. There is NO baked-in fallback (server-only design): with neither a persisted nor a
// fresh config the feature simply stays hidden until the first successful sync.
val StatusSourcesConfigKey = stringPreferencesKey("statusSourcesConfig")
val StatusSourcesVersionKey = longPreferencesKey("statusSourcesVersion")
val CheckForUpdatesKey = booleanPreferencesKey("checkForUpdates")
val NightlyUpdatesKey = booleanPreferencesKey("nightlyUpdates") // opt-in nightly update channel
// Last nightly build announced via the startup snackbar, so each nightly is announced only once.
val LastNightlyAnnouncedKey = stringPreferencesKey("lastNightlyAnnounced")
val InstallerTypeKey = intPreferencesKey("installerType") // InstallerType ordinal
val LastWhitelistVersionKey = longPreferencesKey("lastWhitelistVersion")
// One-time gate: false until a full whitelist fetch has populated the v35 displayName/altName columns
// (MIGRATION_34_35 adds them NULL). While false, the sync bypasses the version-gated fast path so an
// already-synced install backfills the split names on its first sync after updating, without waiting
// for a server whitelist-version bump.
val DisplayNamesBackfilledKey = booleanPreferencesKey("displayNamesBackfilled")
// True while the last `/whitelist/removed` read failed: the next whitelist sync retries just that read.
val WhitelistRemovalPendingKey = booleanPreferencesKey("whitelistRemovalPending")
val LastPodcastWhitelistSyncTimeKey = longPreferencesKey("lastPodcastWhitelistSyncTime")
val LastPodcastWhitelistVersionKey = longPreferencesKey("lastPodcastWhitelistVersion")

val AudioQualityKey = stringPreferencesKey("audioQuality")

/** Audio DOWNLOAD format/quality: best-available Opus vs maximum-compatibility AAC. */
val DownloadAudioFormatKey = stringPreferencesKey("downloadAudioFormat")

/** Consecutive Ogg rewraps this device's muxer refused (AudioRemux.oggMuxRefusals); at 2, audio downloads use AAC. */
val OggMuxRefusalsKey = intPreferencesKey("oggMuxRefusals")

// Default video-mode quality: VideoQualityLogic.AUTO ("auto" — the automatic progressive pick, the
// pre-quality-switcher behavior) or a target rung label ("1080p", "720p", ...). The in-player
// switcher overrides this per play; see VideoModeController.
val VideoQualityKey = stringPreferencesKey("videoQuality")

// Stream source toggles — each key maps to whether that client is enabled
val StreamSourceWebRemixKey   = booleanPreferencesKey("streamSourceWebRemix")
val StreamSourceTVHTML5Key    = booleanPreferencesKey("streamSourceTVHTML5")
val StreamSourceWebCreatorKey = booleanPreferencesKey("streamSourceWebCreator")
val StreamSourceVisionOSKey   = booleanPreferencesKey("streamSourceVisionOS")

// EXPERIMENTAL, off by default: route DIRECT playback through the SABR/UMP transport instead of a
// progressive URL. Fully isolated (playback/sabr/) - the fallback for when progressive gets walled.
val StreamSabrKey             = booleanPreferencesKey("streamSabr")

// Which SABR clients the resolver may use, tried in this order until one yields a stream. Only the
// clients validated to deliver a whole song over SABR with the app's pot (tests/sabr-clients.mjs) are
// offered. Default on, like the DIRECT client list.
val StreamSabrWebRemixKey     = booleanPreferencesKey("streamSabrWebRemix")
val StreamSabrVisionOSKey     = booleanPreferencesKey("streamSabrVisionOS")
val StreamSabrTVHTML5Key      = booleanPreferencesKey("streamSabrTVHTML5")

/**
 * The audio download format choice. BEST selects the highest-quality stream YouTube
 * serves (Opus itag 251, saved as a fully tagged .ogg; needs API 29+ for the Ogg
 * rewrap - older devices silently use AAC). COMPATIBLE forces AAC/m4a for maximum
 * player/device compatibility. Audio downloads always resolve at the highest bitrate
 * within the chosen format - a download is a deliberate act, never bitrate-reduced
 * by the streaming quality preference.
 */
enum class DownloadAudioFormat {
    BEST,
    COMPATIBLE,
}

enum class AudioQuality {
    AUTO,
    HIGH,
    LOW,
}

val AudioOffload = booleanPreferencesKey("enableOffload")

val PersistentQueueKey = booleanPreferencesKey("persistentQueue")
val SkipSilenceKey = booleanPreferencesKey("skipSilence")
val AudioNormalizationKey = booleanPreferencesKey("audioNormalization")
val AutoLoadMoreKey = booleanPreferencesKey("autoLoadMore")
val DisableLoadMoreWhenRepeatAllKey = booleanPreferencesKey("disableLoadMoreWhenRepeatAll")
val AutoDownloadOnLikeKey = booleanPreferencesKey("autoDownloadOnLike")
val AutoSkipNextOnErrorKey = booleanPreferencesKey("autoSkipNextOnError")
val StopMusicOnTaskClearKey = booleanPreferencesKey("stopMusicOnTaskClear")
val CustomDownloadPathKey = stringPreferencesKey("customDownloadPath")

val MaxImageCacheSizeKey = intPreferencesKey("maxImageCacheSize")
val MaxSongCacheSizeKey = intPreferencesKey("maxSongCacheSize")

val PauseListenHistoryKey = booleanPreferencesKey("pauseListenHistory")
val PauseSearchHistoryKey = booleanPreferencesKey("pauseSearchHistory")

val ChipSortTypeKey = stringPreferencesKey("chipSortType")
val SongSortTypeKey = stringPreferencesKey("songSortType")
val SongSortDescendingKey = booleanPreferencesKey("songSortDescending")
val PodcastFilterKey = stringPreferencesKey("podcastFilter")
// Podcast downloaded-episode sort - its OWN keys so it never rewrites the main Songs library sort.
val PodcastSortTypeKey = stringPreferencesKey("podcastSortType")
val PodcastSortDescendingKey = booleanPreferencesKey("podcastSortDescending")
val PlaylistSongSortTypeKey = stringPreferencesKey("playlistSongSortType")
val PlaylistSongSortDescendingKey = booleanPreferencesKey("playlistSongSortDescending")
val ArtistSortTypeKey = stringPreferencesKey("artistSortType")
val ArtistSortDescendingKey = booleanPreferencesKey("artistSortDescending")
val AlbumSortTypeKey = stringPreferencesKey("albumSortType")
val AlbumSortDescendingKey = booleanPreferencesKey("albumSortDescending")
val PlaylistSortTypeKey = stringPreferencesKey("playlistSortType")
val PlaylistSortDescendingKey = booleanPreferencesKey("playlistSortDescending")
// Kept but no longer read: the per-artist songs/albums sub-screens were deleted (unreachable). These
// map to persisted DataStore values, so do NOT reuse the string ids for a new preference.
val ArtistSongSortTypeKey = stringPreferencesKey("artistSongSortType")
val ArtistSongSortDescendingKey = booleanPreferencesKey("artistSongSortDescending")
val MixSortTypeKey = stringPreferencesKey("mixSortType")
val MixSortDescendingKey = booleanPreferencesKey("mixSortDescending")
val OnboardingCompleteKey = booleanPreferencesKey("onboardingComplete")

val SongFilterKey = stringPreferencesKey("songFilter")
val ArtistFilterKey = stringPreferencesKey("artistFilter")
val AlbumFilterKey = stringPreferencesKey("albumFilter")

// Home screen cache
val HomeCacheKey = stringPreferencesKey("home_cache_json")

// Artist profiles cache (Firebase whitelist)
val ArtistProfilesCacheKey = stringPreferencesKey("artist_profiles_cache")
val ArtistProfilesCacheTimestampKey = longPreferencesKey("artist_profiles_cache_timestamp")

val ArtistViewTypeKey = stringPreferencesKey("artistViewType")
val AlbumViewTypeKey = stringPreferencesKey("albumViewType")
val PlaylistViewTypeKey = stringPreferencesKey("playlistViewType")
val PodcastViewTypeKey = stringPreferencesKey("podcastViewType")

val PlaylistEditLockKey = booleanPreferencesKey("playlistEditLock")
val QuickPicksKey = stringPreferencesKey("discover")
val QueueEditLockKey = booleanPreferencesKey("queueEditLock")
val AllowFemaleSingersKey = booleanPreferencesKey("allowFemaleSingers")
val BlockVideosKey = booleanPreferencesKey("blockVideos")
val BlockPodcastsKey = booleanPreferencesKey("blockPodcasts")
// One-time seed guard: on first run after podcast-blocking shipped, blockPodcasts is seeded from
// blockVideos (a video-blocker gets podcasts blocked too) exactly once, after which the two toggles
// are independent. See App.kt.
val BlockPodcastsSeededKey = booleanPreferencesKey("blockPodcastsSeeded")

// Downloaded video-songs also appear (as ordinary audio-first song rows) in the downloaded MUSIC
// surfaces — the Option A muxed file serves both renditions, so hiding it from music was arbitrary.
// Default ON; toggled from the Downloaded Videos library ("Show in downloaded music").
val VideoDownloadsInMusicKey = booleanPreferencesKey("videoDownloadsInMusic")
val EnableContentFiltersKey = booleanPreferencesKey("enableContentFilters")

val DeveloperModeEnabledKey = booleanPreferencesKey("developerModeEnabled")
val DebugLoggingEnabledKey = booleanPreferencesKey("debugLoggingEnabled")

// On-device outage-fallback subset: the opt-in to the corpus snapshot (default off; the server stopped
// supplying it, so no screen offers it any more and only installs that enabled it before v42 have it on)
// and the epoch-millis of the last successful sync (0 = never).
val OfflineSubsetEnabledKey = booleanPreferencesKey("offlineSubsetEnabled")
val OfflineSubsetLastSyncedAtKey = longPreferencesKey("offlineSubsetLastSyncedAt")

val ContentFiltersAutoRestoredKey = booleanPreferencesKey("content_filters_auto_restored")
val ContentFiltersRestoredEmailKey = stringPreferencesKey("content_filters_restored_email")
val ContentFiltersLockedKey = booleanPreferencesKey("content_filters_locked")
val HomeRecentArtistsKey = stringPreferencesKey("home_recent_artists")

// The Home genre-chips row (under Quick picks). Hide/restore lives in Settings → Appearance only.
val ShowHomeGenresKey = booleanPreferencesKey("show_home_genres")

// The Home "Music Statuses" row (under Quick picks). Hide/restore lives in Settings → Appearance only.
val ShowHomeStatusesKey = booleanPreferencesKey("show_home_statuses")
// Music Status content filters: hide text-only statuses (ON by default) / hide image statuses (off).
val HideTextStatusKey = booleanPreferencesKey("hide_text_status")
val HideImageStatusKey = booleanPreferencesKey("hide_image_status")

val ShowLikedPlaylistKey = booleanPreferencesKey("show_liked_playlist")
val ShowDownloadedPlaylistKey = booleanPreferencesKey("show_downloaded_playlist")
val ShowTopPlaylistKey = booleanPreferencesKey("show_top_playlist")
val ShowCachedPlaylistKey = booleanPreferencesKey("show_cached_playlist")

enum class LibraryViewType {
    LIST,
    GRID,
    ;

    fun toggle() =
        when (this) {
            LIST -> GRID
            GRID -> LIST
        }
}

enum class SongFilter {
    LIBRARY,
    LIKED,
    DOWNLOADED,
    UPLOADED
}

enum class ArtistFilter {
    LIBRARY,
    LIKED
}

enum class AlbumFilter {
    LIBRARY,
    LIKED,
    UPLOADED
}

enum class SongSortType {
    CREATE_DATE,
    NAME,
    ARTIST,
    PLAY_TIME,
}

/** Sub-filter within the Library -> Podcasts screen (mirrors Metrolist's podcast library tabs). */
enum class PodcastFilter {
    EPISODES,
    CHANNELS,
    DOWNLOADED,
}

enum class PlaylistSongSortType {
    CUSTOM,
    CREATE_DATE,
    NAME,
    ARTIST,
    PLAY_TIME,
}

enum class ArtistSortType {
    CREATE_DATE,
    NAME,
    SONG_COUNT,
    PLAY_TIME,
}

enum class ArtistSongSortType {
    CREATE_DATE,
    NAME,
    PLAY_TIME,
}

enum class AlbumSortType {
    CREATE_DATE,
    NAME,
    ARTIST,
    YEAR,
    SONG_COUNT,
    LENGTH,
    PLAY_TIME,
}

enum class PlaylistSortType {
    CREATE_DATE,
    NAME,
    SONG_COUNT,
    LAST_UPDATED,
}

enum class MixSortType {
    CREATE_DATE,
    NAME,
    LAST_UPDATED,
}

enum class GridItemSize {
    BIG,
    SMALL,
}

enum class MyTopFilter {
    ALL_TIME,
    DAY,
    WEEK,
    MONTH,
    YEAR,
    ;

    fun toTimeMillis(): Long =
        when (this) {
            DAY ->
                LocalDateTime
                    .now()
                    .minusDays(1)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()

            WEEK ->
                LocalDateTime
                    .now()
                    .minusWeeks(1)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()

            MONTH ->
                LocalDateTime
                    .now()
                    .minusMonths(1)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()

            YEAR ->
                LocalDateTime
                    .now()
                    .minusMonths(12)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()

            ALL_TIME -> 0
        }

    /** The period's display label, shared by the My top playlist and the Stats screen. */
    @get:StringRes
    val labelRes: Int
        get() = when (this) {
            ALL_TIME -> R.string.all_time
            DAY -> R.string.past_24_hours
            WEEK -> R.string.past_week
            MONTH -> R.string.past_month
            YEAR -> R.string.past_year
        }
}

enum class QuickPicks {
    QUICK_PICKS,
    LAST_LISTEN,
}

enum class PlayerButtonsStyle {
    DEFAULT,
    SECONDARY,
}

enum class PlayerBackgroundStyle {
    DEFAULT,
    GRADIENT,
    BLUR,
}

val TopSize = stringPreferencesKey("topSize")

/**
 * The "My Top" length stored under [TopSize], or 50. The settings field accepts only a positive number, but a
 * synced or restored value skips it (v41 crashed opening My Top on "100,000").
 */
fun topSizeOf(stored: String?): Int = stored?.toIntOrNull()?.takeIf { it > 0 } ?: 50
val HistoryDuration = floatPreferencesKey("historyDuration")

val PlayerButtonsStyleKey = stringPreferencesKey("player_buttons_style")
val PlayerBackgroundStyleKey = stringPreferencesKey("playerBackgroundStyle")
val LyricsTextPositionKey = stringPreferencesKey("lyricsTextPosition")
val LyricsClickKey = booleanPreferencesKey("lyricsClick")
val LyricsScrollKey = booleanPreferencesKey("lyricsScrollKey")
val LyricsWordSyncKey = booleanPreferencesKey("lyricsWordSync")
/** Milliseconds added to the playback position before picking the highlighted line/word (negative = highlight later). */
val LyricsSyncOffsetKey = intPreferencesKey("lyricsSyncOffsetMs")
/** Which resolver extra renders under each sung line (a `LineExtrasLanguage` name); OFF = nothing, the default. */
val LyricsLineExtrasKey = stringPreferencesKey("lyricsLineExtras")

val PlayerVolumeKey = floatPreferencesKey("playerVolume")
val RepeatModeKey = intPreferencesKey("repeatMode")

val SwipeThumbnailKey = booleanPreferencesKey("swipeThumbnail")
val SwipeSensitivityKey = floatPreferencesKey("swipeSensitivity")

// Telemetry install id (a random UUID): the `device` of every tracking upload and crash report.
val TrackingDeviceIdKey = stringPreferencesKey("trackingDeviceId")
// The zemer.io legal document versions this install agreed to (legal/LegalDocs.kt), and when it last agreed.
// New keys on purpose: the earlier "acceptedPrivacyVersion" counted a local version, not zemer.io's.
val AcceptedPrivacyDocKey = intPreferencesKey("acceptedPrivacyDoc")
val AcceptedTermsDocKey = intPreferencesKey("acceptedTermsDoc")
val AcceptedPrivacyAtKey = longPreferencesKey("acceptedPrivacyAt")
// One-shot listen-history backfill: resume cursor (row id of the last acked event), the upper
// bound (max event id when the backfill first ran — later rows were already reported live), and
// the done flag.
val TrackingBackfillCursorKey = longPreferencesKey("trackingBackfillCursor")
val TrackingBackfillBoundKey = longPreferencesKey("trackingBackfillBound")
val TrackingBackfillDoneKey = booleanPreferencesKey("trackingBackfillDone")
val TrackingActionBackfillDoneKey = booleanPreferencesKey("trackingActionBackfillDone")
/** The lyrics chain generation this install last re-resolved its cache for (see LyricsEntity.CHAIN_GENERATION). */
val LyricsChainGenerationKey = intPreferencesKey("lyricsChainGeneration")
val TrackingActionBackfillSentKey = longPreferencesKey("trackingActionBackfillSent")
val VisitorDataKey = stringPreferencesKey("visitorData")
val DataSyncIdKey = stringPreferencesKey("dataSyncId")
val AndroidAutoYouTubePlaylistsKey = booleanPreferencesKey("androidAutoYoutubePlaylists")
val AndroidAutoSectionsOrderKey = stringPreferencesKey("androidAutoSectionsOrder")
val AndroidAutoTargetPlaylistKey = stringPreferencesKey("androidAutoTargetPlaylist")
val InnerTubeCookieKey = stringPreferencesKey("innerTubeCookie")
val AccountNameKey = stringPreferencesKey("accountName")
val AccountEmailKey = stringPreferencesKey("accountEmail")
val AccountChannelHandleKey = stringPreferencesKey("accountChannelHandle")
val UseLoginForBrowse = booleanPreferencesKey("useLoginForBrowse")

val LanguageCodeToName =
    mapOf(
        "af" to "Afrikaans",
        "az" to "Azərbaycan",
        "id" to "Bahasa Indonesia",
        "ms" to "Bahasa Malaysia",
        "ca" to "Català",
        "cs" to "Čeština",
        "da" to "Dansk",
        "de" to "Deutsch",
        "et" to "Eesti",
        "en-GB" to "English (UK)",
        "en" to "English (US)",
        "es" to "Español (España)",
        "es-419" to "Español (Latinoamérica)",
        "eu" to "Euskara",
        "fil" to "Filipino",
        "fr" to "Français",
        "fr-CA" to "Français (Canada)",
        "gl" to "Galego",
        "hr" to "Hrvatski",
        "zu" to "IsiZulu",
        "is" to "Íslenska",
        "it" to "Italiano",
        "sw" to "Kiswahili",
        "lt" to "Lietuvių",
        "hu" to "Magyar",
        "nl" to "Nederlands",
        "no" to "Norsk",
        "or" to "Odia",
        "uz" to "O‘zbe",
        "pl" to "Polski",
        "pt-PT" to "Português",
        "pt" to "Português (Brasil)",
        "ro" to "Română",
        "sq" to "Shqip",
        "sk" to "Slovenčina",
        "sl" to "Slovenščina",
        "fi" to "Suomi",
        "sv" to "Svenska",
        "bo" to "Tibetan བོད་སྐད།",
        "vi" to "Tiếng Việt",
        "tr" to "Türkçe",
        "bg" to "Български",
        "ky" to "Кыргызча",
        "kk" to "Қазақ Тілі",
        "mk" to "Македонски",
        "mn" to "Монгол",
        "ru" to "Русский",
        "sr" to "Српски",
        "uk" to "Українська",
        "el" to "Ελληνικά",
        "hy" to "Հայերեն",
        "iw" to "עברית",
        "ur" to "اردو",
        "ar" to "العربية",
        "fa" to "فارسی",
        "ne" to "नेपाली",
        "mr" to "मराठी",
        "hi" to "हिन्दी",
        "bn" to "বাংলা",
        "pa" to "ਪੰਜਾਬੀ",
        "gu" to "ગુજરાતી",
        "ta" to "தமிழ்",
        "te" to "తెలుగు",
        "kn" to "ಕನ್ನಡ",
        "ml" to "മലയാളം",
        "si" to "සිංහල",
        "th" to "ภาษาไทย",
        "lo" to "ລາວ",
        "my" to "ဗမာ",
        "ka" to "ქართული",
        "am" to "አማርኛ",
        "km" to "ខ្មែរ",
        "zh-CN" to "中文 (简体)",
        "zh-TW" to "中文 (繁體)",
        "zh-HK" to "中文 (香港)",
        "ja" to "日本語",
        "ko" to "한국어",
    )

val CountryCodeToName =
    mapOf(
        "DZ" to "Algeria",
        "AR" to "Argentina",
        "AU" to "Australia",
        "AT" to "Austria",
        "AZ" to "Azerbaijan",
        "BH" to "Bahrain",
        "BD" to "Bangladesh",
        "BY" to "Belarus",
        "BE" to "Belgium",
        "BO" to "Bolivia",
        "BA" to "Bosnia and Herzegovina",
        "BR" to "Brazil",
        "BG" to "Bulgaria",
        "KH" to "Cambodia",
        "CA" to "Canada",
        "CL" to "Chile",
        "HK" to "Hong Kong",
        "CO" to "Colombia",
        "CR" to "Costa Rica",
        "HR" to "Croatia",
        "CY" to "Cyprus",
        "CZ" to "Czech Republic",
        "DK" to "Denmark",
        "DO" to "Dominican Republic",
        "EC" to "Ecuador",
        "EG" to "Egypt",
        "SV" to "El Salvador",
        "EE" to "Estonia",
        "FI" to "Finland",
        "FR" to "France",
        "GE" to "Georgia",
        "DE" to "Germany",
        "GH" to "Ghana",
        "GR" to "Greece",
        "GT" to "Guatemala",
        "HN" to "Honduras",
        "HU" to "Hungary",
        "IS" to "Iceland",
        "IN" to "India",
        "ID" to "Indonesia",
        "IQ" to "Iraq",
        "IE" to "Ireland",
        "IL" to "Israel",
        "IT" to "Italy",
        "JM" to "Jamaica",
        "JP" to "Japan",
        "JO" to "Jordan",
        "KZ" to "Kazakhstan",
        "KE" to "Kenya",
        "KR" to "South Korea",
        "KW" to "Kuwait",
        "LA" to "Lao",
        "LV" to "Latvia",
        "LB" to "Lebanon",
        "LY" to "Libya",
        "LI" to "Liechtenstein",
        "LT" to "Lithuania",
        "LU" to "Luxembourg",
        "MK" to "Macedonia",
        "MY" to "Malaysia",
        "MT" to "Malta",
        "MX" to "Mexico",
        "ME" to "Montenegro",
        "MA" to "Morocco",
        "NP" to "Nepal",
        "NL" to "Netherlands",
        "NZ" to "New Zealand",
        "NI" to "Nicaragua",
        "NG" to "Nigeria",
        "NO" to "Norway",
        "OM" to "Oman",
        "PK" to "Pakistan",
        "PA" to "Panama",
        "PG" to "Papua New Guinea",
        "PY" to "Paraguay",
        "PE" to "Peru",
        "PH" to "Philippines",
        "PL" to "Poland",
        "PT" to "Portugal",
        "PR" to "Puerto Rico",
        "QA" to "Qatar",
        "RO" to "Romania",
        "RU" to "Russian Federation",
        "SA" to "Saudi Arabia",
        "SN" to "Senegal",
        "RS" to "Serbia",
        "SG" to "Singapore",
        "SK" to "Slovakia",
        "SI" to "Slovenia",
        "ZA" to "South Africa",
        "ES" to "Spain",
        "LK" to "Sri Lanka",
        "SE" to "Sweden",
        "CH" to "Switzerland",
        "TW" to "Taiwan",
        "TZ" to "Tanzania",
        "TH" to "Thailand",
        "TN" to "Tunisia",
        "TR" to "Turkey",
        "UG" to "Uganda",
        "UA" to "Ukraine",
        "AE" to "United Arab Emirates",
        "GB" to "United Kingdom",
        "US" to "United States",
        "UY" to "Uruguay",
        "VE" to "Venezuela (Bolivarian Republic)",
        "VN" to "Vietnam",
        "YE" to "Yemen",
        "ZW" to "Zimbabwe",
    )
