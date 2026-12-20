package com.vincitikus.emulationstore.data.download

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

enum class DownloadStatus { Queued, Downloading, Extracting, Completed, Failed, Cancelled;
    val isActive get() = this == Queued || this == Downloading || this == Extracting
}

/** One game in the download queue, kept across app restarts. */
@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val romId: Int,
    val title: String,
    val platformName: String,
    val platformSlug: String,
    val coverUrl: String?,
    val url: String,
    /** Final location: a file, or a folder for a zipped multi-file rom. */
    val targetPath: String,
    val extract: Boolean,
    val status: DownloadStatus,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val progress: Float get() = if (bytesTotal > 0) (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f) else 0f
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE romId = :romId")
    fun observe(romId: Int): Flow<DownloadEntity?>

    @Query("SELECT * FROM downloads WHERE romId = :romId")
    suspend fun get(romId: Int): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status = 'Queued' ORDER BY createdAt ASC LIMIT 1")
    suspend fun nextQueued(): DownloadEntity?

    @Query("SELECT status FROM downloads WHERE romId = :romId")
    suspend fun status(romId: Int): DownloadStatus?

    @Upsert
    suspend fun upsert(item: DownloadEntity)

    @Query("UPDATE downloads SET status = :status, error = :error, updatedAt = :now WHERE romId = :romId")
    suspend fun setStatus(romId: Int, status: DownloadStatus, error: String? = null, now: Long = System.currentTimeMillis())

    @Query("UPDATE downloads SET bytesDone = :done, bytesTotal = :total, updatedAt = :now WHERE romId = :romId")
    suspend fun setProgress(romId: Int, done: Long, total: Long, now: Long = System.currentTimeMillis())

    /** Items left "Downloading" by a crash or a killed process go back to the queue. */
    @Query("UPDATE downloads SET status = 'Queued' WHERE status IN ('Downloading', 'Extracting')")
    suspend fun requeueInterrupted()

    @Query("DELETE FROM downloads WHERE romId = :romId")
    suspend fun delete(romId: Int)

    @Query("DELETE FROM downloads WHERE status IN ('Completed', 'Failed', 'Cancelled')")
    suspend fun clearFinished()
}

class StatusConverter {
    @TypeConverter fun toText(status: DownloadStatus): String = status.name
    @TypeConverter fun fromText(text: String): DownloadStatus = DownloadStatus.valueOf(text)
}

@Database(entities = [DownloadEntity::class], version = 1, exportSchema = true)
@TypeConverters(StatusConverter::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun downloads(): DownloadDao
}
