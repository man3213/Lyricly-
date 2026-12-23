package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.LyricsEntryEntity
import com.example.data.LyricsLoadStatus
import com.example.data.LyricsRepository
import com.example.data.LyricsSearchResult
import com.example.data.LyricsState
import com.example.data.MediaTrackInfo
import com.example.data.OverlaySettings
import com.example.data.PermissionStatus
import com.example.data.PlaybackStateBus
import com.example.data.SettingsRepository
import com.example.service.LyricsOverlayService
import com.example.service.LyricsQuickSettingsTileService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class StudioTab { LYRICS, OVERLAY, SETTINGS }
enum class OverlaySubTab { NOW_PLAYING, BRANDING }

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val settingsRepo = SettingsRepository.getInstance(appContext)
    private val lyricsRepo = LyricsRepository.getInstance(appContext)

    val settings: StateFlow<OverlaySettings> = settingsRepo.settings
    val permissions: StateFlow<PermissionStatus> = PlaybackStateBus.permissions
    val lyricsState: StateFlow<LyricsState> = PlaybackStateBus.lyricsState
    val activeTrack: StateFlow<MediaTrackInfo?> = PlaybackStateBus.liveTrack
    val customLyrics: StateFlow<List<LyricsEntryEntity>> = lyricsRepo.customLyrics
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedTab = MutableStateFlow(StudioTab.LYRICS)
    val selectedTab: StateFlow<StudioTab> = _selectedTab.asStateFlow()

    private val _overlaySubTab = MutableStateFlow(OverlaySubTab.NOW_PLAYING)
    val overlaySubTab: StateFlow<OverlaySubTab> = _overlaySubTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _showEditLyricsSheet = MutableStateFlow(false)
    val showEditLyricsSheet: StateFlow<Boolean> = _showEditLyricsSheet.asStateFlow()

    private val _clockPositionMs = MutableStateFlow(0L)
    val clockPositionMs: StateFlow<Long> = _clockPositionMs.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _onlineSearchResults = MutableStateFlow<List<LyricsSearchResult>>(emptyList())
    val onlineSearchResults: StateFlow<List<LyricsSearchResult>> = _onlineSearchResults.asStateFlow()

    private val _isSearchingOnline = MutableStateFlow(false)
    val isSearchingOnline: StateFlow<Boolean> = _isSearchingOnline.asStateFlow()

    init {
        refreshPermissions()
        // UI timestamp clock only — Lyrics3DOverlayView self-drives at 60fps directly from PlaybackStateBus
        // so Compose avoids 60Hz recompositions and slashes GC / RAM usage.
        viewModelScope.launch {
            while (true) {
                val live = PlaybackStateBus.liveTrack.value
                if (live != null) {
                    _clockPositionMs.value = PlaybackStateBus.interpolatedPositionMs(live)
                    delay(if (live.isPlaying) 160L else 400L)
                } else {
                    if (_clockPositionMs.value != 0L) _clockPositionMs.value = 0L
                    delay(500L)
                }
            }
        }
    }

    fun selectTab(tab: StudioTab) {
        _selectedTab.value = tab
    }

    fun selectOverlaySubTab(subTab: OverlaySubTab) {
        _overlaySubTab.value = subTab
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun openEditLyrics() {
        _onlineSearchResults.value = emptyList()
        _showEditLyricsSheet.value = true
    }

    fun closeEditLyrics() {
        _showEditLyricsSheet.value = false
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showToast(message: String) {
        _toastMessage.value = message
    }

    fun refreshPermissions() {
        PlaybackStateBus.refreshPermissions(appContext)
        PlaybackStateBus.requestSessionRefresh()
        LyricsOverlayService.sync(appContext, settingsRepo.settings.value)
    }

    fun updateSettings(transform: (OverlaySettings) -> OverlaySettings) {
        settingsRepo.update(transform)
        LyricsOverlayService.sync(appContext, settingsRepo.settings.value)
    }

    fun toggleLyricsWindow(enabled: Boolean): Boolean {
        refreshPermissions()
        if (enabled && !permissions.value.hasOverlayPermission) {
            _toastMessage.value = stringsFor(settings.value.language).overlayPermissionToast
            return false
        }
        updateSettings { it.copy(lyricsWindowEnabled = enabled, clickThrough = true) }
        LyricsQuickSettingsTileService.requestTileSync(appContext)
        return true
    }

    fun toggleNowPlayingOverlay(enabled: Boolean): Boolean {
        refreshPermissions()
        if (enabled && !permissions.value.hasOverlayPermission) {
            _toastMessage.value = stringsFor(settings.value.language).overlayPermissionToast
            return false
        }
        updateSettings { it.copy(showNowPlayingOverlay = enabled) }
        return true
    }

    fun resetPositions() {
        settingsRepo.resetPositions()
        LyricsOverlayService.sync(appContext, settingsRepo.settings.value)
        _toastMessage.value = stringsFor(settings.value.language).positionsResetDone
    }

    fun togglePlayPause() {
        PlaybackStateBus.togglePlayPause()
    }

    fun skipNext() {
        PlaybackStateBus.skipNext()
    }

    fun skipPrevious() {
        PlaybackStateBus.skipPrevious()
    }

    fun saveCustomLyrics(rawLrc: String) {
        val track = activeTrack.value ?: return
        viewModelScope.launch {
            val saved = lyricsRepo.saveCustomLyrics(track, rawLrc)
            if (activeTrack.value?.songKey == track.songKey) {
                PlaybackStateBus.updateLyricsState(saved)
            }
            _showEditLyricsSheet.value = false
        }
    }

    fun fetchLyricsOnline() {
        val track = activeTrack.value ?: return
        viewModelScope.launch {
            PlaybackStateBus.updateLyricsState(
                LyricsState(songKey = track.songKey, lines = emptyList(), rawLrc = "", status = LyricsLoadStatus.LOADING)
            )
            val fetched = lyricsRepo.loadLyricsForTrack(
                track = track,
                autoFetchOnline = true,
                forceRefreshOnline = true,
            )
            if (activeTrack.value?.songKey == track.songKey) {
                PlaybackStateBus.updateLyricsState(fetched)
            }
        }
    }

    fun searchLyricsOnline(query: String) {
        if (query.trim().length < 2) return
        viewModelScope.launch {
            _isSearchingOnline.value = true
            _onlineSearchResults.value = lyricsRepo.searchOnline(query)
            _isSearchingOnline.value = false
        }
    }

    fun applySearchResult(result: LyricsSearchResult) {
        val track = activeTrack.value ?: return
        viewModelScope.launch {
            val applied = lyricsRepo.applySearchResult(track, result)
            if (activeTrack.value?.songKey == track.songKey) {
                PlaybackStateBus.updateLyricsState(applied)
            }
            _showEditLyricsSheet.value = false
        }
    }

    fun deleteCustomLyrics(songKey: String) {
        viewModelScope.launch {
            lyricsRepo.deleteCustomLyrics(songKey)
            val current = activeTrack.value
            if (current != null && current.songKey == songKey) {
                val reloaded = lyricsRepo.loadLyricsForTrack(current, autoFetchOnline = true)
                if (activeTrack.value?.songKey == songKey) {
                    PlaybackStateBus.updateLyricsState(reloaded)
                }
            }
        }
    }

    fun resetCurrentTrackLyrics() {
        val track = activeTrack.value ?: return
        deleteCustomLyrics(track.songKey)
    }
}
