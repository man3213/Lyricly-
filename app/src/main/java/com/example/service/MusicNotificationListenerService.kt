package com.example.service

import android.app.Notification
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
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MusicNotificationListenerService : NotificationListenerService(), TransportController {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var lyricsRepo: LyricsRepository
    private var mediaSessionManager: MediaSessionManager? = null
    private var activeController: MediaController? = null

    // Watch ALL allowed controllers (from MediaSessionManager AND active media notifications)
    // so Spotify / YouTube Music / other players are always captured with zero delay.
    private val trackedControllers = mutableMapOf<MediaSession.Token, MediaController>()
    private val trackedCallbacks = mutableMapOf<MediaSession.Token, MediaController.Callback>()

    private var lastFetchedSongKey: String = ""
    private var lastFetchedHasDuration: Boolean = false
    private var lastFetchedStatus: LyricsLoadStatus = LyricsLoadStatus.IDLE
    private var lastRetryAttemptMs: Long = 0L
    private var cachedArtSongKey: String = ""
    private var cachedArtBitmap: Bitmap? = null
    private var autoConnectedSongKey: String = ""

    private var lyricsFetchJob: Job? = null
    private var watchdogJob: Job? = null
    private var spotifyReceiverRegistered = false
    private var networkCallbackRegistered = false
    private var connectivityManager: ConnectivityManager? = null

    private var lastRebindAttemptMs: Long = 0L

    private val spotifyPackages = setOf(
        "com.spotify.music",
        "com.spotify.lite",
        "com.spotify.music.canary",
        "com.spotify.music.debug",
        "com.spotify.tv.android",
    )

    private val youtubeMusicPackages = setOf(
        "com.google.android.apps.youtube.music",
        "app.revanced.android.apps.youtube.music",
        "com.google.android.youtube.music",
    )

    private fun isSpotifyPkg(pkg: String): Boolean =
        pkg in spotifyPackages || pkg.contains("spotify", ignoreCase = true)

    private fun isYtMusicPkg(pkg: String): Boolean =
        pkg in youtubeMusicPackages || pkg.contains("youtube.music", ignoreCase = true)

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            syncTrackedControllers(controllers.orEmpty())
        }

    // Direct listener for Spotify's native broadcast intents (instant track/state detection
    // even on OEM skins where MediaSession lags or temporarily returns empty).
    private val spotifyBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!settingsRepo.settings.value.detectSpotify) return
            val action = intent?.action ?: return
            if (action == "com.spotify.music.metadatachanged" ||
                action == "com.spotify.music.playbackstatechanged" ||
                action == "com.spotify.music.queuechanged"
            ) {
                val parsed = parseSpotifyBroadcast(intent)
                if (parsed != null) {
                    val offlineActive = PlaybackStateBus.isOfflineModeActive()
                    val offlinePlaying = PlaybackStateBus.offlinePlayback.value.isPlaying
                    if (!offlineActive || (parsed.isPlaying && !offlinePlaying)) {
                        if (offlineActive && parsed.isPlaying) PlaybackStateBus.clearOfflineState()
                        applyBroadcastTrack(parsed)
                    }
                }
                refreshActiveSessions()
            }
        }
    }

    // Immediately retry failed lyrics lookups when internet reconnects
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.post {
                val live = PlaybackStateBus.liveTrack.value
                if (live != null && (lastFetchedStatus == LyricsLoadStatus.NOT_FOUND || lastFetchedStatus == LyricsLoadStatus.OFFLINE)) {
                    lastRetryAttemptMs = 0L
                    fetchLyricsIfNeeded(live, forceRetry = true)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        settingsRepo = SettingsRepository.getInstance(applicationContext)
        lyricsRepo = LyricsRepository.getInstance(applicationContext)
        PlaybackStateBus.registerTransportController(this)
        registerSpotifyReceiver()
        registerNetworkCallback()
        startSessionWatchdog()

        serviceScope.launch {
            settingsRepo.settings.collectLatest {
                refreshActiveSessions()
            }
        }
    }

    private fun startSessionWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            while (isActive) {
                refreshActiveSessions()
                val live = PlaybackStateBus.liveTrack.value
                // Poll faster when idle so Spotify / YT Music startup is picked up immediately
                delay(if (live == null) 1_200L else 2_500L)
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
            ContextCompat.registerReceiver(
                this,
                spotifyBroadcastReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
            spotifyReceiverRegistered = true
        }
    }

    private fun unregisterSpotifyReceiver() {
        if (!spotifyReceiverRegistered) return
        runCatching { unregisterReceiver(spotifyBroadcastReceiver) }
        spotifyReceiverRegistered = false
    }

    private fun registerNetworkCallback() {
        if (networkCallbackRegistered) return
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                connectivityManager?.registerDefaultNetworkCallback(networkCallback)
                networkCallbackRegistered = true
            }
        }
    }

    private fun unregisterNetworkCallback() {
        if (!networkCallbackRegistered) return
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
        networkCallbackRegistered = false
    }

    private fun isNetworkConnected(): Boolean {
        val cm = connectivityManager ?: (getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
            ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        PlaybackStateBus.setListenerConnected(true)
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
        if (isPackageAllowed(pkg) || hasMediaSessionToken(sbn.notification)) {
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
        PlaybackStateBus.setListenerConnected(false)
        clearTrackedControllers()
        try {
            mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        super.onListenerDisconnected()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND || level >= TRIM_MEMORY_RUNNING_LOW) {
            cachedArtBitmap = null
            cachedArtSongKey = ""
            lyricsRepo.trimMemory()
        }
    }

    override fun onDestroy() {
        watchdogJob?.cancel()
        unregisterSpotifyReceiver()
        unregisterNetworkCallback()
        clearTrackedControllers()
        lyricsFetchJob?.cancel()
        cachedArtBitmap = null
        cachedArtSongKey = ""
        PlaybackStateBus.registerTransportController(null)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun refreshActiveSession() {
        refreshActiveSessions()
    }

    private fun isPackageAllowed(pkg: String): Boolean {
        val settings = settingsRepo.settings.value
        return when {
            isSpotifyPkg(pkg) -> settings.detectSpotify
            isYtMusicPkg(pkg) -> settings.detectYouTubeMusic
            else -> settings.detectOtherPlayers
        }
    }

    private fun hasMediaSessionToken(notification: Notification?): Boolean {
        val extras = notification?.extras ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java) != null
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION) != null
        }
    }

    private fun collectNotificationMediaControllers(): List<MediaController> {
        val notifications = runCatching { activeNotifications }.getOrNull() ?: return emptyList()
        val found = mutableListOf<MediaController>()
        for (sbn in notifications) {
            val pkg = sbn.packageName ?: continue
            if (!isPackageAllowed(pkg)) continue
            val token: MediaSession.Token = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                sbn.notification.extras?.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
            } else {
                @Suppress("DEPRECATION")
                sbn.notification.extras?.getParcelable(Notification.EXTRA_MEDIA_SESSION)
            } ?: continue
            runCatching { MediaController(this, token) }.getOrNull()?.let { found.add(it) }
        }
        return found
    }

    private fun refreshActiveSessions() {
        val perms = PlaybackStateBus.permissions.value
        if (perms.hasNotificationListenerPermission && !perms.isListenerConnected) {
            val now = SystemClock.elapsedRealtime()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && now - lastRebindAttemptMs > 8_000L) {
                lastRebindAttemptMs = now
                val cn = ComponentName(this, MusicNotificationListenerService::class.java)
                runCatching { requestRebind(cn) }
            }
        }

        val manager = mediaSessionManager
            ?: (getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager).also {
                mediaSessionManager = it
            }
        val component = ComponentName(this, MusicNotificationListenerService::class.java)
        val combined = LinkedHashMap<MediaSession.Token, MediaController>()

        // Source 1: Official MediaSessionManager active sessions
        if (manager != null) {
            runCatching { manager.getActiveSessions(component) }
                .getOrDefault(emptyList())
                .forEach { combined[it.sessionToken] = it }
        }

        // Source 2: Direct EXTRA_MEDIA_SESSION tokens from active notifications (OEM fallback!)
        collectNotificationMediaControllers().forEach { ctrl ->
            combined.putIfAbsent(ctrl.sessionToken, ctrl)
        }

        syncTrackedControllers(combined.values.toList())
    }

    /** Fallback 3: read song title/artist straight from Spotify notification text if token is missing. */
    private fun findNotificationTextFallbackTrack(): MediaTrackInfo? {
        val notifications = runCatching { activeNotifications }.getOrNull() ?: return null
        val candidate = notifications.firstOrNull { sbn ->
            val pkg = sbn.packageName ?: return@firstOrNull false
            isPackageAllowed(pkg) && (isSpotifyPkg(pkg) || isYtMusicPkg(pkg)) &&
                sbn.notification.category == Notification.CATEGORY_TRANSPORT
        } ?: notifications.firstOrNull { sbn ->
            val pkg = sbn.packageName ?: return@firstOrNull false
            isPackageAllowed(pkg) && isSpotifyPkg(pkg)
        } ?: return null

        val extras = candidate.notification.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        if (title.isEmpty()) return null
        val artist = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
            ?.toString()?.trim().orEmpty()
        val pkg = candidate.packageName ?: ""
        val source = when {
            isSpotifyPkg(pkg) -> MusicSource.SPOTIFY
            isYtMusicPkg(pkg) -> MusicSource.YOUTUBE_MUSIC
            else -> MusicSource.OTHER
        }
        val existing = PlaybackStateBus.liveTrack.value
        val key = "${artist.replace(Regex("\\s+"), " ").lowercase()}|${title.replace(Regex("\\s+"), " ").lowercase()}"
        val same = existing != null && existing.songKey == key
        return MediaTrackInfo(
            title = title,
            artist = artist,
            album = existing?.takeIf { same }?.album.orEmpty(),
            durationMs = existing?.takeIf { same }?.durationMs ?: 1_000L,
            positionMs = if (same && existing != null) PlaybackStateBus.interpolatedPositionMs(existing) else 0L,
            isPlaying = existing?.takeIf { same }?.isPlaying ?: true,
            playbackSpeed = 1f,
            positionUpdateElapsedMs = SystemClock.elapsedRealtime(),
            source = source,
            packageName = pkg,
            albumArt = existing?.takeIf { same }?.albumArt,
        )
    }

    private fun applyBroadcastTrack(track: MediaTrackInfo) {
        val prev = PlaybackStateBus.liveTrack.value
        val sameSong = prev != null && prev.songKey == track.songKey
        val nowElapsed = SystemClock.elapsedRealtime()
        val hasFreshMediaSession = sameSong && prev != null &&
            activeController?.packageName?.contains("spotify", ignoreCase = true) == true &&
            prev.isPlaying == track.isPlaying &&
            (nowElapsed - prev.positionUpdateElapsedMs) in 0L..1_800L
        val merged = if (sameSong && prev != null) {
            val safePos = when {
                hasFreshMediaSession -> PlaybackStateBus.interpolatedPositionMs(prev)
                track.positionMs > 0L -> track.positionMs
                else -> PlaybackStateBus.interpolatedPositionMs(prev)
            }
            val safeUpdateElapsed = if (hasFreshMediaSession) prev.positionUpdateElapsedMs else track.positionUpdateElapsedMs
            val safeAnchorPos = if (hasFreshMediaSession) prev.positionMs else safePos
            track.copy(
                durationMs = if (track.durationMs > 5_000L) track.durationMs else prev.durationMs,
                albumArt = track.albumArt ?: prev.albumArt,
                positionMs = safeAnchorPos,
                positionUpdateElapsedMs = safeUpdateElapsed,
            )
        } else {
            track
        }
        if (!hasFreshMediaSession) {
            PlaybackStateBus.updateLiveTrack(merged)
        }
        val settings = settingsRepo.settings.value
        if (merged.isPlaying && settings.autoConnectOverlay && autoConnectedSongKey != merged.songKey) {
            autoConnectedSongKey = merged.songKey
            if (!settings.lyricsWindowEnabled) {
                settingsRepo.update { it.copy(lyricsWindowEnabled = true, clickThrough = true) }
            }
            LyricsOverlayService.sync(applicationContext, settingsRepo.settings.value)
        }
        fetchLyricsIfNeeded(merged, forceRetry = false)
    }

    private fun syncTrackedControllers(controllers: List<MediaController>) {
        val allowed = controllers.filter { isPackageAllowed(it.packageName) }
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

        // Attach callbacks explicitly on the main Looper for reliable OEM delivery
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
                runCatching { ctrl.registerCallback(cb, mainHandler) }
                trackedControllers[token] = ctrl
                trackedCallbacks[token] = cb
            }
        }

        pickBestAndPush()
    }

    private fun pickBestAndPush() {
        val allowed = trackedControllers.values.toList()
        val candidates = allowed.filter { hasUsableTitle(it.metadata) }.sortedWith(
            compareByDescending<MediaController> {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            }.thenByDescending {
                it.playbackState?.state == PlaybackState.STATE_BUFFERING
            }.thenByDescending {
                isSpotifyPkg(it.packageName) || isYtMusicPkg(it.packageName)
            }.thenByDescending {
                it.playbackState?.lastPositionUpdateTime ?: 0L
            }
        )

        val best = candidates.firstOrNull()
        val offlineActive = PlaybackStateBus.isOfflineModeActive()
        val offlinePlaying = PlaybackStateBus.offlinePlayback.value.isPlaying

        if (best != null) {
            val bestIsPlaying = best.playbackState?.state == PlaybackState.STATE_PLAYING
            if (offlineActive && (!bestIsPlaying || offlinePlaying)) {
                // Keep offline session undisturbed unless user explicitly starts playing an online app
                return
            }
            if (offlineActive && bestIsPlaying && !offlinePlaying) {
                PlaybackStateBus.clearOfflineState()
            }
            activeController = best
            pushControllerState(best)
            return
        }

        if (offlineActive) {
            return
        }

        // Fallback when MediaSession metadata is temporarily blank on Spotify / OEM skins
        val notifTrack = findNotificationTextFallbackTrack()
        if (notifTrack != null) {
            activeController = allowed.firstOrNull { isSpotifyPkg(it.packageName) || isYtMusicPkg(it.packageName) }
            applyBroadcastTrack(notifTrack)
            return
        }

        val currentLive = PlaybackStateBus.liveTrack.value
        val freshSpotifyBroadcast = currentLive != null &&
            currentLive.source == MusicSource.SPOTIFY &&
            currentLive.isPlaying &&
            (SystemClock.elapsedRealtime() - currentLive.positionUpdateElapsedMs) < 12_000L
        if (!freshSpotifyBroadcast) {
            clearLiveState()
        }
    }

    private fun clearLiveState() {
        activeController = null
        if (lastFetchedSongKey.isNotEmpty() || PlaybackStateBus.liveTrack.value != null) {
            lastFetchedSongKey = ""
            lastFetchedHasDuration = false
            lastFetchedStatus = LyricsLoadStatus.IDLE
            lastRetryAttemptMs = 0L
            autoConnectedSongKey = ""
            cachedArtSongKey = ""
            cachedArtBitmap = null
            lyricsFetchJob?.cancel()
            PlaybackStateBus.updateLiveTrack(null)
            PlaybackStateBus.updateLyricsState(LyricsState())
        }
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
        val duration = rawDuration.coerceAtLeast(1_000L)

        val tempKey = "${artist.replace(Regex("\\s+"), " ").lowercase()}|${title.replace(Regex("\\s+"), " ").lowercase()}"
        val scaledArt = if (tempKey == cachedArtSongKey && cachedArtBitmap != null) {
            cachedArtBitmap
        } else {
            val rawArt: Bitmap? = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            rawArt?.let { scaleArtSafely(it) }.also {
                cachedArtSongKey = tempKey
                cachedArtBitmap = it
            }
        }

        val source = when {
            isSpotifyPkg(ctrl.packageName) -> MusicSource.SPOTIFY
            isYtMusicPkg(ctrl.packageName) -> MusicSource.YOUTUBE_MUSIC
            else -> MusicSource.OTHER
        }

        val isPlaying = state?.state == PlaybackState.STATE_PLAYING
        val speed = state?.playbackSpeed?.takeIf { it in 0.25f..4f } ?: 1f
        val nowElapsed = SystemClock.elapsedRealtime()
        val prevLive = PlaybackStateBus.liveTrack.value
        val sameSong = prevLive != null && prevLive.songKey == tempKey

        // Guard against PLAYBACK_POSITION_UNKNOWN (-1L) snapping lyrics back to 0:00
        val rawPos = state?.position ?: PlaybackState.PLAYBACK_POSITION_UNKNOWN
        val position = when {
            rawPos >= 0L -> rawPos.coerceAtMost(if (duration > 5_000L) duration else Long.MAX_VALUE)
            sameSong && prevLive != null -> PlaybackStateBus.interpolatedPositionMs(prevLive)
            else -> 0L
        }
        // Guard against OEM/Bluetooth future or invalid lastPositionUpdateTime timestamps
        val rawUpdateTime = state?.lastPositionUpdateTime ?: 0L
        val updateTime = if (rawUpdateTime > 0L && rawUpdateTime <= nowElapsed + 250L && (nowElapsed - rawUpdateTime) < 300_000L) {
            rawUpdateTime
        } else {
            nowElapsed
        }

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

        // Compare incoming position against the *interpolated* live clock (not the old anchor)
        // with a tight 35ms tolerance so Spotify / YouTube Music delays never accumulate.
        val prevInterpPos = if (prevLive != null && sameSong) {
            PlaybackStateBus.interpolatedPositionMs(prevLive)
        } else {
            -1L
        }
        val incomingInterpPos = PlaybackStateBus.interpolatedPositionMs(track)
        val shouldUpdate = prevLive == null || com.example.data.LyricsSyncEngine.shouldAcceptOnlineClockUpdate(
            sameSong = sameSong,
            prevIsPlaying = prevLive.isPlaying,
            prevSpeed = prevLive.playbackSpeed,
            prevDurationMs = prevLive.durationMs,
            prevHasArt = prevLive.albumArt != null,
            prevInterpolatedPosMs = prevInterpPos,
            nextIsPlaying = track.isPlaying,
            nextSpeed = track.playbackSpeed,
            nextDurationMs = track.durationMs,
            nextHasArt = track.albumArt != null,
            nextPosMs = incomingInterpPos,
            driftThresholdMs = 35L,
        )
        if (shouldUpdate) {
            PlaybackStateBus.updateLiveTrack(track)
        }

        // Auto-open floating lyrics once per song when playback starts (even if shortcut keeps service alive)
        val settings = settingsRepo.settings.value
        if (isPlaying && settings.autoConnectOverlay && autoConnectedSongKey != track.songKey) {
            autoConnectedSongKey = track.songKey
            if (!settings.lyricsWindowEnabled) {
                settingsRepo.update { it.copy(lyricsWindowEnabled = true, clickThrough = true) }
            }
            LyricsOverlayService.sync(applicationContext, settingsRepo.settings.value)
        } else if (settings.lyricsWindowEnabled || settings.showNowPlayingOverlay) {
            if (!PlaybackStateBus.isOverlayServiceRunning.value) {
                LyricsOverlayService.sync(applicationContext, settings)
            }
        }

        fetchLyricsIfNeeded(track, forceRetry = false)
    }

    private fun fetchLyricsIfNeeded(track: MediaTrackInfo, forceRetry: Boolean) {
        val hasDuration = track.durationMs > 5_000L
        val songChanged = track.songKey != lastFetchedSongKey
        val durationArrivedForFailedLookup = !songChanged &&
            hasDuration && !lastFetchedHasDuration &&
            (lastFetchedStatus == LyricsLoadStatus.NOT_FOUND || lastFetchedStatus == LyricsLoadStatus.OFFLINE)
        val cooldownElapsed = (SystemClock.elapsedRealtime() - lastRetryAttemptMs) > 6_000L
        val shouldRetryFailed = !songChanged && cooldownElapsed &&
            (lastFetchedStatus == LyricsLoadStatus.OFFLINE || lastFetchedStatus == LyricsLoadStatus.NOT_FOUND) &&
            isNetworkConnected() && track.isPlaying

        if (songChanged || durationArrivedForFailedLookup || forceRetry || shouldRetryFailed) {
            val expectedKey = track.songKey
            lastFetchedSongKey = expectedKey
            lastFetchedHasDuration = hasDuration
            lastFetchedStatus = LyricsLoadStatus.LOADING
            lastRetryAttemptMs = SystemClock.elapsedRealtime()

            lyricsFetchJob?.cancel()
            // Immediately wipe stale lyrics so two songs NEVER overlap or collide!
            PlaybackStateBus.updateLyricsState(
                LyricsState(songKey = expectedKey, lines = emptyList(), rawLrc = "", status = LyricsLoadStatus.LOADING)
            )

            lyricsFetchJob = serviceScope.launch {
                val online = isNetworkConnected()
                val fetched = lyricsRepo.loadLyricsForTrack(
                    track = track,
                    autoFetchOnline = settingsRepo.settings.value.autoFetchLyrics,
                )
                val finalState = if (!online && fetched.lines.isEmpty()) {
                    fetched.copy(status = LyricsLoadStatus.OFFLINE)
                } else {
                    fetched
                }
                // Strict race guard: only apply if the song is still the active track!
                if (lastFetchedSongKey == expectedKey && PlaybackStateBus.liveTrack.value?.songKey == expectedKey) {
                    lastFetchedStatus = finalState.status
                    PlaybackStateBus.updateLyricsState(finalState)
                }
            }
        }
    }

    private fun scaleArtSafely(bitmap: Bitmap): Bitmap {
        val maxDim = 160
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
        /** Parses Spotify's Device Broadcast Status extras into a live MediaTrackInfo. */
        fun parseSpotifyBroadcast(intent: Intent): MediaTrackInfo? {
            val title = intent.getStringExtra("track")?.trim().orEmpty()
            if (title.isEmpty()) return null
            val artist = intent.getStringExtra("artist")?.trim().orEmpty()
            val album = intent.getStringExtra("album")?.trim().orEmpty()
            val durationMs = when {
                intent.hasExtra("length") -> intent.getIntExtra("length", 0).toLong()
                else -> intent.getLongExtra("duration", 0L)
            }.coerceAtLeast(1_000L)
            val isPlaying = intent.getBooleanExtra("playing", true)
            val rawPos = when {
                intent.hasExtra("playbackPosition") -> intent.getIntExtra("playbackPosition", 0).toLong()
                else -> intent.getLongExtra("position", 0L)
            }.coerceAtLeast(0L)
            return MediaTrackInfo(
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                positionMs = rawPos,
                isPlaying = isPlaying,
                playbackSpeed = 1f,
                positionUpdateElapsedMs = SystemClock.elapsedRealtime(),
                source = MusicSource.SPOTIFY,
                packageName = "com.spotify.music",
                albumArt = null,
            )
        }
    }
}
