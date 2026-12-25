package com.huqp.read.reader.library

import android.util.Log
import com.huqp.read.reader.model.BookFormat
import com.huqp.read.reader.model.Chapter
import com.huqp.read.reader.model.ReaderBook
import com.huqp.read.reader.prefs.ReaderPreferences
import com.huqp.read.reader.prefs.ReadingProgress
import io.legado.app.LegadoEngine
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.SearchBook
import io.legado.app.help.book.isImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * 在线书库桥：引擎（:engine 的 Room/WebBook）↔ myRead 阅读器模型。
 *
 * 书目与目录持久化在引擎的 legado.db，正文按章经引擎拉取（自带引擎缓存）；
 * 阅读进度仍走 myRead 自己的 DataStore（与本地 TXT 同一套），id 约定 "online:<bookUrl>"。
 */
object OnlineLibrary {

    private const val ID_PREFIX = "online:"
    private val sourceSwitchMutex = Mutex()

    fun bookIdOf(bookUrl: String): String = ID_PREFIX + bookUrl

    fun bookUrlOf(bookId: String): String = bookId.removePrefix(ID_PREFIX)

    fun isOnlineId(id: String): Boolean = id.startsWith(ID_PREFIX)

    internal data class SourceSwitchContext(
        val book: Book,
        val chapterIndex: Int?,
        val chapterTitle: String?,
    ) {
        val sourceName: String get() = book.originName.ifBlank { book.origin }
    }

    internal suspend fun canSwitchSource(bookId: String): Boolean = withContext(Dispatchers.IO) {
        isOnlineId(bookId) && LegadoEngine.canSwitchSource(bookUrlOf(bookId))
    }

    internal suspend fun getSourceSwitchContext(
        bookId: String,
        activeChapterIndex: Int?,
        activeChapterTitle: String?,
        prefs: ReaderPreferences,
    ): SourceSwitchContext = withContext(Dispatchers.IO) {
        val bookUrl = bookUrlOf(bookId)
        val book = LegadoEngine.getBook(bookUrl) ?: error("书籍记录已变化，请重新打开")
        val chapterIndex = activeChapterIndex ?: prefs.progress(bookId).first()?.chapterIndex
        val chapterTitle = activeChapterTitle?.takeIf { it.isNotBlank() }
            ?: chapterIndex?.let { index ->
                LegadoEngine.getLocalChapters(book).firstOrNull { it.index == index }?.title
                    ?: book.durChapterTitle?.takeIf { book.durChapterIndex == index }
            }
        SourceSwitchContext(book, chapterIndex, chapterTitle)
    }

    internal suspend fun switchSource(
        context: SourceSwitchContext,
        target: LegadoEngine.SourceSwitchTarget,
        chapterIndex: Int,
        content: String,
        prefs: ReaderPreferences,
    ): String = withContext(Dispatchers.IO) {
        sourceSwitchMutex.withLock {
            recoverPendingSwitch(prefs)
            currentCoroutineContext().ensureActive()
            val switchedAt = System.currentTimeMillis()
            val newId = bookIdOf(target.bookUrl)
            val progress = if (context.chapterIndex != null) {
                ReadingProgress(
                    chapterIndex = chapterIndex,
                    pageIndex = 0,
                    fraction = chapterIndex.toFloat() / target.chapterCount,
                    updatedAt = switchedAt,
                    chapterCount = target.chapterCount,
                )
            } else null
            val pending = ReaderPreferences.PendingSourceSwitch(
                bookIdOf(context.book.bookUrl), newId, switchedAt, progress,
            )
            withContext(NonCancellable) {
                prefs.stageSourceSwitch(pending)
                try {
                    LegadoEngine.commitSourceSwitch(target, chapterIndex, content, switchedAt)
                } catch (e: Exception) {
                    finishSourceSwitch(prefs, pending, committed = false)
                    throw e
                }
                finishSourceSwitch(prefs, pending, committed = true)
            }
            newId
        }
    }

    internal suspend fun recoverSourceSwitch(prefs: ReaderPreferences) = withContext(Dispatchers.IO) {
        sourceSwitchMutex.withLock { recoverPendingSwitch(prefs) }
    }

    private suspend fun recoverPendingSwitch(prefs: ReaderPreferences) {
        val pending = prefs.pendingSourceSwitch() ?: return
        val target = LegadoEngine.getBook(bookUrlOf(pending.newId))
        val committed = target?.durChapterTime == pending.switchedAt &&
            LegadoEngine.getBook(bookUrlOf(pending.oldId)) == null
        prefs.finishSourceSwitch(pending, committed)
    }

    private suspend fun finishSourceSwitch(
        prefs: ReaderPreferences,
        pending: ReaderPreferences.PendingSourceSwitch,
        committed: Boolean,
    ) {
        try {
            prefs.finishSourceSwitch(pending, committed)
        } catch (e: IOException) {
            Log.w("OnlineLibrary", "换源进度将在下次启动时恢复", e)
        }
    }

