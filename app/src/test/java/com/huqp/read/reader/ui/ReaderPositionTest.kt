package com.huqp.read.reader.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderPositionTest {
    @Test
    fun failedLoadCannotOverwriteSavedPosition() {
        val savedPage = 4
        assertNull(readerProgressFraction(1, savedPage, null, 3))
        assertNull(resolveReaderPageIndex(savedPage, 0, jumpToEnd = false))

        val restoredPage = resolveReaderPageIndex(savedPage, 8, jumpToEnd = false)!!
        assertEquals(savedPage, restoredPage)
        assertEquals(0.5416667f, readerProgressFraction(1, restoredPage, 8, 3)!!, 0.00001f)
    }

    @Test
    fun outOfRangePageIsClampedBeforeWritingProgress() {
        assertNull(readerProgressFraction(1, 9, 4, 3))
        assertEquals(3, resolveReaderPageIndex(9, 4, jumpToEnd = false))
        assertEquals(3, resolveReaderPageIndex(0, 4, jumpToEnd = true))
    }

    @Test
    fun globalBookPageUsesExactOffsetsWhenReady() {
        val offsets = intArrayOf(0, 8, 21, 30)
        val samples = mapOf(0 to 8, 1 to 13)
        assertEquals(1 to 30, resolveGlobalBookPage(0, 0, 3, offsets, samples))
        assertEquals(10 to 30, resolveGlobalBookPage(1, 1, 3, offsets, samples))
        assertEquals(30 to 30, resolveGlobalBookPage(2, 8, 3, offsets, samples))
    }

    @Test
    fun globalBookPageEstimatesOnlineBookAndStaysContinuousAcrossChapters() {
        // 已缓存相邻章节：第 0 章 10 页，第 1 章 13 页，第 2 章 12 页（均值 11.6667）
        val samples = mapOf(0 to 10, 1 to 13, 2 to 12)
        val totalChapters = 10

        val ch0First = resolveGlobalBookPage(0, 0, totalChapters, null, samples)!!
        val ch0Last = resolveGlobalBookPage(0, 9, totalChapters, null, samples)!!
        val ch1First = resolveGlobalBookPage(1, 0, totalChapters, null, samples)!!
        val ch1Last = resolveGlobalBookPage(1, 12, totalChapters, null, samples)!!
        val ch2First = resolveGlobalBookPage(2, 0, totalChapters, null, samples)!!

        // 首章首页为 1/total，同一样本下 total 完全一致
        assertEquals(1, ch0First.first)
        assertEquals(ch0First.second, ch0Last.second)
        assertEquals(ch0First.second, ch1First.second)
        assertEquals(ch0First.second, ch2First.second)

        // 相邻章节跨章翻页严格 +1 连续
        assertEquals(ch0Last.first + 1, ch1First.first)
        assertEquals(ch1Last.first + 1, ch2First.first)

        // 末章末页应贴齐总页数
        val lastSamples = mapOf(9 to 15)
        val lastPage = resolveGlobalBookPage(9, 14, totalChapters, null, lastSamples)!!
        assertEquals(lastPage.second, lastPage.first)
    }

    @Test
    fun globalBookPageReturnsNullWhenUnpaginatedOrInvalid() {
        val samples = mapOf(1 to 13)
        assertNull(resolveGlobalBookPage(0, 0, 10, null, samples))
        assertNull(resolveGlobalBookPage(1, 13, 10, null, samples))
        assertNull(resolveGlobalBookPage(-1, 0, 10, null, samples))
        assertNull(resolveGlobalBookPage(0, 0, 0, null, samples))
    }
}
