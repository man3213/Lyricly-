package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppLanguage
import com.example.data.AudioMetadataPreview
import com.example.data.ImportResult
import com.example.data.LyricsEntryEntity
import com.example.data.LyricsLoadStatus
import com.example.data.LyricsRepository
import com.example.data.LyricsSearchResult
import com.example.data.LyricsState
import com.example.data.MediaTrackInfo
import com.example.data.OfflineLibraryRepository
import com.example.data.OfflineMediaImporter
import com.example.data.OfflinePlaybackInfo
import com.example.data.OfflinePlaylistTrackCrossRef
import com.example.data.OfflineTrackEntity
import com.example.data.OverlaySettings
import com.example.data.PermissionStatus
import com.example.data.PlaybackStateBus
import com.example.data.PlaylistSummary
import com.example.data.SettingsRepository
import com.example.service.LyricsOverlayService
import com.example.service.OfflineAudioPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class StudioTab { LYRICS, OVERLAY, OFFLINE, SETTINGS }
enum class OverlaySubTab { NOW_PLAYING, BRANDING }
enum class OfflineSubTab { SONGS, PLAYLISTS }

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val settingsRepo = SettingsRepository.getInstance(appContext)
    private val lyricsRepo = LyricsRepository.getInstance(appContext)
    private val offlineRepo = OfflineLibraryRepository.getInstance(appContext)
    private val offlinePlayer = OfflineAudioPlayer.getInstance(appContext)

    val settings: StateFlow<OverlaySettings> = settingsRepo.settings
    val permissions: StateFlow<PermissionStatus> = PlaybackStateBus.permissions
    val lyricsState: StateFlow<LyricsState> = PlaybackStateBus.lyricsState
    val activeTrack: StateFlow<MediaTrackInfo?> = PlaybackStateBus.liveTrack
    val offlinePlayback: StateFlow<OfflinePlaybackInfo> = PlaybackStateBus.offlinePlayback
    val customLyrics: StateFlow<List<LyricsEntryEntity>> = lyricsRepo.customLyrics
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val offlineTracks: StateFlow<List<OfflineTrackEntity>> = offlineRepo.allTracks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val playlistSummaries: StateFlow<List<PlaylistSummary>> = offlineRepo.playlistSummaries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val offlineCrossRefs: StateFlow<List<OfflinePlaylistTrackCrossRef>> = offlineRepo.allCrossRefs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedTab = MutableStateFlow(StudioTab.LYRICS)
    val selectedTab: StateFlow<StudioTab> = _selectedTab.asStateFlow()

    private val _overlaySubTab = MutableStateFlow(OverlaySubTab.NOW_PLAYING)
    val overlaySubTab: StateFlow<OverlaySubTab> = _overlaySubTab.asStateFlow()

    private val _offlineSubTab = MutableStateFlow(OfflineSubTab.SONGS)
    val offlineSubTab: StateFlow<OfflineSubTab> = _offlineSubTab.asStateFlow()

    private val _selectedPlaylistId = MutableStateFlow<String?>(null)
    val selectedPlaylistId: StateFlow<String?> = _selectedPlaylistId.asStateFlow()

    private val _isImportingOffline = MutableStateFlow(false)
    val isImportingOffline: StateFlow<Boolean> = _isImportingOffline.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _showEditLyricsSheet = MutableStateFlow(false)
    val showEditLyricsSheet: StateFlow<Boolean> = _showEditLyricsSheet.asStateFlow()

    private val _showTapSyncSheet = MutableStateFlow(false)
    val showTapSyncSheet: StateFlow<Boolean> = _showTapSyncSheet.asStateFlow()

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
        viewModelScope.launch {
            PlaybackStateBus.pendingOpenTapSync.collect { requested ->
                if (requested) {
                    PlaybackStateBus.consumeOpenTapSync()
                    _showTapSyncSheet.value = true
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

    fun selectOfflineSubTab(subTab: OfflineSubTab) {
        _offlineSubTab.value = subTab
        if (subTab != OfflineSubTab.PLAYLISTS) {
            _selectedPlaylistId.value = null
        }
    }

    fun openPlaylist(playlistId: String?) {
        _selectedPlaylistId.value = playlistId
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

    fun openTapSync() {
        _showTapSyncSheet.value = true
    }

    fun closeTapSync() {
        _showTapSyncSheet.value = false
    }

    fun applyLyricsOffset(offsetSec: Float) {
        val rounded = com.example.data.LyricsSyncEngine.roundOffsetSec(offsetSec)
        updateSettings { it.copy(lyricsOffsetSec = rounded) }
        val formatted = if (kotlin.math.abs(rounded) < 0.005f) {
            "0.00s"
        } else {
            String.format(java.util.Locale.US, "%+.2fs", rounded)
        }
        _toastMessage.value = "${stringsFor(settings.value.language).tapSyncOffsetSavedToast}: $formatted"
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
        val offlineId = track.offlineTrackId
        viewModelScope.launch {
            if (offlineId != null) {
                val updated = offlineRepo.updateTrackLyrics(offlineId, rawLrc)
                offlinePlayer.onTrackLyricsUpdated(offlineId, updated?.rawLrc ?: rawLrc)
            } else {
                val saved = lyricsRepo.saveCustomLyrics(track, rawLrc)
                if (activeTrack.value?.songKey == track.songKey) {
                    PlaybackStateBus.updateLyricsState(saved)
                }
            }
            _showEditLyricsSheet.value = false
        }
    }

    fun fetchLyricsOnline() {
        val track = activeTrack.value ?: return
        val offlineId = track.offlineTrackId
        viewModelScope.launch {
            PlaybackStateBus.updateLyricsState(
                LyricsState(songKey = track.songKey, lines = emptyList(), rawLrc = "", status = LyricsLoadStatus.LOADING)
            )
            val fetched = lyricsRepo.loadLyricsForTrack(
                track = track,
                autoFetchOnline = true,
                forceRefreshOnline = true,
            )
            if (offlineId != null && fetched.rawLrc.isNotBlank()) {
                val updated = offlineRepo.updateTrackLyrics(offlineId, fetched.rawLrc)
                offlinePlayer.onTrackLyricsUpdated(offlineId, updated?.rawLrc ?: fetched.rawLrc)
            } else if (activeTrack.value?.songKey == track.songKey) {
                PlaybackStateBus.updateLyricsState(fetched)
            }
        }
    }

    fun searchLyricsOnline(query: String) {
        if (query.trim().length < 2) return
        val target = activeTrack.value
        viewModelScope.launch {
            _isSearchingOnline.value = true
            _onlineSearchResults.value = lyricsRepo.searchOnline(query, target)
            _isSearchingOnline.value = false
        }
    }

    suspend fun findLyricsForOfflineDraft(
        title: String,
        artist: String,
        durationMs: Long,
    ): LyricsSearchResult? = lyricsRepo.findLyricsForDraft(title, artist, durationMs)

    fun applySearchResult(result: LyricsSearchResult) {
        val track = activeTrack.value ?: return
        val offlineId = track.offlineTrackId
        viewModelScope.launch {
            val applied = lyricsRepo.applySearchResult(track, result)
            if (offlineId != null) {
                val updated = offlineRepo.updateTrackLyrics(offlineId, applied.rawLrc)
                offlinePlayer.onTrackLyricsUpdated(offlineId, updated?.rawLrc ?: applied.rawLrc)
            } else if (activeTrack.value?.songKey == track.songKey) {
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
                val offlineId = current.offlineTrackId
                if (offlineId != null) {
                    offlineRepo.updateTrackLyrics(offlineId, "")
                    offlinePlayer.onTrackLyricsUpdated(offlineId, "")
                } else {
                    val reloaded = lyricsRepo.loadLyricsForTrack(current, autoFetchOnline = true)
                    if (activeTrack.value?.songKey == songKey) {
                        PlaybackStateBus.updateLyricsState(reloaded)
                    }
                }
            }
        }
    }

    fun resetCurrentTrackLyrics() {
        val track = activeTrack.value ?: return
        val offlineId = track.offlineTrackId
        if (offlineId != null) {
            viewModelScope.launch {
                offlineRepo.updateTrackLyrics(offlineId, "")
                offlinePlayer.onTrackLyricsUpdated(offlineId, "")
            }
        } else {
            deleteCustomLyrics(track.songKey)
        }
    }

    // ---- Offline Songs & Playlists ----

    suspend fun inspectOfflineAudio(uri: Uri): ImportResult<AudioMetadataPreview> =
        OfflineMediaImporter.inspectAudioUri(appContext, uri)

    suspend fun readOfflineLyricsFile(uri: Uri): ImportResult<String> =
        OfflineMediaImporter.readLyricsFile(appContext, uri)

    fun importOfflineTrack(
        audioUri: Uri,
        title: String,
        artist: String,
        rawLrc: String,
        onResult: (ok: Boolean, errorMessage: String?) -> Unit,
    ) {
        val lang = settings.value.language
        val strings = stringsFor(lang)
        viewModelScope.launch {
            _isImportingOffline.value = true
            when (val res = OfflineMediaImporter.importAudioTrack(appContext, audioUri, title, artist, rawLrc)) {
                is ImportResult.Success -> {
                    offlineRepo.addTrack(res.data)
                    _isImportingOffline.value = false
                    _toastMessage.value = strings.offlineAddedToast
                    onResult(true, null)
                }
                is ImportResult.Error -> {
                    _isImportingOffline.value = false
                    val msg = if (lang == AppLanguage.ID) res.messageId else res.messageEn
                    onResult(false, msg)
                }
            }
        }
    }

    fun playOfflineTrack(tracks: List<OfflineTrackEntity>, index: Int, playlistId: String? = null) {
        offlinePlayer.playQueue(tracks, index, playlistId)
    }

    fun playPlaylist(playlistId: String) {
        viewModelScope.launch {
            val tracks = offlineRepo.getTracksForPlaylist(playlistId)
            if (tracks.isNotEmpty()) {
                offlinePlayer.playQueue(tracks, 0, playlistId)
            }
        }
    }

    fun editOfflineTrackLyrics(track: OfflineTrackEntity) {
        if (PlaybackStateBus.offlinePlayback.value.activeTrackId != track.id) {
            offlinePlayer.playQueue(listOf(track), 0, null)
        }
        openEditLyrics()
    }

    fun updateOfflineTrackMeta(trackId: String, title: String, artist: String) {
        viewModelScope.launch {
            val updated = offlineRepo.updateTrackMeta(trackId, title, artist)
            if (updated != null) {
                offlinePlayer.refreshQueueMeta(updated)
            }
        }
    }

    fun deleteOfflineTrack(track: OfflineTrackEntity) {
        val strings = stringsFor(settings.value.language)
        viewModelScope.launch {
            offlinePlayer.onTrackDeleted(track.id)
            offlineRepo.deleteTrack(track)
            _toastMessage.value = strings.offlineDeletedToast
        }
    }

    fun toggleOfflineRepeat() {
        offlinePlayer.cycleRepeatMode()
    }

    fun toggleOfflineShuffle() {
        offlinePlayer.toggleShuffle()
    }

    fun stopOfflinePlayback() {
        offlinePlayer.stopAndExitOffline()
    }

    fun createPlaylist(name: String) {
        val strings = stringsFor(settings.value.language)
        viewModelScope.launch {
            if (offlineRepo.createPlaylist(name) != null) {
                _toastMessage.value = strings.offlinePlaylistCreatedToast
            }
        }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        val strings = stringsFor(settings.value.language)
        viewModelScope.launch {
            offlineRepo.renamePlaylist(playlistId, newName)
            _toastMessage.value = strings.offlinePlaylistUpdatedToast
        }
    }

    fun deletePlaylist(playlistId: String) {
        val strings = stringsFor(settings.value.language)
        viewModelScope.launch {
            offlineRepo.deletePlaylist(playlistId)
            if (_selectedPlaylistId.value == playlistId) {
                _selectedPlaylistId.value = null
            }
            _toastMessage.value = strings.offlineDeletedToast
        }
    }

    fun setTrackInPlaylist(playlistId: String, trackId: String, included: Boolean) {
        viewModelScope.launch {
            offlineRepo.setTrackInPlaylist(playlistId, trackId, included)
        }
    }

    fun addTracksToPlaylist(playlistId: String, trackIds: Collection<String>) {
        val strings = stringsFor(settings.value.language)
        viewModelScope.launch {
            offlineRepo.addTracksToPlaylist(playlistId, trackIds)
            _toastMessage.value = strings.offlinePlaylistUpdatedToast
        }
    }
}
