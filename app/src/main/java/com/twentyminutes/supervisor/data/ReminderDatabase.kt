package com.twentyminutes.supervisor.data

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

@Entity(tableName = "reminder_records")
data class ReminderRecord(
    @PrimaryKey val id: String,
    val sessionId: Long,
    val packageName: String,
    val appLabel: String,
    val triggeredAtEpochMillis: Long,
    val activeMillis: Long,
    val thresholdMillis: Long,
    val source: String,
    val refreshCount: Int = 0,
    val aiAttempts: Int = 0,
    val muted: Boolean = false,
)

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminder_records WHERE triggeredAtEpochMillis >= :cutoff ORDER BY triggeredAtEpochMillis DESC")
    fun observeSince(cutoff: Long): Flow<List<ReminderRecord>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: ReminderRecord)

    @Query(
        "UPDATE reminder_records SET source = :source, refreshCount = :refreshCount, " +
            "aiAttempts = :aiAttempts WHERE id = :id",
    )
    suspend fun updateGeneration(id: String, source: String, refreshCount: Int, aiAttempts: Int)

    @Query("UPDATE reminder_records SET muted = 1 WHERE id = :id")
    suspend fun markMuted(id: String)

    @Query("DELETE FROM reminder_records WHERE triggeredAtEpochMillis < :cutoff")
    suspend fun deleteBefore(cutoff: Long)

    @Query("DELETE FROM reminder_records")
    suspend fun clear()
}

@Database(entities = [ReminderRecord::class], version = 1, exportSchema = false)
abstract class ReminderDatabase : RoomDatabase() {
    abstract fun reminderDao(): ReminderDao

    companion object {
        fun create(context: Context): ReminderDatabase =
            Room.databaseBuilder(context, ReminderDatabase::class.java, "twenty_minutes.db").build()
    }
}
