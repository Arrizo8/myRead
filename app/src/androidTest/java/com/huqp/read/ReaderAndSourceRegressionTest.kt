package com.huqp.read

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.huqp.read.reader.library.TxtImporter
import io.legado.app.LegadoEngine
import io.legado.app.data.AppDatabase
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.BookSource
import io.legado.app.help.book.BookHelp
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderAndSourceRegressionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun cachedOnlineChapterReadsEvenWhenTheSourceIsUnavailable() = runBlocking {
        val url = "https://missing.invalid/${UUID.randomUUID()}"
        val book = Book(bookUrl = url, origin = "https://missing.invalid", name = "缓存测试")
        val chapter = BookChapter(bookUrl = url, url = "$url/1", title = "第一章")
        appDb.bookDao.insert(book)
        try {
            appDb.bookChapterDao.insert(chapter)
            BookHelp.saveText(book, chapter, "已缓存的正文")
            assertEquals("已缓存的正文", LegadoEngine.getContentAt(book, 0))
        } finally {
            BookHelp.delContent(book, chapter)
            appDb.bookDao.delete(book)
        }
    }

    @Test
    fun savingCheckTimeDoesNotReenableADisabledSource() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.bookSourceDao
            val url = "https://fixture.invalid"
            dao.insert(BookSource(bookSourceUrl = url, bookSourceName = "测试书源", enabled = true))
            val checkedSource = dao.getByUrls(listOf(url)).single()
            dao.setEnabled(listOf(url), false)
            dao.updateRespondTime(checkedSource.bookSourceUrl, 250L)

            val row = dao.observeSummaries().first().single()
            assertFalse(row.enabled)
            assertEquals(250L, row.respondTime)
            assertFalse(dao.getByUrls(listOf(url)).single().enabled)
        } finally {
            db.close()
        }
    }

    @Test
    fun legacyTxtBuildsAnIndexAndReopensWithLazyChapterContent() = runBlocking {
        val file = File.createTempFile("legacy-reader-", ".txt", context.cacheDir)
        val index = TxtImporter.indexFile(file)
        try {
            file.writeText("第一章\n" + "这是第一章的正文。".repeat(140) + "\n第二章\n这是第二章的正文。")
            assertFalse(index.exists())
            val imported = TxtImporter.toReaderBook("local_test", "旧书", file)
            assertTrue(index.isFile)
            assertTrue(imported.chapters.all { it.text.isEmpty() })
            val reopened = TxtImporter.toReaderBook("local_test", "旧书", file)
            assertTrue(reopened.isImported)
            assertEquals(imported.chapters, reopened.chapters)
            assertTrue(reopened.localContentLoader!!.invoke(reopened.chapters.lastIndex).contains("这是第二章的正文。"))
        } finally {
            file.delete()
            index.delete()
        }
    }
}
