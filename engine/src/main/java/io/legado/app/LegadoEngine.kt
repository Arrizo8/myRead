package io.legado.app

import android.content.Context
import io.legado.app.constant.BookSourceType
import io.legado.app.constant.BookType
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.BookSourceSummary
import io.legado.app.data.entities.SearchBook
import io.legado.app.data.entities.ShelfBookRef
import io.legado.app.help.DefaultData
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.isAudio
import io.legado.app.help.book.isImage
import io.legado.app.help.book.isLocal
import io.legado.app.help.book.isType
import io.legado.app.help.book.isWebFile
import io.legado.app.model.comic.ComicChapter
import io.legado.app.model.comic.ComicContentParser
import io.legado.app.model.comic.ComicImageScheduler
import io.legado.app.model.comic.ComicPage
import io.legado.app.help.config.AppConfig
import io.legado.app.help.http.newCallStrResponse
import io.legado.app.help.http.okHttpClient
import io.legado.app.help.source.SourceHelp
import io.legado.app.model.Debug
import io.legado.app.model.SourceCheck
import io.legado.app.model.webBook.WebBook
import io.legado.app.ui.book.search.SearchScope
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonArray
import io.legado.app.utils.fromJsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import splitties.init.AppContextHolder
import splitties.init.appCtx
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.atomic.AtomicLong

/**
 * 书源引擎对外门面：myRead 本体只与此对象交互（A4 定案）。
 *
 * 阅读主链路：init -> (导入书源) -> searchBook -> getBookInfo -> getChapterList -> getContent。
 * 返回值使用引擎实体（Book/BookChapter/SearchBook），由调用方映射到 myRead 阅读器模型。
 */
object LegadoEngine {

    /** 单个书源搜索超时：与 legado classic SearchModel 的 .timeout(30000L) 一致，防止慢源拖长整次搜索 */
    private const val SEARCH_SOURCE_TIMEOUT_MS: Long = 30_000L

    @Volatile
    private var initialized = false