    /** 书架上的在线书（轻量：无目录，网络封面，点击进详情再懒装载） */
    suspend fun listShelf(): List<ReaderBook> = withContext(Dispatchers.IO) {
        val imageOrigins = LegadoEngine.getImageSourceUrls()
        LegadoEngine.getShelfBooks().map { it.toShelfBook(isComic = it.isImage || it.origin in imageOrigins) }
    }

    /** 入架结果：[bookId] 是书架上的那条；[switchedFromId] 非空表示发生了换源 */
    data class AddResult(
        val bookId: String,
        val switchedFromId: String? = null,
        val switchedFromOrigin: String? = null,
    )

    /**
     * 搜索结果落库进书架，返回 bookId 供路由定位。
     *
     * 已有的在线小说沿用当前书源。旧版隐式换源的其他书籍仍迁移阅读进度。
     */
    suspend fun addToShelf(searchBook: SearchBook, prefs: ReaderPreferences): AddResult =
        withContext(Dispatchers.IO) {
            val result = LegadoEngine.addSearchBookToShelf(searchBook)
            val newId = bookIdOf(result.bookUrl)
            val oldBookUrl = result.replacedBookUrl
            if (oldBookUrl != null) {
                val oldId = bookIdOf(oldBookUrl)
                prefs.progress(oldId).first()?.let { prefs.saveProgress(newId, it) }
                prefs.clearProgress(oldId)
            }
            AddResult(
                bookId = newId,
                switchedFromId = oldBookUrl?.let { bookIdOf(it) },
                switchedFromOrigin = result.replacedOriginName,
            )
        }

    /** 这本书现在是否在书架上（本地导入的书本来就在书架，恒 true） */
    suspend fun isOnShelf(bookId: String): Boolean = withContext(Dispatchers.IO) {
        if (isOnlineId(bookId)) LegadoEngine.isOnShelf(bookUrlOf(bookId)) else true
    }

    /** 确保阅读历史中的在线书在库里有记录（若曾移出书架但搜索缓存仍在，按 onShelf=false 恢复） */
    suspend fun ensureAvailable(bookId: String): Boolean = withContext(Dispatchers.IO) {
        if (!isOnlineId(bookId)) return@withContext true
        val bookUrl = bookUrlOf(bookId)
        if (LegadoEngine.getBook(bookUrl) != null) return@withContext true
        val cached = LegadoEngine.getCachedSearchBook(bookUrl) ?: return@withContext false
        LegadoEngine.addSearchBookToShelf(cached, onShelf = false).bookUrl == bookUrl
    }

    /**
     * 阅读器里「加入书架」：把当前正在读的书补回书架。
     *
     * 书本身通常已经在库里（只是 onShelf = false），直接置位即可；
     * 万一记录被换源/删除带走了，就用搜索缓存里的字段重建；缓存也没了才返回 false。
     */
    suspend fun addToShelfFromReader(bookId: String): Boolean = withContext(Dispatchers.IO) {
        if (!isOnlineId(bookId)) return@withContext true
        val bookUrl = bookUrlOf(bookId)
        if (LegadoEngine.setBookOnShelf(bookUrl, true)) return@withContext true
        val cached = LegadoEngine.getCachedSearchBook(bookUrl) ?: return@withContext false
        val result = LegadoEngine.addSearchBookToShelf(cached, onShelf = true)
        result.bookUrl == bookUrl
    }

