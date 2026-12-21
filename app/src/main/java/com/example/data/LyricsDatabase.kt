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

@Database(entities = [LyricsEntryEntity::class], version = 1, exportSchema = false)
abstract class LyricsDatabase : RoomDatabase() {
    abstract fun lyricsDao(): LyricsDao

    companion object {
        @Volatile
        private var INSTANCE: LyricsDatabase? = null

        fun getInstance(context: Context): LyricsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LyricsDatabase::class.java,
                    "lyricly_database.db",
                ).build().also { INSTANCE = it }
            }
        }
    }
}
