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

@Entity(tableName = "transcripts")
data class TranscriptEntity(
    @PrimaryKey val id: String,
    val title: String,
    val recordingId: String?,
    val audioPath: String?,
    val audioDurationMs: Long,
    val audioSizeBytes: Long,
    val language: String,
    val engine: String,
    val engineVersion: String,
    val rawText: String,
    val editedText: String,
    val segmentsJson: String,
    val createdAt: Long,
    val updatedAt: Long,
    val tagsJson: String,
    val status: String,
    val audioChecksum: String?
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

    @Query(
        "SELECT * FROM transcripts WHERE " +
            "(:query = '' OR title LIKE '%' || :query || '%' " +
            "OR rawText LIKE '%' || :query || '%' " +
            "OR editedText LIKE '%' || :query || '%') " +
            "ORDER BY " +
            "CASE WHEN :sort = 'NEWEST' THEN createdAt END DESC, " +
            "CASE WHEN :sort = 'OLDEST' THEN createdAt END ASC, " +
            "CASE WHEN :sort = 'TITLE' THEN title END COLLATE NOCASE ASC, " +
            "CASE WHEN :sort = 'LONGEST_AUDIO' THEN audioDurationMs END DESC, " +
            "createdAt DESC"
    )
    fun observeTranscripts(query: String, sort: String): Flow<List<TranscriptEntity>>

    @Query("SELECT * FROM transcripts WHERE id = :id")
    suspend fun getTranscript(id: String): TranscriptEntity?

    /** Newest transcript linked to a recording — «این ضبط متن دارد؟» برای CTAها. */
    @Query("SELECT * FROM transcripts WHERE recordingId = :recordingId ORDER BY createdAt DESC LIMIT 1")
    fun observeLatestTranscriptForRecording(recordingId: String): Flow<TranscriptEntity?>

    @Query("SELECT * FROM transcripts WHERE recordingId = :recordingId ORDER BY createdAt DESC LIMIT 1")
    suspend fun latestTranscriptForRecording(recordingId: String): TranscriptEntity?

    /** همهٔ متنها — برای نگاشت ضبط→متن در فهرست ضبطها (CTA تبدیل به متن). */
    @Query("SELECT * FROM transcripts ORDER BY createdAt DESC")
    fun observeAllTranscripts(): Flow<List<TranscriptEntity>>

    @Upsert
    suspend fun upsertTranscript(entity: TranscriptEntity)

    @Query("DELETE FROM transcripts WHERE id IN (:ids)")
    suspend fun deleteTranscripts(ids: List<String>)

    @Query("UPDATE transcripts SET editedText = :text, updatedAt = :now WHERE id = :id")
    suspend fun updateTranscriptText(id: String, text: String, now: Long)

    /** ذخیرهٔ تدریجی/نهایی خروجی موتور (پایپ‌لاین تبدیل). */
    @Query(
        "UPDATE transcripts SET rawText = :rawText, segmentsJson = :segmentsJson, " +
            "status = :status, updatedAt = :now WHERE id = :id"
    )
    suspend fun updateTranscriptResult(
        id: String,
        rawText: String,
        segmentsJson: String,
        status: String,
        now: Long
    )

    /** متنهای مرتبط با یک ضبط — برای حذف کنترل‌شده و جلوگیری از رکورد یتیم. */
    @Query("SELECT id FROM transcripts WHERE recordingId = :recordingId")
    suspend fun transcriptIdsForRecording(recordingId: String): List<String>

    /** فقط تغییر وضعیت (بدون دست‌زدن به متن/قطعات ذخیره‌شده). */
    @Query("UPDATE transcripts SET status = :status, updatedAt = :now WHERE id = :id")
    suspend fun updateTranscriptStatus(id: String, status: String, now: Long)

    @Query("DELETE FROM transcripts WHERE recordingId = :recordingId")
    suspend fun deleteTranscriptsForRecording(recordingId: String)

    @Query("UPDATE transcripts SET title = :title, updatedAt = :now WHERE id = :id")
    suspend fun updateTranscriptTitle(id: String, title: String, now: Long)

    @Query("UPDATE transcripts SET tagsJson = :tags, updatedAt = :now WHERE id = :id")
    suspend fun updateTranscriptTags(id: String, tags: String, now: Long)

    @Query("SELECT COUNT(*) FROM transcripts")
    suspend fun countTranscripts(): Int
}

@Database(
    entities = [RecordingEntity::class, BookmarkEntity::class, TranscriptEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AvaDatabase : RoomDatabase() {
    abstract fun dao(): AvaDao

    companion object {
        /**
         * v1 -> v2: add the transcripts archive. Recordings and bookmarks are
         * preserved untouched; transcripts start empty on upgrade.
         */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `transcripts` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `recordingId` TEXT,
                        `audioPath` TEXT,
                        `audioDurationMs` INTEGER NOT NULL,
                        `audioSizeBytes` INTEGER NOT NULL,
                        `language` TEXT NOT NULL,
                        `engine` TEXT NOT NULL,
                        `engineVersion` TEXT NOT NULL,
                        `rawText` TEXT NOT NULL,
                        `editedText` TEXT NOT NULL,
                        `segmentsJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `tagsJson` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `audioChecksum` TEXT,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transcripts_createdAt` ON `transcripts` (`createdAt`)")
            }
        }
    }
}