    /**
     * 完整装载（详情/阅读器入口）：
     * - 首次打开：拉在线详情 + 全量目录（引擎内落库）
     * - 再次打开：直接用 Room 缓存目录（离线可进，秒开）
     * 返回带按章懒加载器的 ReaderBook。
     */
    suspend fun load(bookId: String): ReaderBook? = withContext(Dispatchers.IO) {
        val bookUrl = bookUrlOf(bookId)
        var book = LegadoEngine.getBook(bookUrl) ?: return@withContext null
        if (LegadoEngine.getChapterCount(bookUrl) <= 0) {
            book = LegadoEngine.getBookInfo(book, existingOnly = true)
            LegadoEngine.getChapterList(book, existingOnly = true)
        }
        val chapterEntities = LegadoEngine.getLocalChapters(book)
        val theBook = book
        // 图片书（漫画）走另一套正文形态：正文是图片地址列表，不走文字分页
        val isComic = runCatching { LegadoEngine.isImageBook(bookUrl) }.getOrDefault(false)
        ReaderBook(
            id = bookId,
            title = theBook.name.cleanTitle(),
            author = theBook.author.cleanTitle(),
            cover = 0,
            intro = theBook.intro ?: "",
            chapters = chapterEntities
                .sortedBy { it.index }
                .map { Chapter(index = it.index, title = it.title, text = "") },
            coverUrl = theBook.customCoverUrl ?: theBook.coverUrl,
            contentLoader = if (isComic) null else { index ->
                LegadoEngine.getContentAt(theBook, index)
            },
            latestChapterTitle = theBook.latestChapterTitle,
            latestChapterTime = theBook.latestChapterTime,
            lastCheckTime = theBook.lastCheckTime,
            totalChapterCount = theBook.totalChapterNum,
            newChapterCount = theBook.lastCheckCount,
            format = if (isComic) BookFormat.Comic else BookFormat.Text,
            comicLoader = if (isComic) { index ->
                // 章节解析后由阅读器按当前页滑动窗口有序预载，避免未渲染第 1 页前就并发抢带宽
                LegadoEngine.getComicChapter(bookUrl, index, prefetch = false)
            } else {
                null
            },
            comicPageLoader = if (isComic) { pageUrl ->
                LegadoEngine.fetchComicPage(bookUrl, pageUrl)
            } else {
                null
            },
            comicPrefetcher = if (isComic) { urls ->
                LegadoEngine.prefetchComicPages(bookUrl, urls)
            } else {
                null
            },
            onComicPrefetchCancel = if (isComic) {
                { LegadoEngine.cancelComicPrefetch() }
            } else {
                null
            },
            canSwitchSource = LegadoEngine.canSwitchSource(bookUrl),
            originName = theBook.originName.takeIf { it.isNotBlank() },
        )
    }

    /** 在线书更新检查结果（书架角标 / 详情页"更新至…"） */
    data class UpdateState(
        val bookId: String,
        val newChapterCount: Int,
        val totalChapterCount: Int,
        val latestChapterTitle: String?,
        val latestChapterTime: Long,
        val checkTime: Long,
        val previousChapterCount: Int = 0,
    )

    /**
     * 检查单本在线书的书源目录是否有新章节。
     * 拉目录失败返回 null（书架静默跳过），成功时新目录已落库。
     */
    suspend fun checkUpdate(bookId: String): UpdateState? = withContext(Dispatchers.IO) {
        LegadoEngine.checkBookUpdate(bookUrlOf(bookId))?.let {
            UpdateState(
                bookId = bookId,
                newChapterCount = it.newChapterCount,
                totalChapterCount = it.chapterCount,
                latestChapterTitle = it.latestChapterTitle,
                latestChapterTime = it.latestChapterTime,
                checkTime = it.checkTime,
                previousChapterCount = it.previousChapterCount,
            )
        }
    }

    /**
     * 批量检查（书架"检查更新"）：并发度默认 2，避免同时打爆书源；
     * 单本失败不影响其它书。返回成功检查的结果。
     */
    suspend fun checkUpdates(bookIds: List<String>, concurrency: Int = 2): List<UpdateState> =
        withContext(Dispatchers.IO) {
            if (bookIds.isEmpty()) return@withContext emptyList()
            val semaphore = Semaphore(concurrency.coerceAtLeast(1))
            coroutineScope {
                bookIds.map { id ->
                    async {
                        semaphore.withPermit {
                            runCatching { checkUpdate(id) }.getOrNull()
                        }
                    }
                }.awaitAll().filterNotNull()
            }
        }

    /** 用户已看过更新（进入阅读器）：清掉书架角标 */
    suspend fun markUpdateSeen(bookId: String) = withContext(Dispatchers.IO) {
        LegadoEngine.markUpdateSeen(bookUrlOf(bookId))
    }

    /**
     * 移出书架（书目 + 引擎缓存目录 + 同书多源的历史残留）。
     * 返回被删掉的 bookId 列表，调用方逐个清阅读进度。
     */
    suspend fun remove(bookId: String): List<String> = withContext(Dispatchers.IO) {
        LegadoEngine.removeBook(bookUrlOf(bookId)).map { bookIdOf(it) }
    }

    private fun String.cleanTitle(): String =
        substringBefore('\n').substringBefore('\r').trim()

    private fun io.legado.app.data.entities.Book.toShelfBook(isComic: Boolean = isImage) = ReaderBook(
        id = bookIdOf(bookUrl),
        title = name.cleanTitle(),
        author = author.cleanTitle(),
        cover = 0,
        intro = intro ?: "",
        chapters = emptyList(),
        coverUrl = customCoverUrl ?: coverUrl,
        latestChapterTitle = latestChapterTitle,
        latestChapterTime = latestChapterTime,
        lastCheckTime = lastCheckTime,
        totalChapterCount = totalChapterNum,
        newChapterCount = lastCheckCount,
        format = if (isComic) BookFormat.Comic else BookFormat.Text,
        originName = originName.takeIf { it.isNotBlank() },
    )
}
