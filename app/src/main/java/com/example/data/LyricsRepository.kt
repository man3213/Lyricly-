package com.example.data

import android.content.Context
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class LyricsRepository private constructor(
    private val dao: LyricsDao,
    private val multiClient: MultiSourceLyricsClient,
) {
    private val memoryCache = LruCache<String, LyricsState>(24)
    val customLyrics: Flow<List<LyricsEntryEntity>> = dao.observeCustomLyrics()

    fun trimMemory() {
        memoryCache.trimToSize(6)
    }

    suspend fun loadLyricsForTrack(
        track: MediaTrackInfo,
        autoFetchOnline: Boolean,
        forceRefreshOnline: Boolean = false,
    ): LyricsState = withContext(Dispatchers.IO) {
        // 0. Instant 0ms in-memory hit for previously loaded songs (skip if plain lyrics need real duration)
        if (!forceRefreshOnline) {
            memoryCache.get(track.songKey)?.let { cachedMem ->
                val needsDurationReparse = cachedMem.status == LyricsLoadStatus.PLAIN_ONLINE &&
                    track.durationMs > 5_000L &&
                    cachedMem.lines.lastOrNull()?.startMs ?: 0L < 5_000L
                if (cachedMem.lines.isNotEmpty() && !needsDurationReparse) {
                    return@withContext cachedMem
                }
            }
        }

        // 1. Custom user edits always take priority unless user explicitly requests online refresh
        val cached = dao.getBySongKey(track.songKey)
        if (!forceRefreshOnline && cached != null) {
            val status = when {
                cached.isCustomEdited -> LyricsLoadStatus.CUSTOM_SAVED
                cached.isSynced -> LyricsLoadStatus.SYNCED_ONLINE
                else -> LyricsLoadStatus.PLAIN_ONLINE
            }
            val loaded = LyricsState(
                songKey = track.songKey,
                lines = LrcParser.parse(cached.rawLrc, track.durationMs),
                rawLrc = cached.rawLrc,
                status = status,
                provider = if (cached.isCustomEdited) "Custom" else "Cache",
            )
            if (loaded.lines.isNotEmpty() && (cached.isSynced || track.durationMs > 5_000L)) {
                memoryCache.put(track.songKey, loaded)
            }
            return@withContext loaded
        }

        if (!autoFetchOnline && !forceRefreshOnline) {
            return@withContext LyricsState(songKey = track.songKey, status = LyricsLoadStatus.IDLE)
        }

        // 2. Multi-source online cascade: LRCLIB -> NetEase (Indonesian/Asian/Global) -> Lyrics.ovh
        val result = multiClient.findBestLyrics(track)
        if (result != null) {
            dao.upsert(
                LyricsEntryEntity(
                    songKey = track.songKey,
                    title = track.title,
                    artist = track.artist,
                    rawLrc = result.rawLrc,
                    isCustomEdited = false,
                    isSynced = result.isSynced,
                )
            )
            val loaded = LyricsState(
                songKey = track.songKey,
                lines = LrcParser.parse(result.rawLrc, track.durationMs),
                rawLrc = result.rawLrc,
                status = if (result.isSynced) LyricsLoadStatus.SYNCED_ONLINE else LyricsLoadStatus.PLAIN_ONLINE,
                provider = result.provider,
            )
            if (loaded.lines.isNotEmpty()) memoryCache.put(track.songKey, loaded)
            loaded
        } else {
            LyricsState(
                songKey = track.songKey,
                lines = emptyList(),
                rawLrc = "",
                status = LyricsLoadStatus.NOT_FOUND,
                provider = "",
            )
        }
    }

    suspend fun searchOnline(
        query: String,
        targetTrack: MediaTrackInfo? = null,
    ): List<LyricsSearchResult> = withContext(Dispatchers.IO) {
        multiClient.searchInteractive(query, targetTrack)
    }

    suspend fun findLyricsForDraft(
        title: String,
        artist: String,
        durationMs: Long,
    ): LyricsSearchResult? = withContext(Dispatchers.IO) {
        val draftTrack = MediaTrackInfo(
            title = title,
            artist = artist,
            durationMs = durationMs,
            source = MusicSource.OFFLINE,
        )
        multiClient.findBestLyrics(draftTrack)
    }

    suspend fun applySearchResult(track: MediaTrackInfo, result: LyricsSearchResult): LyricsState =
        withContext(Dispatchers.IO) {
            dao.upsert(
                LyricsEntryEntity(
                    songKey = track.songKey,
                    title = track.title,
                    artist = track.artist,
                    rawLrc = result.rawLrc,
                    isCustomEdited = true,
                    isSynced = result.isSynced,
                )
            )
            val applied = LyricsState(
                songKey = track.songKey,
                lines = LrcParser.parse(result.rawLrc, track.durationMs),
                rawLrc = result.rawLrc,
                status = LyricsLoadStatus.CUSTOM_SAVED,
                provider = result.provider,
            )
            memoryCache.put(track.songKey, applied)
            applied
        }

    suspend fun saveCustomLyrics(track: MediaTrackInfo, rawLrc: String): LyricsState =
        withContext(Dispatchers.IO) {
            val trimmed = rawLrc.trim()
            val isSynced = trimmed.contains(Regex("""\[\d{1,2}:\d{2}"""))
            dao.upsert(
                LyricsEntryEntity(
                    songKey = track.songKey,
                    title = track.title,
                    artist = track.artist,
                    rawLrc = trimmed,
                    isCustomEdited = true,
                    isSynced = isSynced,
                )
            )
            val saved = LyricsState(
                songKey = track.songKey,
                lines = LrcParser.parse(trimmed, track.durationMs),
                rawLrc = trimmed,
                status = LyricsLoadStatus.CUSTOM_SAVED,
                provider = "Custom",
            )
            memoryCache.put(track.songKey, saved)
            saved
        }

    suspend fun deleteCustomLyrics(songKey: String) = withContext(Dispatchers.IO) {
        memoryCache.remove(songKey)
        dao.deleteBySongKey(songKey)
    }

    companion object {
        @Volatile
        private var INSTANCE: LyricsRepository? = null

        fun getInstance(context: Context): LyricsRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: LyricsRepository(
                    dao = LyricsDatabase.getInstance(context).lyricsDao(),
                    multiClient = MultiSourceLyricsClient(LrcLibApi.create()),
                ).also { INSTANCE = it }
            }
        }
    }
}
