package com.huqp.read.bookshelf

import com.huqp.read.reader.model.ContentChannel
import io.legado.app.LegadoEngine
import io.legado.app.constant.BookType
import io.legado.app.data.entities.SearchBook
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookSearchStateTest {
    @Test
    fun delayedResultsAndCompletionFromPreviousSearchAreIgnored() = runBlocking {
        val state = BookSearchState()
        val firstStarted = CompletableDeferred<Unit>()
        val firstMayFinish = CompletableDeferred<Unit>()
        val firstPublished = CompletableDeferred<Unit>()
        val secondPublished = CompletableDeferred<Unit>()
        val secondMayFinish = CompletableDeferred<Unit>()
        val first = SearchBook(bookUrl = "first")
        val second = SearchBook(bookUrl = "second")
        state.search(this, "first") { _, publish ->
            withContext(NonCancellable) {
                firstStarted.complete(Unit)
                firstMayFinish.await()
                publish(listOf(first))
                firstPublished.complete(Unit)
                listOf(first)
            }
        }
        firstStarted.await()
        state.search(this, "second") { _, publish ->
            publish(listOf(second))
            secondPublished.complete(Unit)
            secondMayFinish.await()
            listOf(second)
        }
        secondPublished.await()
        firstMayFinish.complete(Unit)
        firstPublished.await()
        yield()
        try {
            assertEquals(listOf(second), state.results)
            assertTrue(state.busy)
        } finally {
            secondMayFinish.complete(Unit)
        }
        yield()
        assertEquals(listOf(second), state.results)
        assertFalse(state.busy)
    }

    @Test
    fun openingDifferentChannelsIsolatesQueriesAndResults() = runBlocking {
        val state = BookSearchState()
        val novelBook = SearchBook(bookUrl = "novel-1", name = "诡秘之主", author = "乌贼", type = BookType.text)
        val comicBook = SearchBook(bookUrl = "comic-1", name = "一人之下", author = "米二", type = BookType.image)

        state.open(ContentChannel.Novel)
        state.query = "诡秘之主"
        state.search(this, "诡秘之主") { _, _ -> listOf(novelBook) }
        yield()
        assertEquals(listOf(novelBook), state.results)

        // 从漫画入口打开搜索：自动切到漫画态，不带入小说搜索结果
        state.open(ContentChannel.Comic)
        assertEquals(ContentChannel.Comic, state.channel)
        assertEquals("", state.query)
        assertTrue(state.results.isEmpty())

        state.query = "一人之下"
        state.search(this, "一人之下") { _, _ -> listOf(comicBook) }
        yield()
        assertEquals(listOf(comicBook), state.results)

        // 切回小说入口打开搜索：恢复上次小说搜索词和结果
        state.open(ContentChannel.Novel)
        assertEquals(ContentChannel.Novel, state.channel)
        assertEquals("诡秘之主", state.query)
        assertEquals(listOf(novelBook), state.results)
    }

    @Test
    fun switchingChannelInSearchCarriesQueryAndIgnoresStaleCallbacks() = runBlocking {
        val state = BookSearchState()
        val novelStarted = CompletableDeferred<Unit>()
        val novelMayFinish = CompletableDeferred<Unit>()
        val novelBook = SearchBook(bookUrl = "novel-1", name = "诡秘之主", type = BookType.text)

        state.open(ContentChannel.Novel)
        state.query = "诡秘之主"
        state.search(this, "诡秘之主") { _, publish ->
            withContext(NonCancellable) {
                novelStarted.complete(Unit)
                novelMayFinish.await()
                publish(listOf(novelBook))
                listOf(novelBook)
            }
        }
        novelStarted.await()

        val shouldResearch = state.switchChannel(ContentChannel.Comic)
        assertTrue(shouldResearch)
        assertEquals(ContentChannel.Comic, state.channel)
        assertEquals("诡秘之主", state.query)
        assertTrue(state.results.isEmpty())
        assertFalse(state.busy)

        // 旧小说搜索回调晚到后必须被丢弃，不能污染漫画结果
        novelMayFinish.complete(Unit)
        yield()
        assertTrue(state.results.isEmpty())
        assertFalse(state.busy)
    }

    @Test
    fun sameTitleNovelAndComicProduceDistinctSearchMergeKeys() {
        val novel = SearchBook(bookUrl = "n1", name = "诡秘之主", author = "爱潜水的乌贼", type = BookType.text)
        val comic = SearchBook(bookUrl = "c1", name = "诡秘之主", author = "爱潜水的乌贼", type = BookType.image)
        val novelDup = SearchBook(bookUrl = "n2", name = "诡秘之主\n第10章", author = "爱潜水的乌贼 ", type = BookType.text)

        assertNotEquals(LegadoEngine.searchMergeKey(novel), LegadoEngine.searchMergeKey(comic))
        assertEquals(LegadoEngine.searchMergeKey(novel), LegadoEngine.searchMergeKey(novelDup))
    }
}
