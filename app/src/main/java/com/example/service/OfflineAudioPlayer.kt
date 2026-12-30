package com.example.service

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.SystemClock
import com.example.data.LrcParser
import com.example.data.LyricsLoadStatus
import com.example.data.LyricsState
import com.example.data.MediaTrackInfo
import com.example.data.MusicSource
import com.example.data.OfflineLibraryRepository
import com.example.data.OfflineMediaImporter
import com.example.data.OfflinePlaybackInfo
import com.example.data.OfflineRepeatMode
import com.example.data.OfflineTrackEntity
import com.example.data.PlaybackStateBus
import com.example.data.SettingsRepository
import com.example.data.TransportController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

/**
 * Zero-delay local audio playback engine for Lyricly Offline mode.
 * Feeds the EXACT same [PlaybackStateBus] (liveTrack, lyricsState, TransportController)
 * used by Spotify and YouTube Music so animations, 3D tilt, floating overlay, preview,
 * and edge shortcuts behave identically with zero extra latency.
 */
class OfflineAudioPlayer private constructor(context: Context) : TransportController {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val settingsRepo = SettingsRepository.getInstance(appContext)
    private val libraryRepo = OfflineLibraryRepository.getInstance(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var mediaPlayer: MediaPlayer? = null
    private var focusRequest: AudioFocusRequest? = null
    private var driftSyncJob: Job? = null

    private var queue: List<OfflineTrackEntity> = emptyList()
    private var currentIndex: Int = -1
    private var activePlaylistId: String? = null
    private var currentArtBitmap: Bitmap? = null
    private var currentArtTrackId: String? = null
    private var repeatMode: OfflineRepeatMode = OfflineRepeatMode.ALL
    private var shuffleEnabled: Boolean = false
    private var resumeAfterTransientLoss = false

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                mediaPlayer?.setVolume(1f, 1f)
                if (resumeAfterTransientLoss) {
                    resumeAfterTransientLoss = false
                    resumeInternal()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                mediaPlayer?.setVolume(0.28f, 0.28f)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val playing = runCatching { mediaPlayer?.isPlaying == true }.getOrDefault(false)
                if (playing) {
                    resumeAfterTransientLoss = true
                    pauseInternal()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeAfterTransientLoss = false
                pauseInternal()
            }
        }
    }

    init {
        PlaybackStateBus.registerOfflineController(this)
    }

    fun playQueue(
        tracks: List<OfflineTrackEntity>,
        startIndex: Int,
        playlistId: String? = null,
    ) {
        if (tracks.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, tracks.lastIndex)
        val target = tracks[safeIdx]

        // If user taps the already loaded track, simply toggle play/pause cleanly
        if (PlaybackStateBus.offlinePlayback.value.activeTrackId == target.id && mediaPlayer != null) {
            activePlaylistId = playlistId
            queue = tracks
            currentIndex = safeIdx
            togglePlayPause()
            return
        }

        queue = tracks
        currentIndex = safeIdx
        activePlaylistId = playlistId
        startTrackAt(safeIdx)
    }

    fun cycleRepeatMode() {
        repeatMode = when (repeatMode) {
            OfflineRepeatMode.OFF -> OfflineRepeatMode.ALL
            OfflineRepeatMode.ALL -> OfflineRepeatMode.ONE
            OfflineRepeatMode.ONE -> OfflineRepeatMode.OFF
        }
        emitOfflineInfo()
    }

    fun toggleShuffle() {
        shuffleEnabled = !shuffleEnabled
        emitOfflineInfo()
    }

    fun stopAndExitOffline() {
        driftSyncJob?.cancel()
        driftSyncJob = null
        releasePlayer()
        abandonAudioFocus()
        clearArtReference()
        queue = emptyList()
        currentIndex = -1
        activePlaylistId = null
        resumeAfterTransientLoss = false
        PlaybackStateBus.clearOfflineState()
        PlaybackStateBus.updateLiveTrack(null)
        PlaybackStateBus.updateLyricsState(LyricsState())
        // Re-check online media players cleanly
        PlaybackStateBus.requestSessionRefresh()
    }

