package com.example.data

import androidx.compose.runtime.Immutable
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Immutable
@Entity(tableName = "offline_tracks")
data class OfflineTrackEntity(
    @PrimaryKey val id: String,
    val songKey: String,
    val title: String,
    val artist: String,
    val audioPath: String,
    val artPath: String? = null,
    val durationMs: Long = 0L,
    val rawLrc: String = "",
    val addedAtMs: Long = System.currentTimeMillis(),
) {
    val isSyncedLrc: Boolean
        get() = rawLrc.contains(Regex("\\[\\d{1,2}:\\d{2}"))
}

@Immutable
@Entity(tableName = "offline_playlists")
data class OfflinePlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "offline_playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = OfflinePlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = OfflineTrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("trackId")],
)
data class OfflinePlaylistTrackCrossRef(
    val playlistId: String,
    val trackId: String,
    val position: Int = 0,
)

@Immutable
data class PlaylistSummary(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val trackCount: Int,
)

@Dao
interface OfflineLibraryDao {
    @Query("SELECT * FROM offline_tracks ORDER BY addedAtMs DESC")
    fun observeAllTracks(): Flow<List<OfflineTrackEntity>>

    @Query("SELECT * FROM offline_tracks ORDER BY addedAtMs DESC")
    suspend fun getAllTracks(): List<OfflineTrackEntity>

    @Query("SELECT * FROM offline_tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: String): OfflineTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: OfflineTrackEntity)

    @Query("UPDATE offline_tracks SET rawLrc = :rawLrc WHERE id = :id")
    suspend fun updateTrackLyrics(id: String, rawLrc: String)

    @Query("UPDATE offline_tracks SET title = :title, artist = :artist, songKey = :songKey WHERE id = :id")
    suspend fun updateTrackMeta(id: String, title: String, artist: String, songKey: String)

    @Query("UPDATE offline_tracks SET durationMs = :durationMs WHERE id = :id")
    suspend fun updateTrackDuration(id: String, durationMs: Long)

    @Query("DELETE FROM offline_tracks WHERE id = :id")
    suspend fun deleteTrackById(id: String)

    @Query(
        """
        SELECT p.id, p.name, p.createdAtMs, COUNT(pt.trackId) AS trackCount
        FROM offline_playlists p
        LEFT JOIN offline_playlist_tracks pt ON p.id = pt.playlistId
        GROUP BY p.id
        ORDER BY p.createdAtMs DESC
        """
    )
    fun observePlaylistSummaries(): Flow<List<PlaylistSummary>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: OfflinePlaylistEntity)

    @Query("UPDATE offline_playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: String, name: String)

    @Query("DELETE FROM offline_playlists WHERE id = :id")
    suspend fun deletePlaylistById(id: String)

    @Query(
        """
        SELECT t.* FROM offline_tracks t
        INNER JOIN offline_playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC, t.addedAtMs ASC
        """
    )
    fun observeTracksForPlaylist(playlistId: String): Flow<List<OfflineTrackEntity>>

    @Query(
        """
        SELECT t.* FROM offline_tracks t
        INNER JOIN offline_playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC, t.addedAtMs ASC
        """
    )
    suspend fun getTracksForPlaylist(playlistId: String): List<OfflineTrackEntity>

    @Query("SELECT trackId FROM offline_playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getTrackIdsInPlaylist(playlistId: String): List<String>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM offline_playlist_tracks WHERE playlistId = :playlistId")
    suspend fun nextPositionInPlaylist(playlistId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrack(crossRef: OfflinePlaylistTrackCrossRef)

    @Query("DELETE FROM offline_playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String)

    @Query("SELECT * FROM offline_playlist_tracks")
    fun observeAllCrossRefs(): Flow<List<OfflinePlaylistTrackCrossRef>>
}
