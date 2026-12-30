package com.ava.studio.data.repository

import com.ava.studio.data.db.AvaDao
import com.ava.studio.data.db.TranscriptEntity
import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.model.TranscriptSegment
import com.ava.studio.domain.model.TranscriptSort
import com.ava.studio.domain.model.TranscriptStatus
import com.ava.studio.domain.repository.TranscriptRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import javax.inject.Inject
import javax.inject.Singleton

/** Room-backed implementation of the transcript archive. */
@Singleton
class TranscriptRepositoryImpl @Inject constructor(
    private val dao: AvaDao
) : TranscriptRepository {

    override fun observeTranscripts(query: String, sort: TranscriptSort): Flow<List<Transcript>> =
        dao.observeTranscripts(query.trim(), sort.name).map { list -> list.map { it.toDomain() } }

    override suspend fun getTranscript(id: String): Transcript? =
        dao.getTranscript(id)?.toDomain()

    override fun observeLatestForRecording(recordingId: String): Flow<Transcript?> =
        dao.observeLatestTranscriptForRecording(recordingId).map { it?.toDomain() }

    override suspend fun latestForRecording(recordingId: String): Transcript? =
        dao.latestTranscriptForRecording(recordingId)?.toDomain()

    override fun observeAll(): Flow<List<Transcript>> =
        dao.observeAllTranscripts().map { list -> list.map { it.toDomain() } }

    override suspend fun insert(transcript: Transcript) =
        dao.upsertTranscript(transcript.toEntity())

    override suspend fun updateTranscriptionResult(
        id: String,
        rawText: String,
        segments: List<TranscriptSegment>,
        status: TranscriptStatus
    ) = dao.updateTranscriptResult(
        id = id,
        rawText = rawText,
        segmentsJson = segmentsToJson(segments),
        status = status.name,
        now = System.currentTimeMillis()
    )

    override suspend fun updateEditedText(id: String, text: String) =
        dao.updateTranscriptText(id, text, System.currentTimeMillis())

    override suspend fun updateStatus(id: String, status: TranscriptStatus) =
        dao.updateTranscriptStatus(id, status.name, System.currentTimeMillis())

    override suspend fun updateTitle(id: String, title: String) =
        dao.updateTranscriptTitle(id, title.trim().ifBlank { "" }, System.currentTimeMillis())

    override suspend fun updateTags(id: String, tags: List<String>) =
        dao.updateTranscriptTags(id, tagsToJson(tags), System.currentTimeMillis())

    override suspend fun deleteAll(ids: List<String>) {
        if (ids.isNotEmpty()) dao.deleteTranscripts(ids)
    }

    override suspend fun idsForRecording(recordingId: String): List<String> =
        dao.transcriptIdsForRecording(recordingId)

    override suspend fun deleteForRecording(recordingId: String) {
        dao.deleteTranscriptsForRecording(recordingId)
    }

    override suspend fun count(): Int = dao.countTranscripts()
}

internal fun TranscriptEntity.toDomain(): Transcript = Transcript(
    id = id,
    title = title,
    recordingId = recordingId,
    audioPath = audioPath,
    audioDurationMs = audioDurationMs,
    audioSizeBytes = audioSizeBytes,
    language = language,
    engine = engine,
    engineVersion = engineVersion,
    rawText = rawText,
    editedText = editedText,
    segments = parseSegments(segmentsJson),
    createdAt = createdAt,
    updatedAt = updatedAt,
    tags = parseTags(tagsJson),
    status = runCatching { TranscriptStatus.valueOf(status) }.getOrDefault(TranscriptStatus.READY),
    audioChecksum = audioChecksum
)

internal fun Transcript.toEntity(): TranscriptEntity = TranscriptEntity(
    id = id,
    title = title,
    recordingId = recordingId,
    audioPath = audioPath,
    audioDurationMs = audioDurationMs,
    audioSizeBytes = audioSizeBytes,
    language = language,
    engine = engine,
    engineVersion = engineVersion,
    rawText = rawText,
    editedText = editedText,
    segmentsJson = segmentsToJson(segments),
    createdAt = createdAt,
    updatedAt = updatedAt,
    tagsJson = tagsToJson(tags),
    status = status.name,
    audioChecksum = audioChecksum
)

/** Segments are stored as JSON: [{"text":..,"startMs":..,"endMs":..}, ...]. */
internal fun segmentsToJson(segments: List<TranscriptSegment>): String {
    val array = JSONArray()
    segments.forEach { seg ->
        array.put(
            org.json.JSONObject()
                .put("text", seg.text)
                .put("startMs", seg.startMs)
                .put("endMs", seg.endMs)
        )
    }
    return array.toString()
}

internal fun parseSegments(json: String): List<TranscriptSegment> {
    if (json.isBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(json)
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val text = item.optString("text")
            if (text.isBlank()) return@mapNotNull null
            TranscriptSegment(
                text = text,
                startMs = item.optLong("startMs", 0L),
                endMs = item.optLong("endMs", 0L)
            )
        }
    }.getOrDefault(emptyList())
}

internal fun tagsToJson(tags: List<String>): String = JSONArray(tags).toString()

internal fun parseTags(json: String): List<String> {
    if (json.isBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(json)
        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
    }.getOrDefault(emptyList())
}
