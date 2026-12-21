package com.example.service

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.data.DemoCatalog
import com.example.data.LyricsLoadStatus
import com.example.data.LyricsRepository
import com.example.data.LyricsState
import com.example.data.MediaTrackInfo
import com.example.data.MusicSource
import com.example.data.PlaybackStateBus
import com.example.data.SettingsRepository
import com.example.data.TransportController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MusicNotificationListenerService : NotificationListenerService(), TransportController {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var lyricsRepo: LyricsRepository
    private var mediaSessionManager: MediaSessionManager? = null
    private var activeController: MediaController? = null

    // Watch ALL allowed controllers so switching between Spotify / YT Music / other players is instantaneous.
    private val trackedControllers = mutableMapOf<MediaSession.Token, MediaController>()
    private val trackedCallbacks = mutableMapOf<MediaSession.Token, MediaController.Callback>()

    private var lastFetchedSongKey: String = ""
    private var lastFetchedHasDuration: Boolean = false
    private var lastFetchedStatus: LyricsLoadStatus = LyricsLoadStatus.IDLE
    private var lyricsFetchJob: Job? = null
    private var spotifyReceiverRegistered = false

    private val spotifyPackages = setOf(
        "com.spotify.music",
        "com.spotify.lite",
        "com.spotify.tv.android",
    )

    private val youtubeMusicPackages = setOf(
        "com.google.android.apps.youtube.music",
        "app.revanced.android.apps.youtube.music",
        "com.google.android.youtube.music",
    )

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            syncTrackedControllers(controllers.orEmpty())
        }

    // Turbo listener for Spotify's native broadcast intents (instant track change detection!)
    private val spotifyBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!settingsRepo.settings.value.detectSpotify) return
            val action = intent?.action ?: return
            if (action == "com.spotify.music.metadatachanged" ||
                action == "com.spotify.music.playbackstatechanged" ||
                action == "com.spotify.music.queuechanged"
            ) {
                refreshActiveSessions()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        settingsRepo = SettingsRepository.getInstance(applicationContext)
        lyricsRepo = LyricsRepository.getInstance(applicationContext)
        PlaybackStateBus.registerTransportController(this)
        registerSpotifyReceiver()

        serviceScope.launch {
            settingsRepo.settings.collectLatest {
                refreshActiveSessions()
            }
        }
    }

    private fun registerSpotifyReceiver() {
        if (spotifyReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction("com.spotify.music.metadatachanged")
            addAction("com.spotify.music.playbackstatechanged")
            addAction("com.spotify.music.queuechanged")
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(spotifyBroadcastReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(spotifyBroadcastReceiver, filter)
            }
            spotifyReceiverRegistered = true
        }
    }

    private fun unregisterSpotifyReceiver() {
        if (!spotifyReceiverRegistered) return
        runCatching { unregisterReceiver(spotifyBroadcastReceiver) }
        spotifyReceiverRegistered = false
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        PlaybackStateBus.refreshPermissions(applicationContext)
        mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        val component = ComponentName(this, MusicNotificationListenerService::class.java)
        try {
            mediaSessionManager?.addOnActiveSessionsChangedListener(sessionsListener, component)
        } catch (_: SecurityException) {
            // Permission may have been revoked between checks
        }
        refreshActiveSessions()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg in spotifyPackages || pkg in youtubeMusicPackages || settingsRepo.settings.value.detectOtherPlayers) {
            refreshActiveSessions()
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg == activeController?.packageName || trackedControllers.values.any { it.packageName == pkg }) {
            refreshActiveSessions()
        }
    }

    override fun onListenerDisconnected() {
        clearTrackedControllers()
        try {
            mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        unregisterSpotifyReceiver()
        clearTrackedControllers()
        lyricsFetchJob?.cancel()
        PlaybackStateBus.registerTransportController(null)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun refreshActiveSession() {
        refreshActiveSessions()
    }

    private fun refreshActiveSessions() {
        val manager = mediaSessionManager
            ?: (getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager).also {
                mediaSessionManager = it
            }
            ?: return
        val component = ComponentName(this, MusicNotificationListenerService::class.java)
        try {
            val sessions = manager.getActiveSessions(component)
            syncTrackedControllers(sessions)
        } catch (_: SecurityException) {
            PlaybackStateBus.updateLiveTrack(null)
        }
    }

    private fun syncTrackedControllers(controllers: List<MediaController>) {
        val settings = settingsRepo.settings.value
        val allowed = controllers.filter { ctrl ->
            when {
                ctrl.packageName in spotifyPackages -> settings.detectSpotify
                ctrl.packageName in youtubeMusicPackages -> settings.detectYouTubeMusic
                else -> settings.detectOtherPlayers
            }
        }

        val allowedTokens = allowed.map { it.sessionToken }.toSet()

        // Remove stale controllers
        val toRemove = trackedControllers.keys.filter { it !in allowedTokens }
        toRemove.forEach { token ->
            val ctrl = trackedControllers.remove(token)
            val cb = trackedCallbacks.remove(token)
            if (ctrl != null && cb != null) {
                runCatching { ctrl.unregisterCallback(cb) }
            }
        }

        // Attach callbacks to all newly seen allowed controllers
        allowed.forEach { ctrl ->
            val token = ctrl.sessionToken
            if (token !in trackedControllers) {
                val cb = object : MediaController.Callback() {
                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        pickBestAndPush()
                    }

                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        pickBestAndPush()
                    }

                    override fun onSessionDestroyed() {
                        refreshActiveSessions()
                    }
                }
                runCatching { ctrl.registerCallback(cb) }
                trackedControllers[token] = ctrl
                trackedCallbacks[token] = cb
            }
        }

        pickBestAndPush()
    }

    private fun pickBestAndPush() {
        val allowed = trackedControllers.values.toList()
        if (allowed.isEmpty()) {
            activeController = null
            lastFetchedSongKey = ""
            lastFetchedHasDuration = false
            lastFetchedStatus = LyricsLoadStatus.IDLE
            lyricsFetchJob?.cancel()
            PlaybackStateBus.updateLiveTrack(null)
            return
        }

        val candidates = allowed.filter { hasUsableTitle(it.metadata) }.sortedWith(
            compareByDescending<MediaController> {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            }.thenByDescending {
                it.playbackState?.state == PlaybackState.STATE_BUFFERING
            }.thenByDescending {
                it.packageName in spotifyPackages || it.packageName in youtubeMusicPackages
            }.thenByDescending {
                it.playbackState?.lastPositionUpdateTime ?: 0L
            }
        )

        val best = candidates.firstOrNull()
        if (best == null) {
            activeController = null
            return
        }

        activeController = best
        pushControllerState(best)
    }

    private fun hasUsableTitle(meta: MediaMetadata?): Boolean {
        if (meta == null) return false
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        return !title.isNullOrBlank()
    }

    private fun clearTrackedControllers() {
        trackedControllers.forEach { (token, ctrl) ->
            val cb = trackedCallbacks[token]
            if (cb != null) {
                runCatching { ctrl.unregisterCallback(cb) }
            }
        }
        trackedControllers.clear()
        trackedCallbacks.clear()
        activeController = null
    }

    private fun pushControllerState(ctrl: MediaController) {
        val meta = ctrl.metadata ?: return
        val state = ctrl.playbackState
        val title = (meta.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE))
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return

        val artist = (meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: meta.getString(MediaMetadata.METADATA_KEY_AUTHOR)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: "")
            .trim()
        val album = (meta.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "").trim()
        val rawDuration = meta.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val hasDuration = rawDuration > 5_000L
        val duration = rawDuration.coerceAtLeast(1_000L)

        val rawArt: Bitmap? = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val scaledArt = rawArt?.let { scaleArtSafely(it) }

        val source = when {
            ctrl.packageName in spotifyPackages -> MusicSource.SPOTIFY
            ctrl.packageName in youtubeMusicPackages -> MusicSource.YOUTUBE_MUSIC
            else -> MusicSource.OTHER
        }

        val isPlaying = state?.state == PlaybackState.STATE_PLAYING
        val position = state?.position?.coerceAtLeast(0L) ?: 0L
        val speed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f
        val updateTime = state?.lastPositionUpdateTime?.takeIf { it > 0L }
            ?: SystemClock.elapsedRealtime()

        val track = MediaTrackInfo(
            title = title,
            artist = artist,
            album = album,
            durationMs = duration,
            positionMs = position,
            isPlaying = isPlaying,
            playbackSpeed = speed,
            positionUpdateElapsedMs = updateTime,
            source = source,
            packageName = ctrl.packageName,
            albumArt = scaledArt,
        )
        PlaybackStateBus.updateLiveTrack(track)

        val songChanged = track.songKey != lastFetchedSongKey
        val durationArrivedForFailedLookup = !songChanged &&
            hasDuration && !lastFetchedHasDuration &&
            (lastFetchedStatus == LyricsLoadStatus.NOT_FOUND || lastFetchedStatus == LyricsLoadStatus.OFFLINE)

        if (songChanged || durationArrivedForFailedLookup) {
            val expectedKey = track.songKey
            lastFetchedSongKey = expectedKey
            lastFetchedHasDuration = hasDuration
            lastFetchedStatus = LyricsLoadStatus.LOADING

            lyricsFetchJob?.cancel()
            // Immediately clear previous song's lyrics so the overlay NEVER stays stuck on the old song!
            PlaybackStateBus.updateLyricsState(
                LyricsState(songKey = expectedKey, lines = emptyList(), rawLrc = "", status = LyricsLoadStatus.LOADING)
            )
            lyricsFetchJob = serviceScope.launch {
                val fetched = lyricsRepo.loadLyricsForTrack(
                    track = track,
                    autoFetchOnline = settingsRepo.settings.value.autoFetchLyrics,
                )
                // Only apply if the user hasn't already skipped to another song!
                if (lastFetchedSongKey == expectedKey && PlaybackStateBus.liveTrack.value?.songKey == expectedKey) {
                    lastFetchedStatus = fetched.status
                    PlaybackStateBus.updateLyricsState(fetched)
                }
            }
        }
    }

    private fun scaleArtSafely(bitmap: Bitmap): Bitmap {
        val maxDim = 320
        if (bitmap.width <= maxDim && bitmap.height <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxOf(bitmap.width, bitmap.height)
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }

    override fun togglePlayPause() {
        val ctrl = activeController ?: return
        val isPlaying = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
        if (isPlaying) {
            ctrl.transportControls.pause()
        } else {
            ctrl.transportControls.play()
        }
    }

    override fun skipNext() {
        activeController?.transportControls?.skipToNext()
    }

    override fun skipPrevious() {
        activeController?.transportControls?.skipToPrevious()
    }

    override fun seekTo(positionMs: Long) {
        activeController?.transportControls?.seekTo(positionMs.coerceAtLeast(0L))
    }

    companion object {
        fun buildFallbackDemoTrack(): MediaTrackInfo = DemoCatalog.sampleTrack()
    }
}
