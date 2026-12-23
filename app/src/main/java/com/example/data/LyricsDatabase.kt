package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "lyrics_entries")
data class LyricsEntryEntity(
    @PrimaryKey val songKey: String,
    val title: String,
    val artist: String,
    val rawLrc: String,
    val isCustomEdited: Boolean,
    val isSynced: Boolean,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Dao
interface LyricsDao {
    @Query("SELECT * FROM lyrics_entries WHERE songKey = :songKey LIMIT 1")
    suspend fun getBySongKey(songKey: String): LyricsEntryEntity?

    @Query("SELECT * FROM lyrics_entries WHERE isCustomEdited = 1 ORDER BY updatedAtMs DESC")
    fun observeCustomLyrics(): Flow<List<LyricsEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: LyricsEntryEntity)

    @Query("DELETE FROM lyrics_entries WHERE songKey = :songKey")
    suspend fun deleteBySongKey(songKey: String)
}

@Database(
    entities = [
        LyricsEntryEntity::class,
        OfflineTrackEntity::class,
        OfflinePlaylistEntity::class,
        OfflinePlaylistTrackCrossRef::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class LyricsDatabase : RoomDatabase() {
    abstract fun lyricsDao(): LyricsDao
    abstract fun offlineLibraryDao(): OfflineLibraryDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `offline_tracks` (
                        `id` TEXT NOT NULL,
                        `songKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `audioPath` TEXT NOT NULL,
                        `artPath` TEXT,
                        `durationMs` INTEGER NOT NULL,
                        `rawLrc` TEXT NOT NULL,
                        `addedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `offline_playlists` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `offline_playlist_tracks` (
                        `playlistId` TEXT NOT NULL,
                        `trackId` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        PRIMARY KEY(`playlistId`, `trackId`),
                        FOREIGN KEY(`playlistId`) REFERENCES `offline_playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`trackId`) REFERENCES `offline_tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_offline_playlist_tracks_trackId` ON `offline_playlist_tracks` (`trackId`)",
                )
            }
        }

        @Volatile
        private var INSTANCE: LyricsDatabase? = null

        fun getInstance(context: Context): LyricsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LyricsDatabase::class.java,
                    "lyricly_database.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
