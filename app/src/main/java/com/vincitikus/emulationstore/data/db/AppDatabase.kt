package com.vincitikus.emulationstore.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

private const val RowColumns =
    "id, sourceId, remoteKey, system, systemName, fileName, title, gameKey, sizeBytes, isFolder, cover, regions, languages, releaseDate"

@Dao
abstract class GameDao {
    @Query("SELECT $RowColumns FROM games")
    abstract fun observeRows(): Flow<List<GameRow>>

    @Query("SELECT $RowColumns FROM games")
    abstract suspend fun rows(): List<GameRow>

    @Query("SELECT * FROM games WHERE gameKey = :gameKey")
    abstract fun observeByKey(gameKey: String): Flow<List<GameEntity>>

    @Query("SELECT * FROM games WHERE gameKey = :gameKey")
    abstract suspend fun byKey(gameKey: String): List<GameEntity>

    @Query("SELECT COUNT(*) FROM games")
    abstract suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertAll(games: List<GameEntity>)

    @Query("DELETE FROM games WHERE sourceId = :sourceId AND system = :system")
    protected abstract suspend fun deleteSystem(sourceId: String, system: String)

    @Query("DELETE FROM games WHERE sourceId = :sourceId AND system NOT IN (:keep)")
    abstract suspend fun deleteSystemsExcept(sourceId: String, keep: List<String>)

    @Query("DELETE FROM games WHERE sourceId = :sourceId")
    abstract suspend fun deleteSource(sourceId: String)

    @Query("DELETE FROM games WHERE sourceId NOT IN (:keep)")
    abstract suspend fun deleteSourcesExcept(keep: List<String>)

    @Query("DELETE FROM games")
    abstract suspend fun clear()

    /** Swaps one source's games for one system in a single step, so lists never show a half sync. */
    @Transaction
    open suspend fun replaceSystem(sourceId: String, system: String, games: List<GameEntity>) {
        deleteSystem(sourceId, system)
        games.chunked(500).forEach { insertAll(it) }
    }
}

@Dao
interface FavoriteDao {
    @Query("SELECT gameKey FROM favorites")
    fun observeKeys(): Flow<List<String>>

    @Query("SELECT gameKey FROM favorites")
    suspend fun keys(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE gameKey = :gameKey")
    suspend fun remove(gameKey: String)

    @Query("SELECT COUNT(*) FROM favorites WHERE gameKey = :gameKey")
    suspend fun has(gameKey: String): Int

    @Query("DELETE FROM favorites")
    suspend fun clear()
}

@Dao
interface ShelfDao {
    @Query("SELECT * FROM shelves ORDER BY position, name")
    fun observeAll(): Flow<List<ShelfEntity>>

    @Query("SELECT * FROM shelves ORDER BY position, name")
    suspend fun all(): List<ShelfEntity>

    @Query("SELECT * FROM shelves WHERE id = :id")
    suspend fun get(id: String): ShelfEntity?

    @Upsert
    suspend fun upsert(shelf: ShelfEntity)

    @Query("DELETE FROM shelves WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM shelves")
    suspend fun clear()
}

@Dao
abstract class DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    abstract fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE gameKey = :gameKey")
    abstract fun observe(gameKey: String): Flow<DownloadEntity?>

    @Query("SELECT * FROM downloads WHERE gameKey = :gameKey")
    abstract suspend fun get(gameKey: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status = 'Queued' ORDER BY createdAt ASC LIMIT 1")
    protected abstract suspend fun nextQueued(): DownloadEntity?

    @Query("SELECT status FROM downloads WHERE gameKey = :gameKey")
    abstract suspend fun status(gameKey: String): DownloadStatus?

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('Queued', 'Downloading', 'Extracting')")
    abstract suspend fun activeCount(): Int

    @Upsert
    abstract suspend fun upsert(item: DownloadEntity)

    @Query("UPDATE downloads SET targetPath = :targetPath WHERE gameKey = :gameKey")
    abstract suspend fun setTarget(gameKey: String, targetPath: String)

    @Query("UPDATE downloads SET status = :status, error = :error, bytesPerSecond = 0, updatedAt = :now WHERE gameKey = :gameKey")
    abstract suspend fun setStatus(gameKey: String, status: DownloadStatus, error: String? = null, now: Long = System.currentTimeMillis())

    @Query("UPDATE downloads SET bytesDone = :done, bytesTotal = :total, bytesPerSecond = :speed, updatedAt = :now WHERE gameKey = :gameKey")
    abstract suspend fun setProgress(gameKey: String, done: Long, total: Long, speed: Long, now: Long = System.currentTimeMillis())

    /** Items left mid-download by a crash or a killed process go back to the queue. */
    @Query("UPDATE downloads SET status = 'Queued', bytesPerSecond = 0 WHERE status IN ('Downloading', 'Extracting')")
    abstract suspend fun requeueInterrupted()

    @Query("UPDATE downloads SET status = 'Paused', bytesPerSecond = 0 WHERE status IN ('Queued', 'Downloading', 'Extracting')")
    abstract suspend fun pauseAll()

    @Query("SELECT gameKey FROM downloads WHERE status = 'Paused'")
    abstract suspend fun paused(): List<String>

    @Query("DELETE FROM downloads WHERE gameKey = :gameKey")
    abstract suspend fun delete(gameKey: String)

    @Query("DELETE FROM downloads WHERE status IN ('Completed', 'Failed', 'Cancelled')")
    abstract suspend fun clearFinished()

    /** Hands the oldest queued item to exactly one worker. */
    @Transaction
    open suspend fun claimNext(): DownloadEntity? {
        val next = nextQueued() ?: return null
        setStatus(next.gameKey, DownloadStatus.Downloading)
        return next.copy(status = DownloadStatus.Downloading)
    }
}

class Converters {
    @TypeConverter fun statusToText(status: DownloadStatus): String = status.name
    @TypeConverter fun textToStatus(text: String): DownloadStatus = DownloadStatus.valueOf(text)
    @TypeConverter fun sortToText(sort: ShelfSort): String = sort.name
    @TypeConverter fun textToSort(text: String): ShelfSort = runCatching { ShelfSort.valueOf(text) }.getOrDefault(ShelfSort.Alphabetical)
}

@Database(
    entities = [GameEntity::class, FavoriteEntity::class, ShelfEntity::class, DownloadEntity::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun games(): GameDao
    abstract fun favorites(): FavoriteDao
    abstract fun shelves(): ShelfDao
    abstract fun downloads(): DownloadDao
}
