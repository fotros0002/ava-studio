package com.ava.studio.data.repository

import com.ava.studio.data.db.AvaDao
import com.ava.studio.data.repository.Mappers.toDomain
import com.ava.studio.data.repository.Mappers.toEntity
import com.ava.studio.domain.model.Bookmark
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.repository.RecordingRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RecordingRepositoryImpl @Inject constructor(
    private val dao: AvaDao
) : RecordingRepository {

    override fun observeRecordings(): Flow<List<Recording>> =
        dao.observeAllWithBookmarks().map { list -> list.map { it.toDomain() } }

    override suspend fun getRecording(id: String): Recording? =
        dao.getWithBookmarks(id)?.toDomain()

    override suspend fun insert(recording: Recording) = dao.upsertRecording(recording.toEntity())

    override suspend fun update(recording: Recording) = dao.upsertRecording(recording.toEntity())

    override suspend fun deleteAll(ids: List<String>) {
        if (ids.isNotEmpty()) dao.deleteRecordings(ids)
    }

    override suspend fun rename(id: String, title: String) =
        dao.rename(id, title, System.currentTimeMillis())

    override suspend fun updateDescription(id: String, description: String) =
        dao.updateDescription(id, description, System.currentTimeMillis())

    override suspend fun setFavorite(id: String, favorite: Boolean) =
        dao.setFavorite(id, favorite)

    override fun observeBookmarks(recordingId: String): Flow<List<Bookmark>> =
        dao.observeAllWithBookmarks().map { list ->
            list.firstOrNull { it.recording.id == recordingId }
                ?.bookmarks?.map { it.toDomain() } ?: emptyList()
        }

    override suspend fun addBookmark(bookmark: Bookmark) = dao.upsertBookmark(bookmark.toEntity())

    override suspend fun updateBookmark(bookmark: Bookmark) = dao.upsertBookmark(bookmark.toEntity())

    override suspend fun deleteBookmark(bookmarkId: String) = dao.deleteBookmark(bookmarkId)

    override suspend fun bookmarksOf(recordingId: String): List<Bookmark> =
        dao.bookmarksOf(recordingId).map { it.toDomain() }
}
