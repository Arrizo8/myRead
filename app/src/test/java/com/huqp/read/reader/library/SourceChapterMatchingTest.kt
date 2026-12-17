package com.huqp.read.reader.library

import io.legado.app.data.entities.BookChapter
import io.legado.app.help.book.BookHelp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceChapterMatchingTest {
    @Test
    fun extraPrologueDoesNotShiftTheReadingPosition() {
        val chapters = listOf(
            BookChapter(index = 11, title = "第11章 出发"),
            BookChapter(index = 12, title = "第12章 山雨"),
        )
        assertEquals(12, BookHelp.findMatchingChapter("第十二章 · 山雨", chapters))
    }

    @Test
    fun chapterNumberCanMatchWhenBothTitlesContainOnlyThatNumber() {
        val chapters = listOf(BookChapter(index = 8, title = "第１２章"))
        assertEquals(8, BookHelp.findMatchingChapter("第十二章", chapters))
    }

    @Test
    fun duplicateTitlesAndDifferentTitlesWithTheSameNumberNeedAChoice() {
        val duplicates = listOf(
            BookChapter(index = 2, title = "第一章 山雨"),
            BookChapter(index = 18, title = "第一章 山雨"),
        )
        assertNull(BookHelp.findMatchingChapter("第一章 山雨", duplicates))
        val otherChapter = listOf(BookChapter(index = 12, title = "第十二章 下山"))
        assertNull(BookHelp.findMatchingChapter("第十二章 山雨", otherChapter))
    }
}
