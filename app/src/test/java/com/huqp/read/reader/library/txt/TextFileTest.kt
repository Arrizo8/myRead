package com.huqp.read.reader.library.txt

import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextFileTest {
    @Test
    fun savedRangeCanBeDecodedWithoutParsingTheWholeBookAgain() {
        val charset = Charset.forName("GB18030")
        val first = "第一章\n这是第一章。\n"
        val title = "第二章"
        val second = "$title\n这是第二章。"
        val start = first.toByteArray(charset).size.toLong()
        val bytes = (first + second).toByteArray(charset)
        val reader = TextFile(open = { ByteArrayInputStream(bytes) }, initialCharset = charset)
        assertEquals("　　这是第二章。", reader.getContent(TxtChapter(title, start, bytes.size.toLong())))
    }

    @Test
    fun verySmallFileHasNoChapterBytesBeyondEndOfFile() {
        val bytes = "Hi".toByteArray()
        val reader = TextFile(open = { ByteArrayInputStream(bytes) })
        val chapter = reader.getChapterList().single()
        assertEquals(2L, chapter.end)
        assertTrue(reader.getContent(chapter).startsWith("Hi"))
    }
}
