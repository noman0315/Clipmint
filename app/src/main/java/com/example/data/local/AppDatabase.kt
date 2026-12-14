package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "clip_runs")
data class ClipRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val sourceUri: String,
    val sourceIsUrl: Boolean,
    val status: String, // queued, fetching, transcribing, ranking, rendering, done, paused, stopped, failed
    val progressPercent: Int = 0,
    val stageMessage: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val profileId: Long = 1L
)

@Entity(tableName = "clips")
data class ClipEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val runId: Long,
    val rank: Int,
    val title: String,
    val filePath: String,
    val startSeconds: Double,
    val endSeconds: Double,
    val finalScore: Int,
    val hookScore: Int,
    val momentScore: Int,
    val lookScore: Int,
    val energyScore: Int,
    val paceScore: Int,
    val chatScore: Int? = null,
    val reason: String,
    val layout: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "channel_profiles")
data class ChannelProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val defaultLogoUri: String? = null,
    val logoCorner: String = "top_right",
    val defaultCaptionPreset: String = "bold",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_prompts")
data class SavedPromptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val promptText: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Dao
interface ClipRunDao {
    @Query("SELECT * FROM clip_runs ORDER BY createdAtMillis DESC")
    fun observeAllRuns(): Flow<List<ClipRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRun(run: ClipRunEntity): Long

    @Delete
    suspend fun deleteRun(run: ClipRunEntity)
}

@Dao
interface ClipDao {
    @Query("SELECT * FROM clips ORDER BY finalScore DESC, rank ASC")
    fun observeAllClips(): Flow<List<ClipEntity>>

    @Query("SELECT * FROM clips WHERE runId = :runId ORDER BY rank ASC")
    fun observeClipsForRun(runId: Long): Flow<List<ClipEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertClip(clip: ClipEntity): Long

    @Delete
    suspend fun deleteClip(clip: ClipEntity)
}

@Dao
interface ChannelProfileDao {
    @Query("SELECT * FROM channel_profiles ORDER BY id ASC")
    fun observeProfiles(): Flow<List<ChannelProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: ChannelProfileEntity): Long

    @Delete
    suspend fun deleteProfile(profile: ChannelProfileEntity)
}

@Dao
interface SavedPromptDao {
    @Query("SELECT * FROM saved_prompts ORDER BY createdAtMillis DESC")
    fun observePrompts(): Flow<List<SavedPromptEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrompt(prompt: SavedPromptEntity): Long

    @Delete
    suspend fun deletePrompt(prompt: SavedPromptEntity)
}

@Database(
    entities = [
        ClipRunEntity::class,
        ClipEntity::class,
        ChannelProfileEntity::class,
        SavedPromptEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun clipRunDao(): ClipRunDao
    abstract fun clipDao(): ClipDao
    abstract fun channelProfileDao(): ChannelProfileDao
    abstract fun savedPromptDao(): SavedPromptDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "clipmint.db"
                ).build().also { INSTANCE = it }
            }
    }
}
