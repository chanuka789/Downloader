package com.chanuka.fitch.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

enum class Status { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELED }

/** A saved file: its MediaStore address, type and size. */
@Serializable
data class SavedFile(val uri: String, val mime: String, val name: String, val size: Long, val folder: String)

@Entity(tableName = "downloads")
data class DownloadJob(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val title: String,
    val site: String,
    val thumbnail: String?,
    val summary: String,
    val status: String = Status.QUEUED.name,
    val progress: Float = 0f,
    val bytesTotal: Long = 0,
    val speed: String? = null,
    val etaSec: Long = 0,
    val error: String? = null,
    val itemCount: Int = 1,
    val itemsDone: Int = 0,
    /** JSON list of [SavedFile]. */
    val files: String = "[]",
    /** JSON of the [com.chanuka.fitch.engine.DownloadRequest]. */
    val request: String,
) {
    val state: Status get() = Status.valueOf(status)
    val active: Boolean get() = state == Status.QUEUED || state == Status.RUNNING
}

@Dao
interface DownloadDao {
    @Insert suspend fun insert(job: DownloadJob): Long
    @Update suspend fun update(job: DownloadJob)
    @Query("SELECT * FROM downloads WHERE id = :id") suspend fun get(id: Long): DownloadJob?
    @Query("SELECT * FROM downloads WHERE id = :id") fun watch(id: Long): Flow<DownloadJob?>
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC") fun all(): Flow<List<DownloadJob>>
    @Query("UPDATE downloads SET progress = :progress, bytesTotal = :total, speed = :speed, etaSec = :eta, itemsDone = :done, status = 'RUNNING' WHERE id = :id AND status IN ('QUEUED','RUNNING')")
    suspend fun progress(id: Long, progress: Float, total: Long, speed: String?, eta: Long, done: Int)
    @Query("UPDATE downloads SET status = :status, error = :error WHERE id = :id") suspend fun setStatus(id: Long, status: String, error: String?)
    @Query("UPDATE downloads SET status = 'DONE', progress = 1, files = :files, itemsDone = itemCount, speed = NULL WHERE id = :id") suspend fun done(id: Long, files: String)
    /** The next one to download. Only one worker runs, so a "running" one here was interrupted and goes on. */
    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED','RUNNING') ORDER BY CASE status WHEN 'RUNNING' THEN 0 ELSE 1 END, id LIMIT 1") suspend fun next(): DownloadJob?
    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('QUEUED','RUNNING')") suspend fun waiting(): Int
    @Query("SELECT * FROM downloads WHERE status = 'DONE' ORDER BY id DESC") suspend fun finished(): List<DownloadJob>
    @Query("UPDATE downloads SET status = :to, speed = NULL, error = NULL WHERE id = :id AND status IN ('QUEUED','RUNNING','PAUSED')") suspend fun stop(id: Long, to: String)
    @Query("UPDATE downloads SET status = 'QUEUED', speed = NULL, error = NULL WHERE id = :id AND status NOT IN ('RUNNING','DONE')") suspend fun requeue(id: Long)
    @Query("UPDATE downloads SET thumbnail = :thumb WHERE id = :id") suspend fun thumb(id: Long, thumb: String)
    @Query("UPDATE downloads SET title = :title, thumbnail = :thumb, summary = :summary, itemCount = :items, request = :request WHERE id = :id")
    suspend fun resolved(id: Long, title: String, thumb: String?, summary: String, items: Int, request: String)
    @Query("DELETE FROM downloads WHERE id = :id") suspend fun delete(id: Long)
    @Query("UPDATE downloads SET title = :title WHERE id = :id") suspend fun rename(id: Long, title: String)
    @Query("UPDATE downloads SET speed = :note WHERE id = :id") suspend fun note(id: Long, note: String)
    @Query("DELETE FROM downloads WHERE status IN (:statuses)") suspend fun clear(statuses: List<String>)
    @Query("DELETE FROM downloads") suspend fun deleteAll()
}

@Database(entities = [DownloadJob::class], version = 1, exportSchema = false)
abstract class FitchDatabase : RoomDatabase() {
    abstract fun downloads(): DownloadDao

    companion object {
        fun create(context: Context): FitchDatabase = Room.databaseBuilder(context, FitchDatabase::class.java, "fitch.db").build()
    }
}