    fun onTrackLyricsUpdated(trackId: String, rawLrc: String) {
        // Update in-memory queue item so repeat/next keeps fresh lyrics
        queue = queue.map { if (it.id == trackId) it.copy(rawLrc = rawLrc) else it }
        val active = currentTrackOrNull() ?: return
        if (active.id != trackId) return
        val parsed = buildLyricsState(active.songKey, rawLrc, active.durationMs)
        PlaybackStateBus.updateLyricsState(parsed)
    }

    fun onTrackDeleted(trackId: String) {
        val wasActive = currentTrackOrNull()?.id == trackId
        val nextQueue = queue.filterNot { it.id == trackId }
        if (!wasActive) {
            queue = nextQueue
            currentIndex = nextQueue.indexOfFirst { it.id == PlaybackStateBus.offlinePlayback.value.activeTrackId }
            return
        }
        if (nextQueue.isEmpty()) {
            stopAndExitOffline()
        } else {
            val nextIdx = currentIndex.coerceIn(0, nextQueue.lastIndex)
            queue = nextQueue
            currentIndex = nextIdx
            startTrackAt(nextIdx)
        }
    }

    fun refreshQueueMeta(updated: OfflineTrackEntity) {
        queue = queue.map { if (it.id == updated.id) updated else it }
        if (currentTrackOrNull()?.id == updated.id) {
            val mp = mediaPlayer
            val pos = runCatching { mp?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
            val playing = runCatching { mp?.isPlaying == true }.getOrDefault(false)
            pushTrackState(updated, pos, playing)
            PlaybackStateBus.updateLyricsState(buildLyricsState(updated.songKey, updated.rawLrc, updated.durationMs))
        }
    }

    override fun togglePlayPause() {
        val mp = mediaPlayer
        if (mp == null) {
            val idx = currentIndex.takeIf { it in queue.indices } ?: 0
            if (queue.isNotEmpty()) startTrackAt(idx)
            return
        }
        val isPlaying = runCatching { mp.isPlaying }.getOrDefault(false)
        if (isPlaying) {
            resumeAfterTransientLoss = false
            pauseInternal()
        } else {
            resumeInternal()
        }
    }

    override fun skipNext() {
        if (queue.isEmpty()) return
        val nextIdx = pickNextIndex(fromCompletion = false)
        if (nextIdx in queue.indices) {
            currentIndex = nextIdx
            startTrackAt(nextIdx)
        }
    }

    override fun skipPrevious() {
        if (queue.isEmpty()) return
        val pos = runCatching { mediaPlayer?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
        if (pos > 3_000L && mediaPlayer != null) {
            seekTo(0L)
            return
        }
        val prevIdx = if (currentIndex > 0) currentIndex - 1 else queue.lastIndex
        currentIndex = prevIdx
        startTrackAt(prevIdx)
    }

    override fun seekTo(positionMs: Long) {
        val mp = mediaPlayer ?: return
        val track = currentTrackOrNull() ?: return
        val clamped = positionMs.coerceIn(0L, track.durationMs.coerceAtLeast(1_000L))
        runCatching { mp.seekTo(clamped.toInt()) }
        val playing = runCatching { mp.isPlaying }.getOrDefault(false)
        pushTrackState(track, clamped, playing)
    }

    private fun startTrackAt(index: Int) {
        val track = queue.getOrNull(index) ?: return
        val file = File(track.audioPath)
        if (!file.exists()) {
            // Skip missing files gracefully
            if (queue.size > 1) {
                queue = queue.filterIndexed { i, _ -> i != index }
                if (queue.isNotEmpty()) startTrackAt(index.coerceIn(0, queue.lastIndex))
            } else {
                stopAndExitOffline()
            }
            return
        }

        // Pause Spotify / YT Music cleanly before starting local audio
        PlaybackStateBus.pauseOnlineIfPlaying()
        releasePlayer()
        driftSyncJob?.cancel()

        // Ensure lyrics are parsed & ready BEFORE audio sample 0 plays -> zero lyric delay!
        val lyrics = buildLyricsState(track.songKey, track.rawLrc, track.durationMs)
        loadArtForTrack(track)

        val mp = MediaPlayer()
        val ok = runCatching {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            mp.setDataSource(file.absolutePath)
            mp.prepare() // Local private file: synchronous prepare is ~2–8ms for true instant playback!
            mp.setOnCompletionListener { handleTrackCompleted() }
            true
        }.getOrDefault(false)

        if (!ok) {
            runCatching { mp.release() }
            return
        }

        val realDurMs = runCatching { mp.duration.toLong() }.getOrDefault(track.durationMs).coerceAtLeast(1_000L)
        val syncedTrack = if (realDurMs != track.durationMs) track.copy(durationMs = realDurMs) else track
        if (syncedTrack.durationMs != track.durationMs) {
            queue = queue.mapIndexed { i, item -> if (i == index) syncedTrack else item }
            scope.launch(Dispatchers.IO) {
                libraryRepo.updateTrackDuration(syncedTrack.id, realDurMs)
            }
        }
        val finalLyrics = if (realDurMs != track.durationMs) {
            buildLyricsState(syncedTrack.songKey, syncedTrack.rawLrc, realDurMs)
        } else {
            lyrics
        }

        requestAudioFocus()
        mediaPlayer = mp
        mp.start()
        val initialPos = runCatching { mp.currentPosition.toLong() }.getOrDefault(0L).coerceAtLeast(0L)

        PlaybackStateBus.updateLyricsState(finalLyrics)
        pushTrackState(syncedTrack, positionMs = initialPos, isPlaying = true)
        autoOpenOverlayIfEnabled()
        startDriftSyncLoop()
    }

    private fun pauseInternal() {
        val mp = mediaPlayer ?: return
        val track = currentTrackOrNull() ?: return
        val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(0L)
        runCatching { if (mp.isPlaying) mp.pause() }
        driftSyncJob?.cancel()
        driftSyncJob = null
        pushTrackState(track, pos, isPlaying = false)
    }

    private fun resumeInternal() {
        val mp = mediaPlayer ?: return
        val track = currentTrackOrNull() ?: return
        PlaybackStateBus.pauseOnlineIfPlaying()
        requestAudioFocus()
        val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(0L)
        runCatching { mp.start() }
        pushTrackState(track, pos, isPlaying = true)
        autoOpenOverlayIfEnabled()
        startDriftSyncLoop()
    }

    private fun handleTrackCompleted() {
        val track = currentTrackOrNull() ?: return
        if (repeatMode == OfflineRepeatMode.ONE) {
            val mp = mediaPlayer
            if (mp != null) {
                runCatching {
                    mp.seekTo(0)
                    mp.start()
                }
                pushTrackState(track, 0L, isPlaying = true)
                return
            }
        }
        val nextIdx = pickNextIndex(fromCompletion = true)
        if (nextIdx in queue.indices) {
            currentIndex = nextIdx
            startTrackAt(nextIdx)
        } else {
            pushTrackState(track, track.durationMs, isPlaying = false)
            driftSyncJob?.cancel()
            driftSyncJob = null
        }
    }

    private fun pickNextIndex(fromCompletion: Boolean): Int {
        if (queue.isEmpty()) return -1
        if (queue.size == 1) {
            return if (!fromCompletion || repeatMode != OfflineRepeatMode.OFF) 0 else -1
        }
        if (shuffleEnabled) {
            var candidate = Random.nextInt(queue.size)
            if (candidate == currentIndex) candidate = (candidate + 1) % queue.size
            return candidate
        }
        return if (currentIndex + 1 < queue.size) {
            currentIndex + 1
        } else if (!fromCompletion || repeatMode == OfflineRepeatMode.ALL) {
            0
        } else {
            -1
        }
    }

    private fun startDriftSyncLoop() {
        driftSyncJob?.cancel()
        driftSyncJob = scope.launch {
            var tick = 0
            while (isActive) {
                // Fast initial locks absorb MediaPlayer audio pipeline warmup latency right after Play/Seek
                delay(if (tick < 2) 65L else 120L)
                tick++
                val mp = mediaPlayer ?: break
                val track = currentTrackOrNull() ?: break
                val playing = runCatching { mp.isPlaying }.getOrDefault(false)
                if (!playing) break
                val actualPos = runCatching { mp.currentPosition.toLong() }.getOrDefault(0L)
                val live = PlaybackStateBus.liveTrack.value
                if (live != null && live.offlineTrackId == track.id) {
                    val interpolated = PlaybackStateBus.interpolatedPositionMs(live)
                    // Tight 20ms threshold keeps offline lyrics locked right onto audio samples
                    if (abs(actualPos - interpolated) > 20L) {
                        pushTrackState(track, actualPos, isPlaying = true)
                    }
                }
            }
        }
    }

    private fun pushTrackState(track: OfflineTrackEntity, positionMs: Long, isPlaying: Boolean) {
        val nowElapsed = SystemClock.elapsedRealtime()
        PlaybackStateBus.updateOfflinePlayback(
            OfflinePlaybackInfo(
                activeTrackId = track.id,
                activePlaylistId = activePlaylistId,
                isPlaying = isPlaying,
                repeatMode = repeatMode,
                shuffleEnabled = shuffleEnabled,
            ),
        )
        PlaybackStateBus.updateLiveTrack(
            MediaTrackInfo(
                title = track.title,
                artist = track.artist,
                album = "",
                durationMs = track.durationMs.coerceAtLeast(1_000L),
                positionMs = positionMs.coerceIn(0L, track.durationMs.coerceAtLeast(1_000L)),
                isPlaying = isPlaying,
                playbackSpeed = 1f,
                positionUpdateElapsedMs = nowElapsed,
                source = MusicSource.OFFLINE,
                packageName = appContext.packageName,
                albumArt = currentArtBitmap,
                offlineTrackId = track.id,
            ),
        )
    }

    private fun buildLyricsState(songKey: String, rawLrc: String, durationMs: Long): LyricsState {
        if (rawLrc.isBlank()) {
            return LyricsState(
                songKey = songKey,
                lines = emptyList(),
                rawLrc = "",
                status = LyricsLoadStatus.NOT_FOUND,
                provider = "Offline",
            )
        }
        val lines = LrcParser.parse(rawLrc, durationMs)
        val isSynced = rawLrc.contains(Regex("\\[\\d{1,2}:\\d{2}"))
        return LyricsState(
            songKey = songKey,
            lines = lines,
            rawLrc = rawLrc,
            status = LyricsLoadStatus.CUSTOM_SAVED,
            provider = if (isSynced) "Offline LRC" else "Offline",
        )
    }

    private fun autoOpenOverlayIfEnabled() {
        val settings = settingsRepo.settings.value
        if (settings.autoConnectOverlay && !settings.lyricsWindowEnabled) {
            settingsRepo.update { it.copy(lyricsWindowEnabled = true, clickThrough = true) }
        }
        LyricsOverlayService.sync(appContext, settingsRepo.settings.value)
    }

    private fun loadArtForTrack(track: OfflineTrackEntity) {
        if (currentArtTrackId == track.id) return
        currentArtTrackId = track.id
        currentArtBitmap = OfflineMediaImporter.loadArtBitmap(track.artPath)
    }

    private fun clearArtReference() {
        // Drop reference without calling recycle() so active Compose/Canvas frames never crash
        // on a recycled bitmap (each thumbnail is <= 256x256 RGB_565, ~128 KB max).
        currentArtBitmap = null
        currentArtTrackId = null
    }

    private fun currentTrackOrNull(): OfflineTrackEntity? =
        queue.getOrNull(currentIndex)

    private fun emitOfflineInfo() {
        val cur = PlaybackStateBus.offlinePlayback.value
        PlaybackStateBus.updateOfflinePlayback(
            cur.copy(
                repeatMode = repeatMode,
                shuffleEnabled = shuffleEnabled,
            ),
        )
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
                .also { focusRequest = it }
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            )
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        } else {
            @Suppress("DEPRECATION")
            runCatching { audioManager.abandonAudioFocus(audioFocusChangeListener) }
        }
    }

    private fun releasePlayer() {
        mediaPlayer?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        }
        mediaPlayer = null
    }

    companion object {
        @Volatile
        private var INSTANCE: OfflineAudioPlayer? = null

        fun getInstance(context: Context): OfflineAudioPlayer {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: OfflineAudioPlayer(context).also { INSTANCE = it }
            }
        }
    }
}
