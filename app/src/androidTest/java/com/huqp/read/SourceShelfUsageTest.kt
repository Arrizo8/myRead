package com.huqp.read

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.huqp.read.source.SourceBooksSheet
import com.huqp.read.ui.theme.MYReadTheme
import io.legado.app.constant.BookType
import io.legado.app.data.AppDatabase
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.ShelfBookRef
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SourceShelfUsageTest {
    @get:Rule
    val compose = createComposeRule()

    private val first = "https://one.invalid"
    private val second = "https://two.invalid"

    @Test
    fun shelfRefsFollowCurrentOriginAndShelfMembership() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val dao = db.bookDao
        val snapshots = Channel<List<ShelfBookRef>>(Channel.CONFLATED)
        val observer = launch {
            dao.observeShelfBookRefs().distinctUntilChanged().collect { snapshots.send(it) }
        }
        suspend fun next() = withTimeout(10_000) { snapshots.receive() }
        try {
            assertTrue(next().isEmpty())
            db.bookSourceDao.insert(
                BookSource(bookSourceUrl = first, bookSourceName = "青山书院", enabled = false),
                BookSource(bookSourceUrl = second, bookSourceName = "云帆阅读"),
            )
            val novel = Book(
                bookUrl = "$first/story", origin = first, name = "青山故事", author = "甲",
                coverUrl = "original", customCoverUrl = "custom", durChapterTime = 20L,
                canUpdate = false,
            )
            val comic = Book(
                bookUrl = "$first/comic", origin = first, name = "海上漫游", author = "乙",
                type = BookType.image, coverUrl = "default", customCoverUrl = "", durChapterTime = 10L,
            )
            dao.insert(
                novel,
                comic,
                Book(bookUrl = "$first/preview", origin = first, name = "尚未入架", onShelf = false),
                Book(bookUrl = "file:///local.txt", origin = first, name = "本地书", type = BookType.local or BookType.text),
            )
            val initial = next()
            assertEquals(
                listOf(
                    ShelfBookRef(novel.bookUrl, first, novel.name, novel.author, "custom"),
                    ShelfBookRef(comic.bookUrl, first, comic.name, comic.author, "default"),
                ),
                initial,
            )

            val switched = novel.copy(origin = second, bookUrl = "$second/story")
            db.runInTransaction {
                dao.delete(novel)
                dao.insert(switched)
            }
            assertEquals(
                mapOf(first to listOf(comic.bookUrl), second to listOf(switched.bookUrl)),
                next().groupBy({ it.sourceUrl }, { it.bookUrl }),
            )
            dao.update(comic.copy(onShelf = false))
            assertEquals(second, next().single().sourceUrl)
            dao.delete(switched)
            assertTrue(next().isEmpty())
        } finally {
            observer.cancelAndJoin()
            db.close()
        }
    }

    @Test
    fun sourceSheetShowsAssociatedTitlesAndDismisses() {
        val books = listOf(
            ShelfBookRef("$first/a", first, "青山故事", "甲", null),
            ShelfBookRef("$first/b", first, "海上漫游", "乙", null),
        )
        val open = mutableStateOf(true)
        compose.setContent {
            MYReadTheme {
                if (open.value) {
                    SourceBooksSheet("青山书院", books) { open.value = false }
                }
            }
        }
        compose.onNodeWithText("青山书院").assertIsDisplayed()
        compose.onNodeWithText("2 本书", substring = true).assertIsDisplayed()
        books.forEach { compose.onNodeWithText(it.title).assertIsDisplayed() }
        compose.onNodeWithContentDescription("关闭书单").performClick()
        compose.onNodeWithText("青山书院").assertDoesNotExist()
    }
}
