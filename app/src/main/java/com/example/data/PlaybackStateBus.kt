package com.example.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.content.ContextCompat
import com.example.service.MusicNotificationListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface TransportController {
    fun togglePlayPause()
    fun skipNext()
    fun skipPrevious()
    fun seekTo(positionMs: Long)
    fun refreshActiveSession() {}
}

object PlaybackStateBus {
    private val _liveTrack = MutableStateFlow<MediaTrackInfo?>(null)
    val liveTrack: StateFlow<MediaTrackInfo?> = _liveTrack.asStateFlow()

    private val _lyricsState = MutableStateFlow(LyricsState())
    val lyricsState: StateFlow<LyricsState> = _lyricsState.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionStatus())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _isOverlayServiceRunning = MutableStateFlow(false)
    val isOverlayServiceRunning: StateFlow<Boolean> = _isOverlayServiceRunning.asStateFlow()

    private val _offlinePlayback = MutableStateFlow(OfflinePlaybackInfo())
    val offlinePlayback: StateFlow<OfflinePlaybackInfo> = _offlinePlayback.asStateFlow()

    private val _pendingOpenTapSync = MutableStateFlow(false)
    val pendingOpenTapSync: StateFlow<Boolean> = _pendingOpenTapSync.asStateFlow()

    @Volatile
    private var transportController: TransportController? = null

    @Volatile
    private var offlineController: TransportController? = null

    @Volatile
    private var listenerConnected: Boolean = false

    fun updateLiveTrack(track: MediaTrackInfo?) {
        _liveTrack.value = track
    }

    fun updateLyricsState(state: LyricsState) {
        _lyricsState.value = state
    }

    fun updateOfflinePlayback(info: OfflinePlaybackInfo) {
        _offlinePlayback.value = info
    }

    fun setOverlayServiceRunning(running: Boolean) {
        _isOverlayServiceRunning.value = running
    }

    fun requestOpenTapSync() {
        _pendingOpenTapSync.value = true
    }

    fun consumeOpenTapSync() {
        _pendingOpenTapSync.value = false
    }

    fun setListenerConnected(connected: Boolean) {
        listenerConnected = connected
        _permissions.value = _permissions.value.copy(isListenerConnected = connected)
    }

    fun registerTransportController(controller: TransportController?) {
        transportController = controller
    }

    fun registerOfflineController(controller: TransportController?) {
        offlineController = controller
    }

    fun isOfflineModeActive(): Boolean = _offlinePlayback.value.activeTrackId != null

    fun clearOfflineState() {
        _offlinePlayback.value = OfflinePlaybackInfo(
            activeTrackId = null,
            activePlaylistId = null,
            isPlaying = false,
            repeatMode = _offlinePlayback.value.repeatMode,
            shuffleEnabled = _offlinePlayback.value.shuffleEnabled,
        )
    }

    fun requestSessionRefresh() {
        if (!isOfflineModeActive()) {
            transportController?.refreshActiveSession()
        }
    }

    fun forceRebindListener(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val component = ComponentName(context, MusicNotificationListenerService::class.java)
            runCatching { NotificationListenerService.requestRebind(component) }
        }
        requestSessionRefresh()
    }

    fun pauseOnlineIfPlaying() {
        val live = _liveTrack.value
        if (live != null && live.source != MusicSource.OFFLINE && live.isPlaying) {
            transportController?.togglePlayPause()
        }
    }

    fun togglePlayPause(): Boolean {
        val controller = if (isOfflineModeActive()) offlineController else transportController
        if (controller != null && _liveTrack.value != null) {
            controller.togglePlayPause()
            return true
        }
        return false
    }

    fun skipNext(): Boolean {
        val controller = if (isOfflineModeActive()) offlineController else transportController
        if (controller != null && _liveTrack.value != null) {
            controller.skipNext()
            return true
        }
        return false
    }

    fun skipPrevious(): Boolean {
        val controller = if (isOfflineModeActive()) offlineController else transportController
        if (controller != null && _liveTrack.value != null) {
            controller.skipPrevious()
            return true
        }
        return false
    }

    fun seekTo(positionMs: Long): Boolean {
        val controller = if (isOfflineModeActive()) offlineController else transportController
        if (controller != null && _liveTrack.value != null) {
            controller.seekTo(positionMs)
            return true
        }
        return false
    }

    fun refreshPermissions(context: Context) {
        val overlayGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ) ?: ""
        val listenerComponent = ComponentName(context, MusicNotificationListenerService::class.java)
        val listenerGranted = flat.split(":").any { item ->
            val cn = ComponentName.unflattenFromString(item)
            cn == listenerComponent || item.contains(context.packageName)
        }
        val postNotifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        _permissions.value = PermissionStatus(
            hasOverlayPermission = overlayGranted,
            hasNotificationListenerPermission = listenerGranted,
            hasPostNotificationPermission = postNotifGranted,
            isListenerConnected = listenerGranted && listenerConnected,
        )
        // Only requestRebind when granted but NOT actively bound — calling it repeatedly on
        // an already-bound listener can bounce/disconnect MediaSession callbacks on some OEM skins.
        if (listenerGranted && !listenerConnected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { NotificationListenerService.requestRebind(listenerComponent) }
        }
    }

    fun interpolatedPositionMs(track: MediaTrackInfo): Long {
        val maxDur = if (track.durationMs > 5_000L) track.durationMs else Long.MAX_VALUE
        val basePos = track.positionMs.coerceIn(0L, maxDur)
        if (!track.isPlaying || track.positionUpdateElapsedMs <= 0L) {
            return basePos
        }
        val rawDelta = SystemClock.elapsedRealtime() - track.positionUpdateElapsedMs
        val delta = if (rawDelta in 0L..86_400_000L) rawDelta else 0L
        val speed = track.playbackSpeed.takeIf { it in 0.25f..4f } ?: 1f
        val raw = basePos + (delta * speed).toLong()
        return raw.coerceIn(0L, maxDur)
    }
}
