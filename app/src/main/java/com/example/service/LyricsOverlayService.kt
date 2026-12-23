package com.example.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppLanguage
import com.example.data.LyricAnimationStyle
import android.content.BroadcastReceiver
import android.content.IntentFilter
import com.example.data.AlbumArtColorExtractor
import com.example.data.LyricsLoadStatus
import com.example.data.LyricsRepository
import com.example.data.LyricsState
import com.example.data.MediaTrackInfo
import com.example.data.OverlaySettings
import com.example.data.PlaybackStateBus
import com.example.data.SettingsRepository
import com.example.security.AppIntegrityGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class LyricsOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var settingsRepo: SettingsRepository

    private var lyricsView: Lyrics3DOverlayView? = null
    private var lyricsParams: WindowManager.LayoutParams? = null
    private var lyricsWasClickThrough: Boolean? = null

    private var nowPlayingView: NowPlayingOverlayView? = null
    private var nowPlayingParams: WindowManager.LayoutParams? = null
    private var nowPlayingWasClickThrough: Boolean? = null

    private var shortcutView: FloatingShortcutView? = null
    private var shortcutParams: WindowManager.LayoutParams? = null
    private var shortcutExpanded: Boolean = false
    private var shortcutDragStartX: Int = 0
    private var shortcutDragStartY: Int = 0

    private var latestSettings: OverlaySettings = OverlaySettings()
    private var latestTrack: MediaTrackInfo? = null
    private var latestLyrics: LyricsState = LyricsState()
    private var lastNotifClickThrough: Boolean? = null
    private var lastTileLyricsEnabled: Boolean? = null
    private var spotifyFallbackRegistered = false
    private var powerReceiverRegistered = false
    private var isScreenInteractive = true
    private var isOsPowerSaveMode = false
    private lateinit var lyricsRepo: LyricsRepository

    private val powerStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val act = intent?.action ?: return
            when (act) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    if (latestSettings.powerSaveAutoPause) {
                        lyricsView?.trimCaches()
                        AlbumArtColorExtractor.clearCache()
                    }
                    syncWindows(latestSettings, latestTrack, latestLyrics)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    syncWindows(latestSettings, latestTrack, latestLyrics)
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                    isOsPowerSaveMode = pm?.isPowerSaveMode == true
                    syncWindows(latestSettings, latestTrack, latestLyrics)
                }
            }
        }
    }

    private val spotifyFallbackReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val s = settingsRepo.settings.value
            if (!s.detectSpotify) return
            val act = intent?.action ?: return
            if (act != "com.spotify.music.metadatachanged" &&
                act != "com.spotify.music.playbackstatechanged"
            ) return
            // Only intervene if NotificationListener isn't actively connected
            if (PlaybackStateBus.permissions.value.isListenerConnected) return
            val parsed = MusicNotificationListenerService.parseSpotifyBroadcast(intent) ?: return
            PlaybackStateBus.updateLiveTrack(parsed)
            if (parsed.isPlaying && s.autoConnectOverlay && !s.lyricsWindowEnabled) {
                settingsRepo.update { it.copy(lyricsWindowEnabled = true, clickThrough = true) }
            }
            if (PlaybackStateBus.lyricsState.value.songKey != parsed.songKey) {
                val expectedKey = parsed.songKey
                PlaybackStateBus.updateLyricsState(
                    LyricsState(songKey = expectedKey, status = LyricsLoadStatus.LOADING)
                )
                serviceScope.launch {
                    val fetched = lyricsRepo.loadLyricsForTrack(parsed, autoFetchOnline = s.autoFetchLyrics)
                    if (PlaybackStateBus.liveTrack.value?.songKey == expectedKey) {
                        PlaybackStateBus.updateLyricsState(fetched)
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        settingsRepo = SettingsRepository.getInstance(applicationContext)
        lyricsRepo = LyricsRepository.getInstance(applicationContext)
        if (!AppIntegrityGuard.isSafeToRun(this)) {
            stopSelf()
            return
        }
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenInteractive = pm?.isInteractive ?: true
        isOsPowerSaveMode = pm?.isPowerSaveMode == true
        createNotificationChannel()
        startForegroundSafely()
        PlaybackStateBus.setOverlayServiceRunning(true)
        registerSpotifyFallback()
        registerPowerReceiver()

        serviceScope.launch {
            combine(
                settingsRepo.settings,
                PlaybackStateBus.liveTrack,
                PlaybackStateBus.lyricsState,
            ) { settings, track, lyrics ->
                Triple(settings, track, lyrics)
            }.collect { (settings, track, lyrics) ->
                latestSettings = settings
                latestTrack = track
                latestLyrics = lyrics
                syncWindows(settings, track, lyrics)
                if (lastNotifClickThrough != settings.clickThrough) {
                    lastNotifClickThrough = settings.clickThrough
                    updateNotification()
                }
                if (lastTileLyricsEnabled != settings.lyricsWindowEnabled) {
                    lastTileLyricsEnabled = settings.lyricsWindowEnabled
                    LyricsQuickSettingsTileService.requestTileSync(applicationContext)
                }
                if (!settings.lyricsWindowEnabled && !settings.showNowPlayingOverlay && !settings.floatingShortcutEnabled) {
                    stopSelf()
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Re-map normalized X/Y fractions immediately on portrait <-> landscape gaming rotation.
        syncWindows(latestSettings, latestTrack, latestLyrics)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                settingsRepo.update {
                    it.copy(
                        lyricsWindowEnabled = false,
                        showNowPlayingOverlay = false,
                        floatingShortcutEnabled = false,
                        clickThrough = true,
                    )
                }
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_LOCK -> {
                settingsRepo.update { it.copy(clickThrough = !it.clickThrough) }
            }
        }
        return START_STICKY
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW || level >= TRIM_MEMORY_BACKGROUND) {
            lyricsView?.trimCaches()
            nowPlayingView?.releaseResources()
        }
    }

    private fun registerSpotifyFallback() {
        if (spotifyFallbackRegistered) return
        val filter = IntentFilter().apply {
            addAction("com.spotify.music.metadatachanged")
            addAction("com.spotify.music.playbackstatechanged")
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(spotifyFallbackReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(spotifyFallbackReceiver, filter)
            }
            spotifyFallbackRegistered = true
        }
    }

    private fun registerPowerReceiver() {
        if (powerReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(powerStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(powerStateReceiver, filter)
            }
            powerReceiverRegistered = true
        }
    }

    override fun onDestroy() {
        if (spotifyFallbackRegistered) {
            runCatching { unregisterReceiver(spotifyFallbackReceiver) }
            spotifyFallbackRegistered = false
        }
        if (powerReceiverRegistered) {
            runCatching { unregisterReceiver(powerStateReceiver) }
            powerReceiverRegistered = false
        }
        AlbumArtColorExtractor.clearCache()
        removeLyricsWindow()
        removeNowPlayingWindow()
        removeShortcutWindow()
        PlaybackStateBus.setOverlayServiceRunning(false)
        LyricsQuickSettingsTileService.requestTileSync(applicationContext)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundSafely() {
        val notification = buildNotification(settingsRepo.settings.value.clickThrough)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(latestSettings.clickThrough))
    }

    private fun getScreenSizePx(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
        }
    }

    private fun maxSafeTouchAlpha(): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val im = getSystemService(Context.INPUT_SERVICE) as? InputManager
            val systemMax = runCatching { im?.maximumObscuringOpacityForTouch ?: 0.8f }.getOrDefault(0.8f)
            return (systemMax - 0.02f).coerceIn(0.5f, 0.78f)
        }
        return 1.0f
    }

    private fun computeWindowAlpha(settings: OverlaySettings): Float {
        val desired = settings.overlayOpacity.coerceIn(0.25f, 1.0f)
        return if (settings.clickThrough) {
            desired.coerceAtMost(maxSafeTouchAlpha())
        } else {
            desired
        }
    }

    private fun syncWindows(
        settings: OverlaySettings,
        track: MediaTrackInfo?,
        lyrics: LyricsState,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            removeLyricsWindow()
            removeNowPlayingWindow()
            return
        }

        val density = resources.displayMetrics.density
        val (screenW, screenH) = getScreenSizePx()
        val windowAlpha = computeWindowAlpha(settings)

        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val pausedByScreenOff = settings.powerSaveAutoPause && !isScreenInteractive
        val pausedByLandscape = settings.pauseInLandscapeGames && isLandscape && settings.clickThrough
        val lowPowerMode = settings.powerSaveAutoPause && isOsPowerSaveMode

        if (pausedByScreenOff) {
            removeLyricsWindow()
            removeNowPlayingWindow()
            removeShortcutWindow()
            return
        }

        // 1. 3D / Flat-Paper Lyrics Overlay Window (live music only, or while dragging position)
        val shouldShowLyricsWindow = settings.lyricsWindowEnabled &&
            !pausedByLandscape &&
            (track != null || !settings.clickThrough)

        if (shouldShowLyricsWindow) {
            // Recreate the window when toggling clickThrough so every Android OEM skin
            // immediately rebuilds the OS input channel as truly pass-through.
            if (lyricsView != null && lyricsWasClickThrough != settings.clickThrough) {
                removeLyricsWindow()
            }

            val widthFactor = (settings.lyricsWidthPct / 100f).coerceIn(0.5f, 1.45f)
            val scaleFactor = settings.overlayScale.coerceIn(0.55f, 1.45f)
            val squashFactor = settings.paperSquashY.coerceIn(0.45f, 1.2f)
            val baseW = (300f * density * widthFactor * scaleFactor).roundToInt()
                .coerceIn((150f * density).roundToInt(), screenW)
            val baseH = (196f * density * (0.60f + 0.40f * squashFactor) * scaleFactor).roundToInt()
                .coerceIn((96f * density).roundToInt(), (screenH * 0.70f).roundToInt())

            val posX = ((screenW * settings.lyricsXFrac) - baseW / 2f).roundToInt()
                .coerceIn((-baseW * 0.25f).roundToInt(), (screenW - baseW * 0.75f).roundToInt())
            val posY = ((screenH * settings.lyricsYFrac) - baseH / 2f).roundToInt()
                .coerceIn((-baseH * 0.2f).roundToInt(), (screenH - baseH * 0.8f).roundToInt())

            val view = lyricsView ?: Lyrics3DOverlayView(this).also { v ->
                val lp = buildWindowParams(
                    widthPx = baseW,
                    heightPx = baseH,
                    posX = posX,
                    posY = posY,
                    clickThrough = settings.clickThrough,
                    alwaysOnTop = settings.alwaysOnTop,
                    alpha = windowAlpha,
                )
                configureTouchHandling(v, lp, settings.clickThrough, isLyricsWindow = true)
                windowManager.addView(v, lp)
                lyricsView = v
                lyricsParams = lp
                lyricsWasClickThrough = settings.clickThrough
            }

            lyricsParams?.let { lp ->
                val newFlags = computeWindowFlags(settings.clickThrough, settings.alwaysOnTop)
                if (lp.width != baseW || lp.height != baseH || lp.x != posX || lp.y != posY ||
                    lp.alpha != windowAlpha || lp.flags != newFlags
                ) {
                    lp.width = baseW
                    lp.height = baseH
                    lp.x = posX
                    lp.y = posY
                    lp.alpha = windowAlpha
                    lp.flags = newFlags
                    runCatching { windowManager.updateViewLayout(view, lp) }
                }
            }
            view.updateState(
                newSettings = settings,
                newTrack = track,
                newLyrics = lyrics,
                windowControlsAlpha = true,
                repositionMode = !settings.clickThrough,
                lowPowerMode = lowPowerMode,
            )
        } else {
            removeLyricsWindow()
        }

        // 2. Now Playing Overlay Window (live music only, or while dragging position)
        val shouldShowNowPlaying = settings.showNowPlayingOverlay &&
            !pausedByLandscape &&
            (track != null || !settings.clickThrough)

        if (shouldShowNowPlaying) {
            if (nowPlayingView != null && nowPlayingWasClickThrough != settings.clickThrough) {
                removeNowPlayingWindow()
            }

            val scale = settings.overlayScale.coerceIn(0.65f, 1.3f)
            val npW = (300f * density * scale).roundToInt().coerceAtMost(screenW)
            val npH = (100f * density * scale).roundToInt()
            val posX = ((screenW * settings.nowPlayingXFrac) - npW / 2f).roundToInt()
                .coerceIn(0, (screenW - npW).coerceAtLeast(0))
            val posY = ((screenH * settings.nowPlayingYFrac) - npH / 2f).roundToInt()
                .coerceIn(0, (screenH - npH).coerceAtLeast(0))

            val view = nowPlayingView ?: NowPlayingOverlayView(this).also { v ->
                val lp = buildWindowParams(
                    widthPx = npW,
                    heightPx = npH,
                    posX = posX,
                    posY = posY,
                    clickThrough = settings.clickThrough,
                    alwaysOnTop = settings.alwaysOnTop,
                    alpha = windowAlpha,
                )
                configureTouchHandling(v, lp, settings.clickThrough, isLyricsWindow = false)
                windowManager.addView(v, lp)
                nowPlayingView = v
                nowPlayingParams = lp
                nowPlayingWasClickThrough = settings.clickThrough
            }

            nowPlayingParams?.let { lp ->
                val newFlags = computeWindowFlags(settings.clickThrough, settings.alwaysOnTop)
                if (lp.width != npW || lp.height != npH || lp.x != posX || lp.y != posY ||
                    lp.alpha != windowAlpha || lp.flags != newFlags
                ) {
                    lp.width = npW
                    lp.height = npH
                    lp.x = posX
                    lp.y = posY
                    lp.alpha = windowAlpha
                    lp.flags = newFlags
                    runCatching { windowManager.updateViewLayout(view, lp) }
                }
            }
            view.updateState(settings, track)
        } else {
            removeNowPlayingWindow()
        }

        // 3. Compact Floating Edge Quick Shortcut (auto-docks to edge & fades after 5s idle)
        syncShortcutWindow(settings, track, density, screenW, screenH)
    }

    private fun syncShortcutWindow(
        settings: OverlaySettings,
        track: MediaTrackInfo?,
        density: Float,
        screenW: Int,
        screenH: Int,
    ) {
        if (!settings.floatingShortcutEnabled) {
            removeShortcutWindow()
            return
        }
        val collapsedW = (46f * density).roundToInt()
        val expandedW = (348f * density).roundToInt().coerceAtMost((screenW - 8f * density).roundToInt().coerceAtLeast(collapsedW))
        val targetW = if (shortcutExpanded) expandedW else collapsedW
        val targetH = if (shortcutExpanded) (86f * density).roundToInt() else (56f * density).roundToInt()
        val posX = if (settings.shortcutEdgeLeft) 0 else (screenW - targetW).coerceAtLeast(0)
        val posY = ((screenH * settings.shortcutYFrac) - targetH / 2f).roundToInt()
            .coerceIn((24f * density).roundToInt(), (screenH - targetH - 24f * density).roundToInt().coerceAtLeast(0))

        val view = shortcutView ?: FloatingShortcutView(
            context = this,
            onToggleLyrics = {
                settingsRepo.update { it.copy(lyricsWindowEnabled = !it.lyricsWindowEnabled) }
            },
            onToggleLock = {
                settingsRepo.update { it.copy(clickThrough = !it.clickThrough) }
            },
            onToggleSingleWord = {
                settingsRepo.update {
                    val next = !it.singleWordOnly
                    it.copy(singleWordOnly = next, wordByWord = if (next) true else it.wordByWord)
                }
            },
            onCycleAnimationStyle = {
                val styles = LyricAnimationStyle.entries
                var nextStyle = LyricAnimationStyle.TORN_NOTES
                var lang = AppLanguage.ID
                settingsRepo.update { cur ->
                    lang = cur.language
                    val nextIdx = (cur.animationStyle.ordinal + 1) % styles.size
                    nextStyle = styles[nextIdx]
                    cur.copy(
                        animationStyle = nextStyle,
                        typewriterEnabled = if (nextStyle == LyricAnimationStyle.TYPEWRITER) true else cur.typewriterEnabled,
                    )
                }
                val label = if (lang == AppLanguage.ID) nextStyle.labelId else nextStyle.labelEn
                shortcutView?.showStyleToast(label)
            },
            onPlayPause = { PlaybackStateBus.togglePlayPause() },
            onSkipNext = { PlaybackStateBus.skipNext() },
            onOpenApp = {
                val open = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                runCatching { startActivity(open) }
            },
            onDragMove = { dx, dy, isDown ->
                val lp = shortcutParams ?: return@FloatingShortcutView
                val sv = shortcutView ?: return@FloatingShortcutView
                if (isDown) {
                    shortcutDragStartX = lp.x
                    shortcutDragStartY = lp.y
                } else {
                    val (sw, sh) = getScreenSizePx()
                    lp.x = (shortcutDragStartX + dx).coerceIn(0, (sw - lp.width).coerceAtLeast(0))
                    lp.y = (shortcutDragStartY + dy).coerceIn(0, (sh - lp.height).coerceAtLeast(0))
                    runCatching { windowManager.updateViewLayout(sv, lp) }
                }
            },
            onDragCommitEdge = { snapLeft ->
                val lp = shortcutParams ?: return@FloatingShortcutView
                val (_, sh) = getScreenSizePx()
                val newFrac = ((lp.y + lp.height / 2f) / sh.toFloat()).coerceIn(0.10f, 0.90f)
                settingsRepo.update { it.copy(shortcutEdgeLeft = snapLeft, shortcutYFrac = newFrac) }
            },
            onLayoutModeChanged = { expanded, dockedLeft ->
                shortcutExpanded = expanded
                val lp = shortcutParams ?: return@FloatingShortcutView
                val sv = shortcutView ?: return@FloatingShortcutView
                val (sw, sh) = getScreenSizePx()
                val d = resources.displayMetrics.density
                val w = if (expanded) {
                    (348f * d).roundToInt().coerceAtMost((sw - 8f * d).roundToInt().coerceAtLeast((46f * d).roundToInt()))
                } else {
                    (46f * d).roundToInt()
                }
                val h = if (expanded) (86f * d).roundToInt() else (56f * d).roundToInt()
                lp.width = w
                lp.height = h
                lp.x = if (dockedLeft) 0 else (sw - w).coerceAtLeast(0)
                lp.y = lp.y.coerceIn(0, (sh - lp.height).coerceAtLeast(0))
                runCatching { windowManager.updateViewLayout(sv, lp) }
            },
        ).also { sv ->
            val lp = buildWindowParams(
                widthPx = targetW,
                heightPx = targetH,
                posX = posX,
                posY = posY,
                clickThrough = false,
                alwaysOnTop = true,
                alpha = 1.0f,
            )
            runCatching { windowManager.addView(sv, lp) }
            shortcutView = sv
            shortcutParams = lp
        }

        shortcutParams?.let { lp ->
            val newFlags = computeWindowFlags(clickThrough = false, alwaysOnTop = true)
            if (lp.width != targetW || lp.height != targetH || lp.x != posX || lp.y != posY || lp.flags != newFlags) {
                lp.width = targetW
                lp.height = targetH
                lp.x = posX
                lp.y = posY
                lp.flags = newFlags
                runCatching { windowManager.updateViewLayout(view, lp) }
            }
        }
        val dynamicTint = if (settings.albumArtTintEnabled) {
            AlbumArtColorExtractor.extractTintArgb(track)
        } else {
            null
        }
        view.updateState(settings, track?.isPlaying == true, dynamicAccentArgb = dynamicTint)
    }

    private fun buildWindowParams(
        widthPx: Int,
        heightPx: Int,
        posX: Int,
        posY: Int,
        clickThrough: Boolean,
        alwaysOnTop: Boolean,
        alpha: Float,
    ): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            widthPx,
            heightPx,
            type,
            computeWindowFlags(clickThrough, alwaysOnTop),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = posX
            y = posY
            this.alpha = alpha
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun computeWindowFlags(clickThrough: Boolean, alwaysOnTop: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        if (clickThrough) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        if (alwaysOnTop && !clickThrough) {
            flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        }
        return flags
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun configureTouchHandling(
        view: View,
        params: WindowManager.LayoutParams,
        clickThrough: Boolean,
        isLyricsWindow: Boolean,
    ) {
        if (clickThrough) {
            view.isClickable = false
            view.isFocusable = false
            view.isFocusableInTouchMode = false
            view.setOnTouchListener(null)
            return
        }

        view.isClickable = true
        view.isFocusable = false
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        view.setOnTouchListener { _, event ->
            if (settingsRepo.settings.value.clickThrough) return@setOnTouchListener false
            val (screenW, screenH) = getScreenSizePx()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val minX = (-params.width * 0.25f).roundToInt()
                    val maxX = (screenW - params.width * 0.75f).roundToInt()
                    val minY = (-params.height * 0.2f).roundToInt()
                    val maxY = (screenH - params.height * 0.8f).roundToInt()
                    params.x = (initialX + (event.rawX - initialTouchX).toInt()).coerceIn(minX, maxX)
                    params.y = (initialY + (event.rawY - initialTouchY).toInt()).coerceIn(minY, maxY)
                    runCatching { windowManager.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val centerFracX = ((params.x + params.width / 2f) / screenW.toFloat()).coerceIn(0.05f, 0.95f)
                    val centerFracY = ((params.y + params.height / 2f) / screenH.toFloat()).coerceIn(0.04f, 0.96f)
                    settingsRepo.update {
                        if (isLyricsWindow) {
                            it.copy(
                                lyricsXFrac = centerFracX,
                                lyricsYFrac = centerFracY,
                                lyricsOffsetX = params.x,
                                lyricsOffsetY = params.y,
                            )
                        } else {
                            it.copy(
                                nowPlayingXFrac = centerFracX,
                                nowPlayingYFrac = centerFracY,
                                nowPlayingOffsetX = params.x,
                                nowPlayingOffsetY = params.y,
                            )
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun removeLyricsWindow() {
        lyricsView?.let {
            it.releaseResources()
            runCatching { windowManager.removeView(it) }
        }
        lyricsView = null
        lyricsParams = null
        lyricsWasClickThrough = null
    }

    private fun removeNowPlayingWindow() {
        nowPlayingView?.let {
            it.releaseResources()
            runCatching { windowManager.removeView(it) }
        }
        nowPlayingView = null
        nowPlayingParams = null
        nowPlayingWasClickThrough = null
    }

    private fun removeShortcutWindow() {
        shortcutView?.let {
            it.release()
            runCatching { windowManager.removeView(it) }
        }
        shortcutView = null
        shortcutParams = null
        shortcutExpanded = false
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.overlay_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.overlay_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(isLockedPassThrough: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggleLockIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, LyricsOverlayService::class.java).setAction(ACTION_TOGGLE_LOCK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, LyricsOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val lockActionLabel = if (isLockedPassThrough) {
            getString(R.string.overlay_action_move)
        } else {
            getString(R.string.overlay_action_lock)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_lyricly)
            .setContentTitle(getString(R.string.overlay_notif_title))
            .setContentText(
                if (isLockedPassThrough) getString(R.string.overlay_notif_text)
                else "Geser lirik ke posisi pilihan, lalu ketuk Kunci Sentuhan"
            )
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, lockActionLabel, toggleLockIntent)
            .addAction(0, getString(R.string.overlay_action_stop), stopIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "lyricly_overlay_channel"
        const val NOTIFICATION_ID = 4201
        const val ACTION_STOP = "com.example.lyricly.ACTION_STOP_OVERLAY"
        const val ACTION_TOGGLE_LOCK = "com.example.lyricly.ACTION_TOGGLE_LOCK"

        fun sync(context: Context, settings: OverlaySettings) {
            val wantsAny = settings.lyricsWindowEnabled ||
                settings.showNowPlayingOverlay ||
                settings.floatingShortcutEnabled
            val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
            val safe = AppIntegrityGuard.isSafeToRun(context)
            val intent = Intent(context, LyricsOverlayService::class.java)
            if (wantsAny && canOverlay && safe) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                }
            } else {
                runCatching { context.stopService(intent) }
            }
        }
    }
}
