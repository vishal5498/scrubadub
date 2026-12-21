package com.example.scrubadub

import android.content.Context
import androidx.room.ColumnInfo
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
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import kotlinx.coroutines.flow.Flow

/**
 * One row per photo the user has swiped. The row order (by [decidedAt]) is the undo order.
 * Photo details are copied in so the queues can be rebuilt without querying MediaStore.
 *
 * [appliedAt] is set once the decision has been carried out in MediaStore:
 * - DELETE: the photo is in the system trash (MediaStore IS_TRASHED = 1).
 * - FAVORITE: Android's favorite flag is set (MediaStore IS_FAVORITE = 1).
 * Applied rows are no longer undoable; they are managed from the Delete / Favorites screens.
 */
@Entity(tableName = "decisions")
data class DecisionEntity(
    @PrimaryKey val mediaId: Long,
    val decision: Decision,
    val decidedAt: Long,
    val displayName: String,
    val dateTaken: Long,
    val size: Long,
    val appliedAt: Long? = null,
    /** Videos live in a different MediaStore collection, so trash / favorite requests need to know. */
    @ColumnInfo(defaultValue = "0") val isVideo: Boolean = false,
) {
    fun toMediaItem(): MediaItem = MediaItem(
        id = mediaId,
        contentUri = MediaItem.uriFor(mediaId, isVideo),
        dateTaken = dateTaken,
        size = size,
        displayName = displayName,
        isVideo = isVideo,
    )

    companion object {
        fun from(mediaItem: MediaItem, decision: Decision, decidedAt: Long): DecisionEntity = DecisionEntity(
            mediaId = mediaItem.id,
            decision = decision,
            decidedAt = decidedAt,
            displayName = mediaItem.displayName,
            dateTaken = mediaItem.dateTaken,
            size = mediaItem.size,
            isVideo = mediaItem.isVideo,
        )
    }
}

@Dao
interface DecisionDao {

    /** All decisions, oldest first. */
    @Query("SELECT * FROM decisions ORDER BY decidedAt ASC, rowid ASC")
    fun observeAll(): Flow<List<DecisionEntity>>

    @Query("SELECT * FROM decisions WHERE decision IN (:decisions)")
    suspend fun getByDecisions(decisions: List<Decision>): List<DecisionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DecisionEntity)

    @Query("SELECT * FROM decisions WHERE appliedAt IS NULL ORDER BY decidedAt DESC, rowid DESC LIMIT 1")
    suspend fun latestUnapplied(): DecisionEntity?

    @Query("DELETE FROM decisions WHERE mediaId = :mediaId")
    suspend fun delete(mediaId: Long)

    @Query("DELETE FROM decisions WHERE mediaId IN (:mediaIds)")
    suspend fun deleteAll(mediaIds: List<Long>)

    @Query("UPDATE decisions SET appliedAt = :appliedAt WHERE mediaId IN (:mediaIds)")
    suspend fun setApplied(mediaIds: List<Long>, appliedAt: Long?)

    @Query("UPDATE decisions SET decision = :decision, appliedAt = NULL WHERE mediaId IN (:mediaIds)")
    suspend fun setDecision(mediaIds: List<Long>, decision: Decision)

    /** Changes one decision only if it hasn't been carried out in MediaStore (waiting-room undo). */
    @Query("UPDATE decisions SET decision = :decision WHERE mediaId = :mediaId AND appliedAt IS NULL")
    suspend fun setDecisionIfUnapplied(mediaId: Long, decision: Decision)

    /**
     * Removes and returns the most recent decision that hasn't been carried out in MediaStore yet
     * (undo). Atomic, so rapid undo taps can't pop the same row twice.
     */
    @Transaction
    suspend fun popLatestUnapplied(): DecisionEntity? {
        val latest = latestUnapplied() ?: return null
        delete(latest.mediaId)
        return latest
    }
}

/**
 * Small app settings as name/value pairs (theme, session start, Space cleared counters).
 * Kept in Room per the project rules; values are strings, parsed by [ReviewViewModel].
 */
@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val name: String,
    val value: String,
)

@Dao
interface SettingsDao {
    @Query("SELECT value FROM settings WHERE name = :name")
    fun observe(name: String): Flow<String?>

    @Query("SELECT value FROM settings WHERE name = :name")
    suspend fun get(name: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(setting: SettingEntity)

    @Query("DELETE FROM settings WHERE name = :name")
    suspend fun remove(name: String)
}

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE decisions ADD COLUMN appliedAt INTEGER")
    }
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        // Must match the table Room generates for SettingEntity.
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `settings` (`name` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`name`))",
        )
    }
}

private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(connection: SQLiteConnection) {
        // Every row before v4 is a photo: videos weren't in the review stream yet.
        connection.execSQL("ALTER TABLE decisions ADD COLUMN isVideo INTEGER NOT NULL DEFAULT 0")
    }
}

@Database(entities = [DecisionEntity::class, SettingEntity::class], version = 4, exportSchema = false)
abstract class ScrubadubDatabase : RoomDatabase() {

    abstract fun decisionDao(): DecisionDao

    abstract fun settingsDao(): SettingsDao

    companion object {
        @Volatile
        private var instance: ScrubadubDatabase? = null

        fun get(context: Context): ScrubadubDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ScrubadubDatabase::class.java,
                    "scrubadub.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { instance = it }
            }
    }
}
