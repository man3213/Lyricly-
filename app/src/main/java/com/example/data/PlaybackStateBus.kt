package com.example.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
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

    private val _lyricsState = MutableStateFlow(DemoCatalog.sampleLyricsState())
    val lyricsState: StateFlow<LyricsState> = _lyricsState.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionStatus())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _isOverlayServiceRunning = MutableStateFlow(false)
    val isOverlayServiceRunning: StateFlow<Boolean> = _isOverlayServiceRunning.asStateFlow()

    @Volatile
    private var transportController: TransportController? = null

    fun updateLiveTrack(track: MediaTrackInfo?) {
        _liveTrack.value = track
    }

    fun updateLyricsState(state: LyricsState) {
        _lyricsState.value = state
    }

    fun setOverlayServiceRunning(running: Boolean) {
        _isOverlayServiceRunning.value = running
    }

    fun registerTransportController(controller: TransportController?) {
        transportController = controller
    }

    fun requestSessionRefresh() {
        transportController?.refreshActiveSession()
    }

    fun togglePlayPause(): Boolean {
        val controller = transportController
        if (controller != null && _liveTrack.value != null) {
            controller.togglePlayPause()
            return true
        }
        return false
    }

    fun skipNext(): Boolean {
        val controller = transportController
        if (controller != null && _liveTrack.value != null) {
            controller.skipNext()
            return true
        }
        return false
    }

    fun skipPrevious(): Boolean {
        val controller = transportController
        if (controller != null && _liveTrack.value != null) {
            controller.skipPrevious()
            return true
        }
        return false
    }

    fun seekTo(positionMs: Long): Boolean {
        val controller = transportController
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
        )
    }

    fun interpolatedPositionMs(track: MediaTrackInfo): Long {
        if (!track.isPlaying || track.positionUpdateElapsedMs <= 0L) {
            return track.positionMs.coerceIn(0L, track.durationMs.coerceAtLeast(1L))
        }
        val delta = (SystemClock.elapsedRealtime() - track.positionUpdateElapsedMs).coerceAtLeast(0L)
        val raw = track.positionMs + (delta * track.playbackSpeed.coerceAtLeast(0.5f)).toLong()
        return raw.coerceIn(0L, track.durationMs.coerceAtLeast(1L))
    }
}
