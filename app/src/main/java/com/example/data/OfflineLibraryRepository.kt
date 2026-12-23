package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID

class OfflineLibraryRepository private constructor(
    private val dao: OfflineLibraryDao,
    private val lyricsDao: LyricsDao,
) {
    val allTracks: Flow<List<OfflineTrackEntity>> = dao.observeAllTracks()
    val playlistSummaries: Flow<List<PlaylistSummary>> = dao.observePlaylistSummaries()
    val allCrossRefs: Flow<List<OfflinePlaylistTrackCrossRef>> = dao.observeAllCrossRefs()

    fun observeTracksForPlaylist(playlistId: String): Flow<List<OfflineTrackEntity>> =
        dao.observeTracksForPlaylist(playlistId)

    suspend fun getAllTracks(): List<OfflineTrackEntity> = withContext(Dispatchers.IO) {
        dao.getAllTracks()
    }

    suspend fun getTracksForPlaylist(playlistId: String): List<OfflineTrackEntity> = withContext(Dispatchers.IO) {
        dao.getTracksForPlaylist(playlistId)
    }

    suspend fun getTrackById(id: String): OfflineTrackEntity? = withContext(Dispatchers.IO) {
        dao.getTrackById(id)
    }

    suspend fun addTrack(track: OfflineTrackEntity) = withContext(Dispatchers.IO) {
        dao.upsertTrack(track)
        if (track.rawLrc.isNotBlank()) {
            lyricsDao.upsert(
                LyricsEntryEntity(
                    songKey = track.songKey,
                    title = track.title,
                    artist = track.artist,
                    rawLrc = track.rawLrc,
                    isCustomEdited = true,
                    isSynced = track.isSyncedLrc,
                ),
            )
        }
    }

    suspend fun updateTrackLyrics(trackId: String, rawLrc: String): OfflineTrackEntity? =
        withContext(Dispatchers.IO) {
            val cleaned = rawLrc.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').trim()
            dao.updateTrackLyrics(trackId, cleaned)
            val updated = dao.getTrackById(trackId) ?: return@withContext null
            if (cleaned.isNotBlank()) {
                lyricsDao.upsert(
                    LyricsEntryEntity(
                        songKey = updated.songKey,
                        title = updated.title,
                        artist = updated.artist,
                        rawLrc = cleaned,
                        isCustomEdited = true,
                        isSynced = updated.isSyncedLrc,
                    ),
                )
            } else {
                lyricsDao.deleteBySongKey(updated.songKey)
            }
            updated
        }

    suspend fun updateTrackMeta(trackId: String, title: String, artist: String): OfflineTrackEntity? =
        withContext(Dispatchers.IO) {
            val cleanTitle = title.trim().ifEmpty { "Lagu Offline" }
            val cleanArtist = artist.trim().ifEmpty { "Offline" }
            val newKey = OfflineMediaImporter.buildSongKey(cleanArtist, cleanTitle)
            dao.updateTrackMeta(trackId, cleanTitle, cleanArtist, newKey)
            dao.getTrackById(trackId)
        }

    suspend fun updateTrackDuration(trackId: String, durationMs: Long) =
        withContext(Dispatchers.IO) {
            dao.updateTrackDuration(trackId, durationMs.coerceAtLeast(1_000L))
        }

    suspend fun deleteTrack(track: OfflineTrackEntity) = withContext(Dispatchers.IO) {
        dao.deleteTrackById(track.id)
        OfflineMediaImporter.deleteTrackFiles(track)
    }

    suspend fun createPlaylist(name: String): OfflinePlaylistEntity? = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isEmpty()) return@withContext null
        val entity = OfflinePlaylistEntity(
            id = UUID.randomUUID().toString(),
            name = clean,
        )
        dao.upsertPlaylist(entity)
        entity
    }

    suspend fun renamePlaylist(playlistId: String, newName: String) = withContext(Dispatchers.IO) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) {
            dao.renamePlaylist(playlistId, clean)
        }
    }

    suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        dao.deletePlaylistById(playlistId)
    }

    suspend fun setTrackInPlaylist(playlistId: String, trackId: String, included: Boolean) =
        withContext(Dispatchers.IO) {
            if (included) {
                val existing = dao.getTrackIdsInPlaylist(playlistId)
                if (trackId !in existing) {
                    val pos = dao.nextPositionInPlaylist(playlistId)
                    dao.insertPlaylistTrack(
                        OfflinePlaylistTrackCrossRef(
                            playlistId = playlistId,
                            trackId = trackId,
                            position = pos,
                        ),
                    )
                }
            } else {
                dao.removeTrackFromPlaylist(playlistId, trackId)
            }
        }

    suspend fun addTracksToPlaylist(playlistId: String, trackIds: Collection<String>) =
        withContext(Dispatchers.IO) {
            val existing = dao.getTrackIdsInPlaylist(playlistId).toMutableSet()
            var nextPos = dao.nextPositionInPlaylist(playlistId)
            for (tid in trackIds) {
                if (existing.add(tid)) {
                    dao.insertPlaylistTrack(
                        OfflinePlaylistTrackCrossRef(
                            playlistId = playlistId,
                            trackId = tid,
                            position = nextPos++,
                        ),
                    )
                }
            }
        }

    companion object {
        @Volatile
        private var INSTANCE: OfflineLibraryRepository? = null

        fun getInstance(context: Context): OfflineLibraryRepository {
            return INSTANCE ?: synchronized(this) {
                val db = LyricsDatabase.getInstance(context)
                INSTANCE ?: OfflineLibraryRepository(db.offlineLibraryDao(), db.lyricsDao()).also {
                    INSTANCE = it
                }
            }
        }
    }
}
