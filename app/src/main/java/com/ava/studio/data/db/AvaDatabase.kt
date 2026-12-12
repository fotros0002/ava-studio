package com.ava.studio.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "recordings")
data class RecordingEntity(
    @PrimaryKey val id: String,
    val title: String,
    val filePath: String,
    val durationMs: Long,
    val fileSize: Long,
    val mimeType: String,
    val format: String,
    val createdAt: Long,
    val updatedAt: Long,
    val bitrate: Int,
    val sampleRate: Int,
    val description: String,
    val isFavorite: Boolean,
    val sourceType: String,
    val originalRecordingId: String?,
    val peaks: ByteArray
)

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = RecordingEntity::class,
            parentColumns = ["id"],
            childColumns = ["recordingId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("recordingId")]
)
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val recordingId: String,
    val title: String,
    val timeMs: Long,
    val description: String,
    val colorArgb: Long,
    val createdAt: Long
)

data class RecordingWithBookmarks(
    @Embedded val recording: RecordingEntity,
    @Relation(parentColumn = "id", entityColumn = "recordingId")
    val bookmarks: List<BookmarkEntity>
)

@Dao
interface AvaDao {

    @Transaction
    @Query("SELECT * FROM recordings ORDER BY createdAt DESC")
    fun observeAllWithBookmarks(): Flow<List<RecordingWithBookmarks>>

    @Transaction
    @Query("SELECT * FROM recordings WHERE id = :id")
    suspend fun getWithBookmarks(id: String): RecordingWithBookmarks?

    @Upsert
    suspend fun upsertRecording(entity: RecordingEntity)

    @Query("DELETE FROM recordings WHERE id IN (:ids)")
    suspend fun deleteRecordings(ids: List<String>)

    @Query("UPDATE recordings SET title = :title, updatedAt = :now WHERE id = :id")
    suspend fun rename(id: String, title: String, now: Long)

    @Query("UPDATE recordings SET description = :description, updatedAt = :now WHERE id = :id")
    suspend fun updateDescription(id: String, description: String, now: Long)

    @Query("UPDATE recordings SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Upsert
    suspend fun upsertBookmark(entity: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :bookmarkId")
    suspend fun deleteBookmark(bookmarkId: String)

    @Query("SELECT * FROM bookmarks WHERE recordingId = :recordingId ORDER BY timeMs ASC")
    suspend fun bookmarksOf(recordingId: String): List<BookmarkEntity>

    @Query("SELECT COUNT(*) FROM recordings")
    suspend fun countRecordings(): Int
}

@Database(
    entities = [RecordingEntity::class, BookmarkEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AvaDatabase : RoomDatabase() {
    abstract fun dao(): AvaDao
}
