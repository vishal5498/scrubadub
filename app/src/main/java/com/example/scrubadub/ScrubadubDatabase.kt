package com.example.scrubadub

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * One row per photo the user has swiped. The row order (by [decidedAt]) is the undo order.
 * Photo details are copied in so the queues can be rebuilt without querying MediaStore.
 */
@Entity(tableName = "decisions")
data class DecisionEntity(
    @PrimaryKey val mediaId: Long,
    val decision: Decision,
    val decidedAt: Long,
    val displayName: String,
    val dateTaken: Long,
    val size: Long,
) {
    fun toMediaItem(): MediaItem = MediaItem(
        id = mediaId,
        contentUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, mediaId),
        dateTaken = dateTaken,
        size = size,
        displayName = displayName,
    )

    companion object {
        fun from(mediaItem: MediaItem, decision: Decision, decidedAt: Long): DecisionEntity = DecisionEntity(
            mediaId = mediaItem.id,
            decision = decision,
            decidedAt = decidedAt,
            displayName = mediaItem.displayName,
            dateTaken = mediaItem.dateTaken,
            size = mediaItem.size,
        )
    }
}

@Dao
interface DecisionDao {

    /** All decisions, oldest first. */
    @Query("SELECT * FROM decisions ORDER BY decidedAt ASC, rowid ASC")
    fun observeAll(): Flow<List<DecisionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DecisionEntity)

    @Query("SELECT * FROM decisions ORDER BY decidedAt DESC, rowid DESC LIMIT 1")
    suspend fun latest(): DecisionEntity?

    @Query("DELETE FROM decisions WHERE mediaId = :mediaId")
    suspend fun delete(mediaId: Long)

    /** Removes and returns the most recent decision (undo). Atomic, so rapid undo taps can't pop the same row twice. */
    @Transaction
    suspend fun popLatest(): DecisionEntity? {
        val latest = latest() ?: return null
        delete(latest.mediaId)
        return latest
    }
}

@Database(entities = [DecisionEntity::class], version = 1, exportSchema = false)
abstract class ScrubadubDatabase : RoomDatabase() {

    abstract fun decisionDao(): DecisionDao

    companion object {
        @Volatile
        private var instance: ScrubadubDatabase? = null

        fun get(context: Context): ScrubadubDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ScrubadubDatabase::class.java,
                    "scrubadub.db",
                ).build().also { instance = it }
            }
    }
}