    /**
     * 必须在 Application/使用前调用一次：填充全局 appContext 并按版本号导入默认数据。
     */
    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            AppContextHolder.ctx = context.applicationContext
            initialized = true
            DefaultData.upVersion()
            // 清洗历史数据：书名里被书源塞进的 "\n第N章 …"（否则同书会被判成两本）。
            // Room 不允许主线程访问，丢到 IO 作用域里做，失败也不影响启动。
            comicPrefetchScope.launch {
                runCatching {
                    appDb.bookDao.trimNewlineInName()
                    appDb.bookDao.trimNewlineInAuthor()
                }
            }
            // 恢复上次的书源校验结论（跨重启可见，不必每次重跑）
            runCatching { SourceCheck.restore() }
        }
    }

    private fun checkInit() {
        check(initialized) { "LegadoEngine.init(context) 未调用" }
    }

    // ===== 阅读主链路 =====

    /**
     * 多源聚合搜索（流式）：并发搜索全部启用书源（并发度 = 源内线程数配置），
     * 按 书名+作者 去重合并（保留首个命中，缺失字段由后命中者补齐，多源命中的书记录全部来源）。
     * 哪个源先出结果，就把当前合并快照回调给 [onSourceResult]，界面无需等全部源搜完；
     * 快照与最终结果都按「与关键词的相关度」排序（[sortByRelevance]），
     * 即最相关的书在最上面，而不是按书源分组/按源完成顺序排列。
     * [page] 遵循 legado 书源约定从 1 开始；书源规则里的 {{page}} 均按 1 起始拼接，
     * 传 0 会导致请求命中不存在的分页地址（书源普遍 404）。
     *
     * 全链路（书源 DB 查询 / AnalyzeUrl 规则 JS / 响应解码 / BookList 解析）都在 IO 执行：
     * 书源 JS 的 ajax 是 runBlocking 阻塞实现，若跑在主线程会直接 ANR（2026-11-17 trace 实证）。
     * 单源 30 秒超时：慢源/挂死源记一条日志后跳过，不再拖长整次搜索。
     */
    suspend fun searchBook(
        key: String,
        page: Int = 1,
        sourceType: Int? = null,
        onSourceResult: suspend (List<SearchBook>) -> Unit = {},
    ): List<SearchBook> = withContext(Dispatchers.IO) {
        checkInit()
        if (key.isBlank()) return@withContext emptyList()
        val query = key.trim()
        val sources = SearchScope("").getBookSources().let { list ->
            if (sourceType == null) list else list.filter { it.bookSourceType == sourceType }
        }
        if (sources.isEmpty()) return@withContext emptyList()
        val mergeMutex = Mutex()
        val merged = linkedMapOf<String, SearchBook>()
        searchSources(sources, query, page) { _, items ->
            mergeMutex.withLock {
                mergeInto(merged, items)
                onSourceResult(sortByRelevance(merged.values.map { book ->
                    book.copy().also {
                        it.infoHtml = book.infoHtml
                        it.tocHtml = book.tocHtml
                        it.origins.addAll(book.origins)
                    }
                }, query))
            }
        }
        sortByRelevance(merged.values.toList(), query)
    }

    private suspend fun searchSources(
        sources: List<BookSource>,
        query: String,
        page: Int,
        onResult: suspend (BookSource, List<SearchBook>) -> Unit,
    ) {
        val semaphore = Semaphore(maxOf(AppConfig.threadCount, 1))
        coroutineScope {
            sources.map { source ->
                async {
                    semaphore.withPermit {
                        runCatching {
                            withTimeout(SEARCH_SOURCE_TIMEOUT_MS) {
                                WebBook.searchBookAwait(source, query, page)
                            }
                        }
                            .onFailure { e ->
                                // 页面销毁/发起新搜索会把这次搜索取消：不算「搜索出错」
                                if (e is CancellationException && e !is TimeoutCancellationException) {
                                    throw e
                                }
                                val msg = if (e is TimeoutCancellationException) {
                                    "搜索超时(${SEARCH_SOURCE_TIMEOUT_MS / 1000}秒)"
                                } else {
                                    "搜索出错:${e.localizedMessage}"
                                }
                                Debug.log(source.bookSourceUrl, msg)
                            }
                            .getOrNull()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { onResult(source, it) }
                    }
                }
            }.awaitAll()
        }
    }

    /**
     * 把一个源的结果并进已合并结果（保留首个命中，缺失字段由后命中者补齐）。
     * 去重键包含内容形态（小说 / 漫画 / 音频 / 文件），避免同名漫改互相合并吞掉。
     */
    private fun mergeInto(merged: LinkedHashMap<String, SearchBook>, items: List<SearchBook>) {
        items.forEach { book ->
            val key = searchMergeKey(book)
            val first = merged[key]
            if (first == null) {
                merged[key] = book
            } else {
                // 同一本书被多个书源命中：记住全部来源，既是去重依据也用于相关度加权
                first.addOrigin(book.origin)
                if (first.coverUrl.isNullOrBlank()) first.coverUrl = book.coverUrl
                if (first.intro.isNullOrBlank()) first.intro = book.intro
                if (first.latestChapterTitle.isNullOrBlank()) {
                    first.latestChapterTitle = book.latestChapterTitle
                }
                if (first.kind.isNullOrBlank()) first.kind = book.kind
                if (first.wordCount.isNullOrBlank()) first.wordCount = book.wordCount
            }
        }
    }

    /** 搜索结果合并去重键：区分内容形态，防止同名小说与漫改漫画互相覆盖 */
    fun searchMergeKey(book: SearchBook): String =
        "${formatBucket(book.type)}::${book.name.normalizeBookText()}::${book.author.normalizeBookText()}"

    private fun formatBucket(type: Int): Int = when {
        (type and BookType.image) != 0 -> BookType.image
        (type and BookType.audio) != 0 -> BookType.audio
        (type and BookType.webFile) != 0 -> BookType.webFile
        else -> BookType.text
    }

    private fun bookFormatBucket(book: Book): Int = when {
        book.isImage -> BookType.image
        book.isAudio -> BookType.audio
        book.isWebFile -> BookType.webFile
        else -> when (appDb.bookSourceDao.getBookSource(book.origin)?.bookSourceType) {
            BookSourceType.image -> BookType.image
            BookSourceType.audio -> BookType.audio
            BookSourceType.file -> BookType.webFile
            else -> BookType.text
        }
    }

    /**
     * 按「与搜索词的相关度」排序，最相关在最上。
     *
     * 旧实现直接按书源完成顺序上屏，界面上就是一整个书源的结果连着出现，看起来像按书源分组。
     * 这里按命中强度分层（高→低）：书名完全相等 > 作者完全相等 > 书名前缀 > 书名包含
     * > 作者前缀 > 作者包含 > 仅部分字符命中；同层内多书源命中的书略加权（更可能是真书），
     * 再按书名长度/字典序兜底，保证顺序确定（Kotlin sortedWith 稳定，同分保持到达顺序）。
     */
    private fun sortByRelevance(books: List<SearchBook>, key: String): List<SearchBook> {
        if (books.size < 2) return books
        return books.sortedWith(
            compareByDescending<SearchBook> { relevanceScore(it, key) }
                .thenBy { it.name.length }
                .thenBy { it.name }
                .thenBy { it.author }
        )
    }

    /** 相关度打分（越大越相关），[key] 已 trim 且非空 */
    private fun relevanceScore(book: SearchBook, key: String): Int {
        val name = book.name.trim()
        val author = book.author.trim()
        val exactName = name.equals(key, ignoreCase = true)
        var score = when {
            exactName -> 1000
            author.equals(key, ignoreCase = true) -> 900
            name.startsWith(key, ignoreCase = true) -> 820
            name.contains(key, ignoreCase = true) -> 640
            author.startsWith(key, ignoreCase = true) -> 520
            author.contains(key, ignoreCase = true) -> 380
            else -> 0
        }
        if (score == 0) {
            // 兜底：书源返回的模糊结果（如搜「神通者」带出的「龙者」「神魂至尊」），
            // 按 关键词字符覆盖率 + 书名/作者开头连续命中 给分：
            // 覆盖越多、越靠开头命中越靠前，但仍低于「书名包含」整词命中的一档
            val text = name + author
            val covered = key.count { c -> text.contains(c, ignoreCase = true) }
            val namePrefix = name.commonPrefixWith(key, ignoreCase = true).length
            val authorPrefix = author.commonPrefixWith(key, ignoreCase = true).length
            score = covered * 200 / key.length + namePrefix * 40 + authorPrefix * 20
        } else if (!exactName) {
            // 同档微调（0~40，不足以跨越档位）：书名里关键词出现得越靠前越相关
            val index = name.indexOf(key, ignoreCase = true)
            if (index >= 0) {
                score += (name.length - index) * 40 / name.length.coerceAtLeast(1)
            }
        }
        // 多书源命中少量加分（最多 5 个源），只做同层微调，不改变命中层级
        score += book.origins.size.coerceAtMost(5) * 6
        return score
    }

    /**
     * 拉取在线书籍详情（简介/封面/目录入口等），原地完善 [book] 并返回。
     * 结果落库（bookUrl 主键 upsert），供再次打开时秒开。
     */
    suspend fun getBookInfo(book: Book, existingOnly: Boolean = false): Book {
        checkInit()
        val source = getSource(book.origin)
        val fresh = WebBook.getBookInfoAwait(source, book)
        appDb.runInTransaction {
            if (existingOnly) fresh.onShelf = requireCurrentBook(book).onShelf
            fresh.save()
        }
        return fresh
    }

    /**
     * 拉取全量目录（含卷），失败抛异常。
     * 目录落库（A4 契约「引擎内落库」）：getLocalChapters / getContentAt 均从 Room 读取。
     */
    suspend fun getChapterList(book: Book, existingOnly: Boolean = false): List<BookChapter> {
        checkInit()
        val source = getSource(book.origin)
        val chapters = WebBook.getChapterListAwait(source, book).getOrThrow()
        appDb.runInTransaction {
            if (existingOnly) book.onShelf = requireCurrentBook(book).onShelf
            book.save()
            replaceChapters(book.bookUrl, chapters)
        }
        return chapters
    }

    private fun replaceChapters(bookUrl: String, chapters: List<BookChapter>) {
        appDb.bookChapterDao.delByBook(bookUrl)
        appDb.bookChapterDao.insert(*chapters.toTypedArray())
    }

    private fun requireCurrentBook(book: Book): Book =
        appDb.bookDao.getBook(book.bookUrl)?.takeIf {
            it.origin == book.origin && it.durChapterTime == book.durChapterTime
        }
            ?: error("书籍记录已变化，请重新打开")

    /**
     * 拉取单章正文；[nextChapterUrl] 用于正文翻页衔接，[needSave] 控制是否写入缓存目录。
     */
    suspend fun getContent(
        book: Book,
        chapter: BookChapter,
        nextChapterUrl: String? = null,
        needSave: Boolean = true
    ): String {
        checkInit()
        val source = getSource(book.origin)
        return WebBook.getContentAwait(source, book, chapter, nextChapterUrl, needSave)
    }

    private fun getSource(origin: String): BookSource {
        return appDb.bookSourceDao.getBookSource(origin)
            ?: throw IllegalStateException("书源不存在或已删除: $origin")
    }

    // ===== 书源管理（B 段 SourceScreen 使用） =====

    fun getEnabledSources(): List<BookSource> {
        checkInit()
        return appDb.bookSourceDao.allEnabled
    }

    fun searchSources(key: String): List<BookSource> {
        checkInit()
        return appDb.bookSourceDao.search(key)
    }

    fun getSourceCount(): Int {
        checkInit()
        return appDb.bookSourceDao.allCount()
    }

    /**
     * 导入书源 JSON（支持数组或单个对象），返回成功导入数量。
     */
    fun importSources(jsonText: String): Int {
        checkInit()
        val parsed = runCatching { GSON.fromJsonArray<BookSource>(jsonText).getOrThrow() }
            .getOrElse {
                runCatching { listOf(GSON.fromJsonObject<BookSource>(jsonText).getOrThrow()) }
                    .getOrElse { throw IllegalArgumentException("书源 JSON 解析失败: ${it.localizedMessage}") }
            }
        val valid = parsed.filter { it.bookSourceUrl.isNotBlank() }
        if (valid.isNotEmpty()) {
            SourceHelp.insertBookSource(*valid.toTypedArray())
        }
        return valid.size
    }

    /**
     * 从 URL 下载书源 JSON 并导入，返回成功导入数量。
     */
    suspend fun importSourcesFromUrl(url: String): Int {
        checkInit()
        val text = okHttpClient.newCallStrResponse { this.url(url) }.body
            ?: throw IllegalStateException("下载书源失败: $url")
        return importSources(text)
    }

    fun setSourceEnabled(sourceUrl: String, enabled: Boolean) {
        checkInit()
        appDb.bookSourceDao.enable(sourceUrl, enabled)
    }

    fun observeSourceSummaries(): Flow<List<BookSourceSummary>> {
        checkInit()
        return appDb.bookSourceDao.observeSummaries()
    }

    /** 已停用或校验失效的书源也可能有关联的在架书籍。 */
    fun observeShelfBookRefs(): Flow<List<ShelfBookRef>> {
        checkInit()
        return appDb.bookDao.observeShelfBookRefs().distinctUntilChanged()
    }

    suspend fun setSourcesEnabled(urls: List<String>, enabled: Boolean) = withContext(Dispatchers.IO) {
        checkInit()
        appDb.runInTransaction {
            urls.chunked(900).forEach { appDb.bookSourceDao.setEnabled(it, enabled) }
        }
    }

    fun deleteSources(vararg sourceUrls: String) {
        checkInit()
        sourceUrls.forEach { appDb.bookSourceDao.delete(it) }
    }

    // ===== 书源可用性校验（搜索 → 详情 → 目录 → 正文，四步全过才算可用） =====

    /** sourceUrl → 校验状态（校验中/可用/失效 + 耗时），UI 观察它画行内徽标与进度 */
    val sourceCheckStates: StateFlow<Map<String, SourceCheck.State>>
        get() {
            checkInit()
            return SourceCheck.states
        }

    /** 上次校验用的关键词（默认「我的」），读写都落引擎缓存 */
    var sourceCheckKeyword: String
        get() = SourceCheck.keyword
        set(value) {
            SourceCheck.keyword = value
        }

    /** 按书源类型读取/保存上次校验关键词 */
    fun sourceCheckKeywordFor(sourceType: Int?): String = SourceCheck.keywordFor(sourceType)

    fun setSourceCheckKeywordFor(sourceType: Int?, value: String) {
        SourceCheck.setKeywordFor(sourceType, value)
    }

    /**
     * 校验书源可用性。[sourceUrls] 为空 = 全部启用书源。
     *
     * 单源预算 [timeoutMs] 覆盖四阶段之和；进度通过 [sourceCheckStates] 实时观察。
     * 挂起到全部完成；调用方取消协程即中止（正在校验的源会被恢复成未在跑）。
     */
    suspend fun checkSources(
        sourceUrls: List<String>? = null,
        keyword: String? = null,
        timeoutMs: Long = SourceCheck.DEFAULT_TIMEOUT_MS,
        sourceType: Int? = null,
    ) {
        checkInit()
        SourceCheck.check(sourceUrls, keyword, timeoutMs, sourceType)
    }

    /** 清空全部或指定 URL 集合的校验记录（含持久化），下次进书源页不再显示旧结论 */
    fun clearSourceChecks(urls: Collection<String>? = null) {
        checkInit()
        SourceCheck.clear(urls)
    }

    // ===== 在线书架（B 段书架并列使用） =====

    /** 书架上的全部在线书（引擎 books 表，不含本地 TXT） */
    fun getShelfBooks(): List<Book> {
        checkInit()
        return appDb.bookDao.webBooks
    }

    fun getBook(bookUrl: String): Book? {
        checkInit()
        return appDb.bookDao.getBook(bookUrl)
    }

    fun getChapterCount(bookUrl: String): Int {
        checkInit()
        return appDb.bookChapterDao.getChapterCount(bookUrl)
    }

    /** 本地（Room）已缓存的目录，不发网络 */
    fun getLocalChapters(book: Book): List<BookChapter> {
        checkInit()
        return appDb.bookChapterDao.getChapterList(book.bookUrl)
    }

    /** 入架结果：[bookUrl] 是最终留在书架上的那条；[replacedBookUrl] 非空表示发生了换源 */
    data class ShelfAddResult(
        val bookUrl: String,
        val replacedBookUrl: String? = null,
        val replacedOriginName: String? = null,
    )

    /**
     * 搜索结果加入书架，书架按「一本书一条」维护：
     *
     * - 同一 bookUrl 已存在：只补齐空字段（封面/简介/最新章节/字数…），**绝不整行覆盖**，
     *   否则会把 totalChapterNum / durChapter* / lastCheckCount 冲成 0
     *   （后果：下次「检查更新」把整本都算成新章节，书架角标全亮）。
     * - 同名同作者的在线小说沿用现有书源，切换由阅读器发起。
     * - 其他类型保留原有的换源逻辑，返回旧 bookUrl 供调用方迁移进度。
     * - 都没有：直接插入。
     */
    fun addSearchBookToShelf(searchBook: SearchBook, onShelf: Boolean = false): ShelfAddResult {
        checkInit()
        val incoming = searchBook.toBook().apply {
            // 有些书源的搜索结果把最新章节塞进了书名（"神通者\n第227章 白玉门户"），
            // 不归一化会导致同书被判成两本、书架多一行，列表里名字也被换行截断
            name = name.normalizeBookText()
            author = author.normalizeBookText()
            this.onShelf = onShelf
        }
        require(incoming.bookUrl.isNotBlank()) { "搜索结果缺少书籍地址，无法加入书架" }

        return appDb.runInTransaction(Callable { addSearchBook(incoming, onShelf) })
    }

    private fun addSearchBook(incoming: Book, onShelf: Boolean): ShelfAddResult {
        val incomingBucket = bookFormatBucket(incoming)
        // 只在同内容形态（小说 vs 漫画）里查同书，避免同名小说与漫改漫画互相顶替
        val sibling = appDb.bookDao
            .listWebBooksByNameAuthor(incoming.name, incoming.author)
            .firstOrNull { bookFormatBucket(it) == incomingBucket }
        // 聚合搜索由响应最快的来源代表。在线小说通过专用入口显式换源。
        if (sibling != null && sibling.bookUrl != incoming.bookUrl &&
            isOnlineNovel(sibling) && isOnlineNovel(incoming)
        ) {
            if (onShelf && !sibling.onShelf) {
                sibling.onShelf = true
                appDb.bookDao.update(sibling)
            }
            return ShelfAddResult(sibling.bookUrl)
        }

        // 1) 同源同一本：合并更新，保住目录统计与阅读位置
        appDb.bookDao.getBook(incoming.bookUrl)?.let { existing ->
            mergeBookInfo(existing, incoming)
            // 只有「加入书架」这个动作为 true；从搜索打开保持原状态
            if (onShelf) existing.onShelf = true
            appDb.bookDao.update(existing)
            return ShelfAddResult(existing.bookUrl)
        }

        // 2) 同一本书在别的书源：换源，不新增第二行
        if (sibling != null) {
            val oldBookUrl = sibling.bookUrl
            val oldOriginName = sibling.originName
            appDb.bookDao.delete(sibling)
            appDb.bookChapterDao.delByBook(oldBookUrl)
            carryOverUserData(from = sibling, to = incoming)
            // 换源不改变「是否在书架」：原来在就还在，原来没加就还没加
            incoming.onShelf = sibling.onShelf || onShelf
            appDb.bookDao.insert(incoming)
            return ShelfAddResult(incoming.bookUrl, oldBookUrl, oldOriginName)
        }

        // 3) 新书
        appDb.bookDao.insert(incoming)
        return ShelfAddResult(incoming.bookUrl)
    }

    /** 设置「是否在书架」（阅读器顶部的「加入书架」走这里，书本身已经在库里） */
    fun setBookOnShelf(bookUrl: String, onShelf: Boolean): Boolean {
        checkInit()
        val book = appDb.bookDao.getBook(bookUrl) ?: return false
        if (book.onShelf != onShelf) {
            book.onShelf = onShelf
            appDb.bookDao.update(book)
        }
        return true
    }

    /** 书名/作者归一化：去掉书源塞进来的换行（及其后的正文/章节名）与多余空白 */
    private fun String.normalizeBookText(): String =
        substringBefore('\n').substringBefore('\r').trim()

    /** 只在目标缺值时用搜索结果补，不覆盖已有值（目录统计/阅读位置相关字段一律不动） */
    private fun mergeBookInfo(target: Book, incoming: Book) {
        if (target.name.isBlank()) target.name = incoming.name
        if (target.author.isBlank()) target.author = incoming.author
        if (target.originName.isBlank()) target.originName = incoming.originName
        if (target.coverUrl.isNullOrBlank()) target.coverUrl = incoming.coverUrl
        if (target.intro.isNullOrBlank()) target.intro = incoming.intro
        if (target.kind.isNullOrBlank()) target.kind = incoming.kind
        if (target.wordCount.isNullOrBlank()) target.wordCount = incoming.wordCount
        if (target.latestChapterTitle.isNullOrBlank()) {
            target.latestChapterTitle = incoming.latestChapterTitle
        }
        if (target.tocUrl.isBlank()) target.tocUrl = incoming.tocUrl
        if (target.variable.isNullOrBlank()) target.variable = incoming.variable
    }

    /** 换源时从旧记录搬过来的「用户侧」数据：分组、排序、自定义封面/简介/标签、阅读位置 */
    private fun carryOverUserData(from: Book, to: Book) {
        to.group = from.group
        to.order = from.order
        if (to.customCoverUrl.isNullOrBlank()) to.customCoverUrl = from.customCoverUrl
        if (to.customIntro.isNullOrBlank()) to.customIntro = from.customIntro
        if (to.customTag.isNullOrBlank()) to.customTag = from.customTag
        if (from.readConfig != null) to.readConfig = from.readConfig
        to.canUpdate = from.canUpdate
        to.durChapterTitle = from.durChapterTitle
        to.durChapterIndex = from.durChapterIndex
        to.durChapterPos = from.durChapterPos
        to.durChapterTime = from.durChapterTime
    }

    // ===== 在线小说手动换源 =====

    fun canSwitchSource(bookUrl: String): Boolean {
        checkInit()
        return appDb.bookDao.getBook(bookUrl)?.let(::isOnlineNovel) == true
    }

    private fun isOnlineNovel(book: Book): Boolean =
        !book.isLocal && !book.isImage && !book.isAudio && !book.isWebFile &&
            (book.isType(BookType.text) || book.type == 0) &&
            appDb.bookSourceDao.getBookSource(book.origin).let {
                it == null || it.bookSourceType == BookSourceType.default
            }

    private fun sameNovel(book: Book, name: String, author: String): Boolean =
        book.name.normalizeBookText().equals(name.normalizeBookText(), ignoreCase = true) &&
            book.author.normalizeBookText().equals(author.normalizeBookText(), ignoreCase = true)

    suspend fun findSourceSwitchCandidates(
        book: Book,
        onCandidate: suspend (SearchBook) -> Unit,
    ) = withContext(Dispatchers.IO) {
        checkInit()
        require(isOnlineNovel(book)) { "此书无法换源" }
        val sources = SearchScope("").getBookSources().filter {
            it.bookSourceUrl != book.origin && it.bookSourceType == BookSourceType.default &&
                !it.searchUrl.isNullOrBlank()
        }
        check(sources.isNotEmpty()) { "没有其他已启用且支持搜索的小说书源" }
        searchSources(sources, book.name.normalizeBookText(), page = 1) { source, results ->
            results.firstOrNull {
                it.bookUrl.isNotBlank() && it.bookUrl != book.bookUrl &&
                    sameNovel(book, it.name, it.author)
            }?.let {
                it.originName = source.bookSourceName
                onCandidate(it)
            }
        }
    }

    class SourceSwitchTarget internal constructor(
        internal val oldBook: Book,
        internal val newBook: Book,
        internal val directory: List<BookChapter>,
        val chapters: List<BookChapter>,
        val matchedIndex: Int?,
        val suggestedIndex: Int?,
    ) {
        val bookUrl: String get() = newBook.bookUrl
        val originName: String get() = newBook.originName
        val chapterCount: Int get() = directory.size
    }

    suspend fun prepareSourceSwitch(
        oldBook: Book,
        candidate: SearchBook,
        oldIndex: Int?,
        oldTitle: String?,
    ): SourceSwitchTarget = withContext(Dispatchers.IO) {
        checkInit()
        require(isOnlineNovel(oldBook) && sameNovel(oldBook, candidate.name, candidate.author) &&
            candidate.origin != oldBook.origin && candidate.bookUrl.isNotBlank() &&
            candidate.bookUrl != oldBook.bookUrl) { "该书源没有这本小说" }
        val source = getSwitchSource(candidate.origin)
        val book = candidate.toBook().apply {
            name = oldBook.name.normalizeBookText()
            author = oldBook.author.normalizeBookText()
            originName = source.bookSourceName
            readConfig = oldBook.readConfig
        }
        if (book.tocUrl.isBlank()) WebBook.getBookInfoAwait(source, book, canReName = false)
        val directory = WebBook.getChapterListAwait(source, book).getOrThrow()
        val chapters = directory.filterNot { it.isVolume }
        check(chapters.isNotEmpty()) { "该书源没有可读章节" }
        val matchedIndex = if (oldIndex == null) chapters.first().index
            else BookHelp.findMatchingChapter(oldTitle, chapters)
        val suggestedIndex = if (matchedIndex == null && oldIndex != null) {
            val index = BookHelp.getDurChapter(oldIndex, oldTitle, directory, oldBook.totalChapterNum)
            chapters.minByOrNull { kotlin.math.abs(it.index - index) }?.index
        } else null
        SourceSwitchTarget(oldBook, book, directory, chapters, matchedIndex, suggestedIndex)
    }

    suspend fun verifySourceSwitchChapter(target: SourceSwitchTarget, index: Int): String =
        withContext(Dispatchers.IO) {
            val chapter = target.chapters.first { it.index == index }.copy()
            val book = target.newBook
            val source = getSwitchSource(book.origin)
            check(!source.getContentRule().content.isNullOrBlank()) { "该书源缺少正文规则" }
            val nextUrl = target.directory.getOrNull(index + 1)?.url ?: target.directory.first().url
            val content = WebBook.getContentAwait(
                source, book, chapter, nextUrl, needSave = false, persistChapterTitle = false,
            )
            check(content.isNotBlank()) { "目标章节正文为空" }
            currentCoroutineContext().ensureActive()
            content
        }

    fun commitSourceSwitch(target: SourceSwitchTarget, index: Int, content: String, switchedAt: Long) {
        val source = target.newBook
        val chapter = target.chapters.first { it.index == index }
        var removedOldBook: Book? = null
        appDb.runInTransaction {
            getSwitchSource(source.origin)
            val old = requireCurrentBook(target.oldBook)
            removedOldBook = old
            val existing = appDb.bookDao.getBook(source.bookUrl)
            check(existing == null || (existing.origin == source.origin &&
                sameNovel(existing, old.name, old.author))) { "新书源的书籍地址已被占用" }
            carryOverUserData(old, source)
            source.onShelf = old.onShelf || existing?.onShelf == true
            source.durChapterIndex = index
            source.durChapterTitle = chapter.title
            source.durChapterPos = 0
            source.durChapterTime = switchedAt
            BookHelp.saveText(source, chapter, content)
            appDb.bookDao.delete(old) // 目录由外键级联删除，与新书一起提交。
            appDb.bookDao.insert(source)
            replaceChapters(source.bookUrl, target.directory)
        }
        removedOldBook?.let { old ->
            if (old.bookUrl != source.bookUrl) {
                runCatching { BookHelp.clearCache(old) }
            }
        }
    }

    private fun getSwitchSource(origin: String): BookSource = getSource(origin).also {
        check(it.enabled && it.bookSourceType == BookSourceType.default) { "该小说书源已停用" }
    }

    /**
     * 移出书架：连同「同书多源」的历史残留一起删（书架只保留一条，删就删干净）。
     * 返回被删掉的 bookUrl 列表，调用方据此清理各自的阅读进度。
     * [bookUrl] 不存在时返回空列表。
     */
    fun removeBook(bookUrl: String): List<String> {
        checkInit()
        val book = appDb.bookDao.getBook(bookUrl) ?: return emptyList()
        val targetBucket = bookFormatBucket(book)
        val targets = LinkedHashMap<String, Book>()
        targets[book.bookUrl] = book
        appDb.bookDao
            .listWebBooksByNameAuthor(book.name.normalizeBookText(), book.author.normalizeBookText())
            .filter { bookFormatBucket(it) == targetBucket }
            .forEach { targets[it.bookUrl] = it }
        targets.values.forEach { target ->
            appDb.bookDao.delete(target)
            appDb.bookChapterDao.delByBook(target.bookUrl)
            runCatching { BookHelp.clearCache(target) }
        }
        return targets.keys.toList()
    }

    /** 这本书当前是否在书架（books 表里有记录且 onShelf = true） */
    fun isOnShelf(bookUrl: String): Boolean {
        checkInit()
        return appDb.bookDao.getBook(bookUrl)?.onShelf == true
    }

    /**
     * 搜索缓存里这本书的那条记录（含 origin/tocUrl/封面等）。
     * 阅读器里「加入书架」用它把书补回书架，避免字段缺失。
     */
    fun getCachedSearchBook(bookUrl: String): SearchBook? {
        checkInit()
        return appDb.searchBookDao.getSearchBook(bookUrl)
    }

    /**
     * 按章取正文（在线书懒加载入口）：先取 Room 目录定位章 URL，再经 WebBook 拉取（带引擎缓存）。
     */
    suspend fun getContentAt(book: Book, index: Int): String = withContext(Dispatchers.IO) {
        checkInit()
        val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, index)
            ?: throw IllegalStateException("目录中找不到第 ${index + 1} 章")
        val cached = runCatching { BookHelp.getContent(book, chapter) }.getOrNull()
        if (!cached.isNullOrBlank()) return@withContext cached
        val next = appDb.bookChapterDao.getChapter(book.bookUrl, index + 1)
        WebBook.getContentAwait(getSource(book.origin), book, chapter, next?.url)
    }

    // ===== 追更：检查书源目录是否更新到最新章节 =====

    /** 一次更新检查的结果（书源侧现状） */
    data class BookUpdateInfo(
        /** 书源目录总章数（检查后） */
        val chapterCount: Int,
        /** 本次检查新增的章节数（0 = 已是最新） */
        val newChapterCount: Int,
        /** 书源侧最新章节标题 */
        val latestChapterTitle: String?,
        /** 书源侧最新章节更新时间（毫秒） */
        val latestChapterTime: Long,
        /** 本次检查时间（毫秒） */
        val checkTime: Long,
        /** 检查前的目录总章数（0 = 首次建基线），供进度重算兼容旧版存档 */
        val previousChapterCount: Int = 0,
    )

    /**
     * 重新拉取书源目录并对比本地缓存，返回新增章节数。
     *
     * 目录拉取失败返回 null（不写库、不清缓存），书架静默忽略即可。
     * 成功后目录落库，并更新 books 表的 latestChapterTitle / totalChapterNum /
     * lastCheckCount / lastCheckTime，供书架角标与详情页"更新至…"读取。
     */
    suspend fun checkBookUpdate(bookUrl: String): BookUpdateInfo? = withContext(Dispatchers.IO) {
        checkInit()
        val book = appDb.bookDao.getBook(bookUrl) ?: return@withContext null
        val beforeCount = book.totalChapterNum
        // getChapterList 内部：拉目录 → 覆盖写入 book_chapters → 更新 book 字段并落库
        val chapters = runCatching { getChapterList(book, existingOnly = true) }.getOrNull()
            ?: return@withContext null
        val now = System.currentTimeMillis()
        // 首次拉目录（本地还没有基线：刚入架、刚换源）只建立基线，不把整本都算成「新章节」
        val newCount = if (beforeCount > 0) {
            (chapters.size - beforeCount).coerceAtLeast(0)
        } else {
            0
        }
        // 未增长时也要把上次遗留的角标计数清掉（例如换源/删章后目录变短）
        book.lastCheckCount = newCount
        book.lastCheckTime = now
        book.totalChapterNum = chapters.size
        if (newCount > 0) {
            book.latestChapterTitle = chapters.lastOrNull()?.title ?: book.latestChapterTitle
            book.latestChapterTime = now
        }
        // 检查更新期间可能已换源，更新现存行，避免把旧书重新插回书架。
        appDb.runInTransaction {
            val stored = appDb.bookDao.getBook(bookUrl)
            if (stored?.origin == book.origin && stored.durChapterTime == book.durChapterTime) {
                carryOverUserData(stored, book)
                book.onShelf = stored.onShelf
                appDb.bookDao.update(book)
            }
        }
        BookUpdateInfo(
            chapterCount = chapters.size,
            newChapterCount = newCount,
            latestChapterTitle = book.latestChapterTitle,
            latestChapterTime = book.latestChapterTime,
            checkTime = now,
            previousChapterCount = beforeCount,
        )
    }

    /** 用户已看过更新（进入阅读器）：清掉角标计数，保留 lastCheckTime */
    fun markUpdateSeen(bookUrl: String) {
        checkInit()
        appDb.bookDao.getBook(bookUrl)?.let { book ->
            if (book.lastCheckCount != 0) {
                book.lastCheckCount = 0
                appDb.bookDao.update(book)
            }
        }
    }

    // ===== 漫画（图片书） =====

    /** 后台预下载作用域（不阻塞正文返回；进程存活期内有效） */
    private val comicPrefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 漫画页优先级调度器：前台可见页绝对优先，后台预下载有序且可取消 */
    private val comicScheduler = ComicImageScheduler(
        scope = comicPrefetchScope,
        foregroundConcurrency = 3,
        prefetchConcurrency = 2,
    )

    /** 预下载代际号：防止异步查库返回后覆盖已经发生的 cancel/新窗口 */
    private val comicPrefetchGen = AtomicLong(0L)

    /** 所有漫画（图片）书源的 URL 集合：供书架列表对历史无 BookType.image 标记的旧数据做兜底识别 */
    fun getImageSourceUrls(): Set<String> {
        checkInit()
        return appDb.bookSourceDao.all
            .asSequence()
            .filter { it.bookSourceType == BookSourceType.image }
            .map { it.bookSourceUrl }
            .toSet()
    }

    /**
     * 是否图片书（漫画）。
     *
     * 优先看 books.type（搜索/详情落库时由 BookSource.getBookType() 写入 BookType.image），
     * 老数据没有 type 时回退查书源的 bookSourceType。
     */
    fun isImageBook(bookUrl: String): Boolean {
        checkInit()
        val book = appDb.bookDao.getBook(bookUrl) ?: return false
        if (book.isImage) return true
        return appDb.bookSourceDao.getBookSource(book.origin)?.bookSourceType == BookSourceType.image
    }

    /**
     * 取一章漫画的图片页列表。
     *
     * - 命中文本缓存直接解析（不发网络）；
     * - 未命中则拉正文（needSave = false，只落文本缓存，不在请求线程里同步下载整章图片），
     *   再按 [prefetch] 在后台限并发预下载图片，翻页时基本是本地文件；
     * - 图片地址解析见 [ComicContentParser]（`<img>` / 裸 URL / JSON 三种形态）。
     */
    suspend fun getComicChapter(
        bookUrl: String,
        index: Int,
        prefetch: Boolean = true,
    ): ComicChapter = withContext(Dispatchers.IO) {
        checkInit()
        val book = appDb.bookDao.getBook(bookUrl)
            ?: throw IllegalStateException("书籍不存在: $bookUrl")
        val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, index)
            ?: throw IllegalStateException("目录中找不到第 ${index + 1} 章")
        val source = getSource(book.origin)
        val cachedText = runCatching { BookHelp.getContent(book, chapter) }.getOrNull()
        val raw = if (!cachedText.isNullOrBlank()) {
            cachedText
        } else {
            val next = appDb.bookChapterDao.getChapter(book.bookUrl, index + 1)
            WebBook.getContentAwait(source, book, chapter, next?.url, needSave = false)
                .also { text ->
                    if (text.isNotBlank()) runCatching { BookHelp.saveText(book, chapter, text) }
                }
        }
        val urls = ComicContentParser.parse(raw, chapter.url)
        // 切章时立刻取消旧章节残留预下载，避免旧任务占着慢图床连接拖慢新章第 1 页
        cancelComicPrefetch()
        if (prefetch && urls.isNotEmpty()) prefetchComicImages(book, source, urls)
        ComicChapter(index, chapter.title, urls.map { ComicPage(it, cachedImagePath(book, it)) })
    }

    /**
     * 前台单页取图（高优先级）：本地命中秒返；未命中立即走前台高优通道，
     * 不会被后台预下载挤到队尾，并自动共享同 URL 进行中的下载任务。
     */
    suspend fun fetchComicPage(bookUrl: String, imageUrl: String): String? = withContext(Dispatchers.IO) {
        checkInit()
        val book = appDb.bookDao.getBook(bookUrl)
        if (book == null) {
            io.legado.app.constant.AppLog.put("comic: 找不到书籍 $bookUrl")
            return@withContext null
        }
        cachedImagePath(book, imageUrl)?.let { return@withContext it }
        val source = runCatching { getSource(book.origin) }.getOrNull()
        if (source == null) {
            io.legado.app.constant.AppLog.put("comic: 找不到书源 ${book.origin}")
            return@withContext null
        }
        val key = comicImageKey(bookUrl, imageUrl)
        val path = comicScheduler.fetchForeground(
            key = key,
            cachedLookup = { cachedImagePath(book, imageUrl) },
            download = { downloadComicImage(source, book, imageUrl) },
        )
        if (path == null) {
            io.legado.app.constant.AppLog.put(
                "comic: 取图失败 $imageUrl 期望路径=" +
                    runCatching { BookHelp.getImage(book, imageUrl).absolutePath }.getOrNull()
            )
        }
        path
    }

    /**
     * 按阅读顺序预下载后续几页（低优先级，自动取消上一轮预下载，且在前台下载期间自动让路）。
     */
    fun prefetchComicPages(bookUrl: String, imageUrls: List<String>) {
        checkInit()
        val gen = comicPrefetchGen.incrementAndGet()
        if (imageUrls.isEmpty()) {
            comicScheduler.cancelPrefetch()
            return
        }
        comicScheduler.cancelPrefetch()
        comicPrefetchScope.launch {
            val book = runCatching { appDb.bookDao.getBook(bookUrl) }.getOrNull() ?: return@launch
            val source = runCatching { getSource(book.origin) }.getOrNull() ?: return@launch
            if (comicPrefetchGen.get() == gen) {
                prefetchComicImages(book, source, imageUrls)
            }
        }
    }

    /** 取消全部后台漫画预下载（退出阅读器 / 切章时调用） */
    fun cancelComicPrefetch() {
        comicPrefetchGen.incrementAndGet()
        comicScheduler.cancelPrefetch()
    }

    private suspend fun downloadComicImage(source: BookSource, book: Book, imageUrl: String): String? {
        cachedImagePath(book, imageUrl)?.let { return it }
        repeat(2) { attempt ->
            try {
                BookHelp.saveImage(source, book, imageUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                io.legado.app.constant.AppLog.put("comic: 存图异常 $imageUrl", t)
            }
            cachedImagePath(book, imageUrl)?.let { return it }
            if (attempt == 0) delay(250)
        }
        return null
    }

    private fun comicImageKey(bookUrl: String, imageUrl: String): String = "$bookUrl\n$imageUrl"

    /** 已落盘的图片路径（不存在 / 空文件返回 null） */
    private fun cachedImagePath(book: Book, url: String): String? =
        runCatching { BookHelp.getImage(book, url) }
            .getOrNull()
            ?.takeIf { it.isFile && it.length() > 0 }
            ?.absolutePath

    /** 后台按页序预下载（前台忙时自动让路，切章/切窗口立即取消旧队列） */
    private fun prefetchComicImages(book: Book, source: BookSource, urls: List<String>) {
        val items = urls.distinct().map { url ->
            ComicImageScheduler.PrefetchItem(
                key = comicImageKey(book.bookUrl, url),
                cachedLookup = { cachedImagePath(book, url) },
                download = {
                    try {
                        BookHelp.saveImage(source, book, url)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // 后台预下载失败静默忽略，待前台需要时再按高优通道重试
                    }
                    cachedImagePath(book, url)
                },
            )
        }
        comicScheduler.schedulePrefetch(items)
    }

    // ---- U15 & 离线缓存管理 ----

    /** 单本在线书的离线缓存统计 */
    data class CachedBookSummary(
        val bookUrl: String,
        val title: String,
        val author: String,
        val coverUrl: String?,
        val origin: String,
        val originName: String,
        val isComic: Boolean,
        val onShelf: Boolean,
        val totalChapterCount: Int,
        val cachedChapterCount: Int,
        val sizeBytes: Long,
    )

    /** 引擎磁盘缓存空间总览（按在架小说 / 在架漫画 / 临时与孤儿缓存分类） */
    data class EngineCacheOverview(
        val books: List<CachedBookSummary>,
        val novelBytes: Long,
        val comicBytes: Long,
        val tempBytes: Long,
    ) {
        val totalBytes: Long get() = novelBytes + comicBytes + tempBytes
    }

    /**
     * 快速查询某本在线书当前已完整缓存的章节序号集合（O(1) 单次列目录，不卡主线程）。
     * - 文本书：正文文件已落盘即视为已缓存；
     * - 漫画书：章文本已落盘且 `ComicContentParser.parse` 解析出的所有图片均已落盘才视为已缓存。
     */
    suspend fun getCachedChapterIndices(bookUrl: String): Set<Int> = withContext(Dispatchers.IO) {
        checkInit()
        val book = appDb.bookDao.getBook(bookUrl) ?: return@withContext emptySet()
        val chapters = appDb.bookChapterDao.getChapterList(bookUrl)
        if (chapters.isEmpty()) return@withContext emptySet()
        val chapterFiles = BookHelp.getChapterFiles(book)
        if (chapterFiles.isEmpty()) return@withContext emptySet()
        val comic = isImageBook(bookUrl)
        if (!comic) {
            return@withContext chapters
                .asSequence()
                .filter { !it.isVolume && it.getFileName() in chapterFiles }
                .map { it.index }
                .toSet()
        }
        val imageDir = File(File(BookHelp.cachePath, book.getFolderName()), "images")
        val cachedImageNames = imageDir.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.length() > 0L }
            ?.map { it.name }
            ?.toHashSet()
            ?: emptySet()
        if (cachedImageNames.isEmpty()) return@withContext emptySet()
        val result = HashSet<Int>()
        for (chapter in chapters) {
            if (chapter.isVolume || chapter.getFileName() !in chapterFiles) continue
            val raw = runCatching { BookHelp.getContent(book, chapter) }.getOrNull()
            if (raw.isNullOrBlank()) continue
            val urls = ComicContentParser.parse(raw, chapter.url)
            if (urls.isNotEmpty() && urls.all { BookHelp.getImage(book, it).name in cachedImageNames }) {
                result.add(chapter.index)
            }
        }
        result
    }

    /**
     * 离线下载单章并持久化到引擎磁盘缓存（已缓存章节直接跳过返回 true）。
     * - 文本书：复用 `WebBook.getContentAwait(..., needSave = true)`；
     * - 漫画书：保存章文本后按 `ComicContentParser` 解析全部图片并以并发 2 下载落盘。
     */
    suspend fun downloadChapterForOffline(bookUrl: String, index: Int): Boolean =
        withContext(Dispatchers.IO) {
            checkInit()
            val book = appDb.bookDao.getBook(bookUrl)
                ?: throw IllegalStateException("书籍不存在")
            val chapter = appDb.bookChapterDao.getChapter(bookUrl, index)
                ?: throw IllegalStateException("目录中找不到第 ${index + 1} 章")
            if (chapter.isVolume) return@withContext true
            val source = getSource(book.origin)
            val comic = isImageBook(bookUrl)
            if (!comic) {
                val cached = runCatching { BookHelp.getContent(book, chapter) }.getOrNull()
                if (!cached.isNullOrBlank()) return@withContext true
                val next = appDb.bookChapterDao.getChapter(bookUrl, index + 1)
                val fetched = WebBook.getContentAwait(source, book, chapter, next?.url, needSave = true)
                return@withContext fetched.isNotBlank()
            }

            // 漫画章节：确保章文本已落盘，再以限并发下载该话全部未缓存图片
            val cachedText = runCatching { BookHelp.getContent(book, chapter) }.getOrNull()
            val raw = if (!cachedText.isNullOrBlank()) {
                cachedText
            } else {
                val next = appDb.bookChapterDao.getChapter(bookUrl, index + 1)
                WebBook.getContentAwait(source, book, chapter, next?.url, needSave = false)
                    .also { text ->
                        if (text.isNotBlank()) runCatching { BookHelp.saveText(book, chapter, text) }
                    }
            }
            val urls = ComicContentParser.parse(raw, chapter.url).distinct()
            if (urls.isEmpty()) return@withContext false
            val missing = urls.filter { cachedImagePath(book, it) == null }
            if (missing.isEmpty()) return@withContext true

            val imgSemaphore = Semaphore(2)
            coroutineScope {
                missing.map { url ->
                    async {
                        imgSemaphore.withPermit {
                            currentCoroutineContext().ensureActive()
                            downloadComicImage(source, book, url)
                        }
                    }
                }.awaitAll()
            }
            urls.all { cachedImagePath(book, it) != null }
        }

    /** 统计引擎磁盘缓存总览：按在架书籍列出每本占用空间，并归类临时/非在架/孤儿缓存 */
    suspend fun getCacheOverview(): EngineCacheOverview = withContext(Dispatchers.IO) {
        checkInit()
        val cacheRoot = File(BookHelp.cachePath)
        val imageOrigins = getImageSourceUrls()
        val allBooks = appDb.bookDao.all.filterNot { it.isLocal }
        val knownFolders = HashSet<String>()
        val cachedBooks = ArrayList<CachedBookSummary>()
        var novelBytes = 0L
        var comicBytes = 0L
        var tempBytes = 0L

        for (book in allBooks) {
            val folderName = book.getFolderName()
            knownFolders.add(folderName)
            val folder = File(cacheRoot, folderName)
            val size = if (folder.exists()) folder.directorySize() else 0L
            if (!book.onShelf) {
                tempBytes += size
                continue
            }
            val comic = book.isImage || book.origin in imageOrigins
            val cachedCount = if (size > 0L) getCachedChapterIndices(book.bookUrl).size else 0
            val chapterCount = maxOf(book.totalChapterNum, appDb.bookChapterDao.getChapterCount(book.bookUrl))
            if (size > 0L || cachedCount > 0) {
                if (comic) comicBytes += size else novelBytes += size
                cachedBooks.add(
                    CachedBookSummary(
                        bookUrl = book.bookUrl,
                        title = book.name.normalizeBookText(),
                        author = book.author.normalizeBookText(),
                        coverUrl = book.customCoverUrl ?: book.coverUrl,
                        origin = book.origin,
                        originName = book.originName.ifBlank { book.origin },
                        isComic = comic,
                        onShelf = true,
                        totalChapterCount = chapterCount,
                        cachedChapterCount = cachedCount,
                        sizeBytes = size,
                    ),
                )
            }
        }

        // 未关联任何 books 记录的孤儿目录归入临时缓存
        cacheRoot.listFiles()?.forEach { child ->
            if (child.name !in knownFolders) {
                tempBytes += if (child.isDirectory) child.directorySize() else child.length()
            }
        }

        EngineCacheOverview(
            books = cachedBooks.sortedByDescending { it.sizeBytes },
            novelBytes = novelBytes,
            comicBytes = comicBytes,
            tempBytes = tempBytes,
        )
    }

    /** 清理单本在线书的离线章节与图片缓存（保留书架记录、目录与阅读进度） */
    suspend fun clearBookCache(bookUrl: String) = withContext(Dispatchers.IO) {
        checkInit()
        appDb.bookDao.getBook(bookUrl)?.let { book ->
            runCatching { BookHelp.clearCache(book) }
        }
    }

    /** 仅清理临时缓存：非在架试读书缓存 + 孤儿缓存目录（不误删在架书籍已下载章节） */
    suspend fun clearTempEngineCache() = withContext(Dispatchers.IO) {
        checkInit()
        val cacheRoot = File(BookHelp.cachePath)
        val shelfFolders = appDb.bookDao.webBooks.map { it.getFolderName() }.toHashSet()
        cacheRoot.listFiles()?.forEach { child ->
            if (child.name !in shelfFolders) {
                runCatching { child.deleteRecursively() }
            }
        }
    }

    /** 在线书章节缓存目录总大小（字节），目录不存在返回 0 */
    suspend fun chapterCacheSize(): Long = withContext(Dispatchers.IO) {
        checkInit()
        runCatching { File(BookHelp.cachePath).directorySize() }.getOrDefault(0L)
    }

    /** 清空全部在线书章节缓存（书架与进度数据不受影响，正文会按需重新下载） */
    suspend fun clearChapterCache() = withContext(Dispatchers.IO) {
        checkInit()
        runCatching { BookHelp.clearCache() }
    }

    /** 递归统计目录字节数（文件大小求和，含子目录；软链不跟随） */
    private fun File.directorySize(): Long =
        walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    fun applicationContext(): Context = appCtx
}
