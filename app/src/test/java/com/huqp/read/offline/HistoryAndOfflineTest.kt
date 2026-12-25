package com.huqp.read.offline

import com.huqp.read.reader.history.HistoryDateGroup
import com.huqp.read.reader.history.ReadingHistoryEntry
import com.huqp.read.reader.history.ReadingHistoryReducer
import com.huqp.read.reader.model.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class HistoryAndOfflineTest {

    @Test
    fun historyUpsertDeduplicatesSameNovelAcrossSourcesButKeepsComicSeparate() {
        val novelA = ReadingHistoryEntry(
            bookId = "online:https://a.example/1",
            title = "剑来",
            author = "烽火戏诸侯",
            format = BookFormat.Text,
            sourceName = "源A",
            chapterIndex = 10,
            chapterTitle = "第11章",
            fraction = 0.1f,
            chapterCount = 100,
            lastReadAt = 1_000L,
        )
        val novelB = ReadingHistoryEntry(
            bookId = "online:https://b.example/1",
            title = "剑来",
            author = "烽火戏诸侯",
            format = BookFormat.Text,
            sourceName = "源B",
            chapterIndex = 12,
            chapterTitle = "第13章",
            fraction = 0.12f,
            chapterCount = 100,
            lastReadAt = 2_000L,
        )
        val comic = ReadingHistoryEntry(
            bookId = "online:https://c.example/1",
            title = "剑来",
            author = "烽火戏诸侯",
            format = BookFormat.Comic,
            sourceName = "漫画源",
            chapterIndex = 3,
            chapterTitle = "第4话",
            fraction = 0.2f,
            chapterCount = 20,
            lastReadAt = 1_500L,
        )

        var list = ReadingHistoryReducer.upsert(emptyList(), novelA)
        list = ReadingHistoryReducer.upsert(list, comic)
        list = ReadingHistoryReducer.upsert(list, novelB)

        assertEquals(2, list.size)
        assertEquals("online:https://b.example/1", list[0].bookId)
        assertEquals("源B", list[0].sourceName)
        assertEquals(BookFormat.Comic, list[1].format)
    }

    @Test
    fun historyMigrateBookIdReplacesInPlaceWithoutDuplicates() {
        val initial = listOf(
            ReadingHistoryEntry(
                bookId = "online:old",
                title = "凡人修仙传",
                author = "忘语",
                sourceName = "旧源",
                chapterIndex = 50,
                chapterTitle = "第51章",
                lastReadAt = 5_000L,
            ),
        )
        val migrated = ReadingHistoryReducer.migrateBookId(
            current = initial,
            oldBookId = "online:old",
            newBookId = "online:new",
            newSourceName = "新源",
            chapterIndex = 52,
        )
        assertEquals(1, migrated.size)
        assertEquals("online:new", migrated[0].bookId)
        assertEquals("新源", migrated[0].sourceName)
        assertEquals(52, migrated[0].chapterIndex)
    }

    @Test
    fun historyDateGroupCategorizesTodayYesterdayAndEarlier() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 25, 16, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = nowCal.timeInMillis
        val todayEarlier = now - 2 * 3_600_000L
        val yesterday = now - 24 * 3_600_000L
        val threeDaysAgo = now - 72 * 3_600_000L

        assertEquals(HistoryDateGroup.Today, ReadingHistoryReducer.dateGroupOf(todayEarlier, now))
        assertEquals(HistoryDateGroup.Yesterday, ReadingHistoryReducer.dateGroupOf(yesterday, now))
        assertEquals(HistoryDateGroup.Earlier, ReadingHistoryReducer.dateGroupOf(threeDaysAgo, now))
    }

    @Test
    fun downloadPresetResolvesRangesIncludingWholeBook() {
        assertEquals(
            10..59,
            OfflineDownloadPreset.resolveRange(OfflineDownloadPreset.NovelNext50, 10, 500),
        )
        assertEquals(
            480..499,
            OfflineDownloadPreset.resolveRange(OfflineDownloadPreset.NovelNext200, 480, 500),
        )
        assertEquals(
            120..499,
            OfflineDownloadPreset.resolveRange(OfflineDownloadPreset.NovelRemainingAll, 120, 500),
        )
        assertEquals(
            0..499,
            OfflineDownloadPreset.resolveRange(OfflineDownloadPreset.NovelWholeBook, 120, 500),
        )
        assertEquals(
            5..9,
            OfflineDownloadPreset.resolveRange(OfflineDownloadPreset.ComicNext5, 5, 100),
        )
        assertEquals(
            0..99,
            OfflineDownloadPreset.resolveRange(OfflineDownloadPreset.ComicWholeBook, 40, 100),
        )
        assertTrue(
            OfflineDownloadPreset.resolveRange(OfflineDownloadPreset.NovelWholeBook, 0, 0).isEmpty(),
        )
    }
}
