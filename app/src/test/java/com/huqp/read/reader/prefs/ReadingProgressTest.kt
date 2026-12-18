package com.huqp.read.reader.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingProgressTest {

    @Test
    fun encodeAndDecodeSupportsLegacyAndChapterCountFormats() {
        val legacy3 = ReadingProgress.decode("2:1:0.42")
        assertNotNull(legacy3)
        assertEquals(ReadingProgress(2, 1, 0.42f, 0L, 0), legacy3)

        val legacy4 = ReadingProgress.decode("99:8:1.0:1700000000")
        assertNotNull(legacy4)
        assertEquals(ReadingProgress(99, 8, 1.0f, 1700000000L, 0), legacy4)
        assertEquals("99:8:1.0:1700000000", legacy4!!.encode())

        val modern5 = ReadingProgress(99, 8, 1.0f, 1700000000L, 100)
        assertEquals("99:8:1.0:1700000000:100", modern5.encode())
        assertEquals(modern5, ReadingProgress.decode(modern5.encode()))

        assertNull(ReadingProgress.decode("invalid"))
        assertNull(ReadingProgress.decode("1:2"))
        assertNull(ReadingProgress.decode("1:2:0.5:100:10:extra"))
    }

    @Test
    fun finishedBookDropsBelowHundredPercentAfterNewChaptersArrive() {
        val finished = ReadingProgress(
            chapterIndex = 99,
            pageIndex = 7,
            fraction = 1.0f,
            updatedAt = 123456L,
            chapterCount = 100,
        )

        assertEquals(100, finished.displayPercent(100))
        assertEquals(1.0f, finished.displayBarFraction(100), 1e-5f)

        // 更新 5 章（100 -> 105）
        assertEquals(100f / 105f, finished.resolveFraction(105), 1e-5f)
        assertEquals(95, finished.displayPercent(105))
        assertTrue(finished.displayBarFraction(105) < 0.99f)

        // 再更新到 120 章（连续多次追更不丢精度、不改最后阅读时间）
        val afterFirstUpdate = finished.rebasedTo(newChapterCount = 105, previousChapterCount = 100)
        assertEquals(123456L, afterFirstUpdate.updatedAt)
        assertEquals(105, afterFirstUpdate.chapterCount)
        assertEquals(95, afterFirstUpdate.displayPercent(105))

        val afterSecondUpdate = afterFirstUpdate.rebasedTo(newChapterCount = 120, previousChapterCount = 105)
        assertEquals(123456L, afterSecondUpdate.updatedAt)
        assertEquals(120, afterSecondUpdate.chapterCount)
        assertEquals(100f / 120f, afterSecondUpdate.fraction, 1e-5f)
        assertEquals(83, afterSecondUpdate.displayPercent(120))
    }

    @Test
    fun hugeBookWithOneNewChapterNeverDisplaysHundredPercent() {
        val finishedLongBook = ReadingProgress(
            chapterIndex = 9999,
            pageIndex = 5,
            fraction = 1.0f,
            updatedAt = 5000L,
            chapterCount = 10000,
        )

        assertEquals(100, finishedLongBook.displayPercent(10000))
        assertEquals(99, finishedLongBook.displayPercent(10001))
        assertEquals(0.99f, finishedLongBook.displayBarFraction(10001), 1e-5f)
    }

    @Test
    fun midChapterProgressScalesAccuratelyWhenBookUpdates() {
        // 100 章读到第 50 章一半：(49 + 0.5) / 100 = 0.495
        val midBook = ReadingProgress(
            chapterIndex = 49,
            pageIndex = 4,
            fraction = 0.495f,
            updatedAt = 8888L,
            chapterCount = 100,
        )

        val rebased = midBook.rebasedTo(newChapterCount = 125, previousChapterCount = 100)
        assertEquals(49.5f / 125f, rebased.fraction, 1e-5f)
        assertEquals(39, rebased.displayPercent(125))
        assertEquals(8888L, rebased.updatedAt)
        assertEquals(125, rebased.chapterCount)
    }

    @Test
    fun legacyProgressWithoutChapterCountRebasesUsingPreviousCountOrClampsStaleFraction() {
        // 老存档：100 章读到第 50 章一半，但未存 chapterCount
        val legacyMid = ReadingProgress(
            chapterIndex = 49,
            pageIndex = 4,
            fraction = 0.495f,
            updatedAt = 9999L,
            chapterCount = 0,
        )
        // 检查更新时提供 previousChapterCount = 100 -> 精确换算到 110 章
        val rebased = legacyMid.rebasedTo(newChapterCount = 110, previousChapterCount = 100)
        assertEquals(49.5f / 110f, rebased.fraction, 1e-5f)
        assertEquals(45, rebased.displayPercent(110))
        assertEquals(110, rebased.chapterCount)

        // 老存档在旧版就已经脱节：原本 100 章读完 100%，旧版更新到了 110 章但 fraction 仍停在 1.0f
        val staleLegacy = ReadingProgress(
            chapterIndex = 99,
            pageIndex = 8,
            fraction = 1.0f,
            updatedAt = 7777L,
            chapterCount = 0,
        )
        // 直接在书架展示时即自动修正，不再显示 100%
        assertEquals(100f / 110f, staleLegacy.resolveFraction(110), 1e-5f)
        assertEquals(90, staleLegacy.displayPercent(110))

        // 再次检查更新（110 -> 120）时识破脱节的 previousChapterCount，不误算成 110/120
        val healed = staleLegacy.rebasedTo(newChapterCount = 120, previousChapterCount = 110)
        assertEquals(100f / 120f, healed.fraction, 1e-5f)
        assertEquals(83, healed.displayPercent(120))
        assertEquals(120, healed.chapterCount)
    }

    @Test
    fun shortenedCatalogHandlesDisplaySafelyWithoutDestroyingOriginalPosition() {
        val nearEnd = ReadingProgress(
            chapterIndex = 89,
            pageIndex = 2,
            fraction = 0.895f,
            updatedAt = 3333L,
            chapterCount = 100,
        )

        // 若书源偶发返回残缺目录（50 章），展示层兜底 100%，但持久化快照不覆写原基准
        assertEquals(1.0f, nearEnd.resolveFraction(50), 1e-5f)
        assertEquals(100, nearEnd.displayPercent(50))
        assertEquals(nearEnd, nearEnd.rebasedTo(newChapterCount = 50, previousChapterCount = 100))

        // 若书源合法删减但仍包含当前章（100 -> 95），正常按比例重算
        val trimmed = nearEnd.rebasedTo(newChapterCount = 95, previousChapterCount = 100)
        assertEquals(89.5f / 95f, trimmed.fraction, 1e-5f)
        assertEquals(94, trimmed.displayPercent(95))
    }
}
