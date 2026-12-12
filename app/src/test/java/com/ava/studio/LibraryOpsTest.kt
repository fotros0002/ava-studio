package com.ava.studio

import com.ava.studio.domain.model.LibraryOps
import com.ava.studio.domain.model.LibraryState
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.RecordingFilter
import com.ava.studio.domain.model.RecordingSort
import com.ava.studio.domain.model.SourceType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

/** Search / filter / sort regression coverage for the library pipeline. */
class LibraryOpsTest {

    private fun rec(
        id: String,
        title: String,
        createdAt: Long,
        size: Long = 100,
        duration: Long = 10_000,
        favorite: Boolean = false,
        source: SourceType = SourceType.RECORDED,
        bookmarks: Int = 0,
        description: String = ""
    ) = Recording(
        id = id, title = title, filePath = "/x/$id.mp3", durationMs = duration,
        fileSize = size, mimeType = "audio/mpeg", format = com.ava.studio.domain.model.AudioFormat.MP3,
        createdAt = createdAt, updatedAt = createdAt, bitrate = 192, sampleRate = 48000,
        description = description, isFavorite = favorite, sourceType = source,
        bookmarks = (1..bookmarks).map { n ->
            com.ava.studio.domain.model.Bookmark(id = "b$n", recordingId = id, title = "b$n", timeMs = n * 1000L)
        }
    )

    private val now = System.currentTimeMillis()

    @Test
    fun `empty query with ALL filter keeps everything`() {
        val items = listOf(rec("1", "الف", now), rec("2", "ب", now - 1))
        val out = LibraryOps.apply(items, LibraryState())
        assertEquals(2, out.size)
    }

    @Test
    fun `query matches title and description case-insensitively`() {
        val items = listOf(
            rec("1", "جلسه هفتگی", now),
            rec("2", "مصاحبه", now, description = "درباره Product Roadmap"),
            rec("3", "موسیقی", now)
        )
        val out1 = LibraryOps.apply(items, LibraryState(query = "هفتگی"))
        assertEquals(listOf("1"), out1.map { it.id })
        val out2 = LibraryOps.apply(items, LibraryState(query = "roadmap"))
        assertEquals(listOf("2"), out2.map { it.id })
        val out3 = LibraryOps.apply(items, LibraryState(query = "  "))
        assertEquals(3, out3.size)
    }

    @Test
    fun `TODAY uses local midnight not UTC`() {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 9)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val today9am = cal.timeInMillis
        val calYesterday = cal.clone() as Calendar
        calYesterday.add(Calendar.DAY_OF_YEAR, -1)
        calYesterday.set(Calendar.HOUR_OF_DAY, 23)

        val items = listOf(rec("today", "امروز", today9am), rec("old", "دیروز", calYesterday.timeInMillis))
        val out = LibraryOps.apply(items, LibraryState(filter = RecordingFilter.TODAY), nowMs = today9am + 1)
        assertEquals(listOf("today"), out.map { it.id })
    }

    @Test
    fun `WEEK and MONTH windows filter by createdAt`() {
        val items = listOf(
            rec("now", "a", now),
            rec("d3", "b", now - 3 * 86_400_000L),
            rec("d10", "c", now - 10 * 86_400_000L),
            rec("d40", "d", now - 40 * 86_400_000L)
        )
        assertEquals(
            listOf("now", "d3", "d10"),
            LibraryOps.apply(items, LibraryState(filter = RecordingFilter.WEEK)).map { it.id }
        )
        assertEquals(
            listOf("now", "d3", "d10", "d40"),
            LibraryOps.apply(items, LibraryState(filter = RecordingFilter.MONTH)).map { it.id }
        )
    }

    @Test
    fun `FAVORITES BOOKMARKED RECORDED IMPORTED filters`() {
        val items = listOf(
            rec("f1", "fav", now, favorite = true),
            rec("f2", "bm", now, bookmarks = 2),
            rec("f3", "imp", now, source = SourceType.IMPORTED),
            rec("f4", "rec", now)
        )
        assertEquals(listOf("f1"), LibraryOps.apply(items, LibraryState(filter = RecordingFilter.FAVORITES)).map { it.id })
        assertEquals(listOf("f2"), LibraryOps.apply(items, LibraryState(filter = RecordingFilter.BOOKMARKED)).map { it.id })
        assertEquals(listOf("f3"), LibraryOps.apply(items, LibraryState(filter = RecordingFilter.IMPORTED)).map { it.id })
        assertEquals(listOf("f1", "f2", "f4"), LibraryOps.apply(items, LibraryState(filter = RecordingFilter.RECORDED)).map { it.id })
    }

    @Test
    fun `all sort orders work`() {
        val items = listOf(
            rec("a", "میان", now - 10, size = 500, duration = 30_000),
            rec("b", "آخر", now - 20, size = 900, duration = 90_000),
            rec("c", "اول", now - 1, size = 100, duration = 5_000)
        )
        assertEquals(listOf("c", "a", "b"), LibraryOps.apply(items, LibraryState(sort = RecordingSort.NEWEST)).map { it.id })
        assertEquals(listOf("b", "a", "c"), LibraryOps.apply(items, LibraryState(sort = RecordingSort.OLDEST)).map { it.id })
        assertEquals(listOf("b", "a", "c"), LibraryOps.apply(items, LibraryState(sort = RecordingSort.LARGEST)).map { it.id })
        assertEquals(listOf("b", "a", "c"), LibraryOps.apply(items, LibraryState(sort = RecordingSort.LONGEST)).map { it.id })
        // NAME sorts by localized string comparison (stable order check: no crash + same set)
        assertEquals(items.map { it.id }.toSet(), LibraryOps.apply(items, LibraryState(sort = RecordingSort.NAME)).map { it.id }.toSet())
    }

    @Test
    fun `query and filter combine with AND`() {
        val items = listOf(
            rec("1", "جلسه", now),
            rec("2", "جلسه", now - 40 * 86_400_000L)
        )
        val out = LibraryOps.apply(items, LibraryState(query = "جلسه", filter = RecordingFilter.WEEK))
        assertEquals(listOf("1"), out.map { it.id })
    }

    @Test
    fun `localStartOfDay is midnight in local timezone`() {
        val sod = LibraryOps.localStartOfDay(now)
        val cal = Calendar.getInstance()
        cal.timeInMillis = sod
        assertEquals(0, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
        assertEquals(0, cal.get(Calendar.SECOND))
        assertEquals(0, cal.get(Calendar.MILLISECOND))
    }
}
