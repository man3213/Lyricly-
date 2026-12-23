package com.example.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.example.MainActivity
import com.example.data.AppLanguage
import com.example.data.PlaybackStateBus
import com.example.data.SettingsRepository

/**
 * Android Quick Settings Tile allowing users to toggle the floating Lyricly overlay window
 * directly from the top notification shade — even while inside games or other apps.
 */
@RequiresApi(Build.VERSION_CODES.N)
class LyricsQuickSettingsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileVisual()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        syncTileVisual()
    }

    override fun onClick() {
        super.onClick()
        val settingsRepo = SettingsRepository.getInstance(applicationContext)
        val current = settingsRepo.settings.value
        val turningOn = !current.lyricsWindowEnabled

        if (turningOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            openMainApp()
            syncTileVisual()
            return
        }

        val unlockAndRun = Runnable {
            settingsRepo.update {
                it.copy(
                    lyricsWindowEnabled = turningOn,
                    clickThrough = true,
                )
            }
            val updated = settingsRepo.settings.value
            PlaybackStateBus.refreshPermissions(applicationContext)
            LyricsOverlayService.sync(applicationContext, updated)
            syncTileVisual()
        }

        if (isLocked) {
            unlockAndRun(unlockAndRun)
        } else {
            unlockAndRun.run()
        }
    }

    private fun openMainApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    this,
                    4209,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    private fun syncTileVisual() {
        val tile = qsTile ?: return
        val settings = SettingsRepository.getInstance(applicationContext).settings.value
        val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
        val isActive = settings.lyricsWindowEnabled && canOverlay
        val isId = settings.language == AppLanguage.ID

        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Lyricly"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !canOverlay -> if (isId) "Butuh izin" else "Needs setup"
                isActive -> if (isId) "Lirik Aktif" else "Lyrics ON"
                else -> if (isId) "Mati" else "Off"
            }
        }
        tile.updateTile()
    }

    companion object {
        fun requestTileSync(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val component = ComponentName(context, LyricsQuickSettingsTileService::class.java)
                runCatching { requestListeningState(context, component) }
            }
        }
    }
}
