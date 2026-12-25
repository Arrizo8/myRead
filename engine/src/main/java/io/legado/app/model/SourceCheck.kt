package io.legado.app.model

import io.legado.app.data.appDb
import io.legado.app.data.entities.BookSource
import io.legado.app.help.CacheManager
import io.legado.app.model.webBook.WebBook
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonArray
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * 书源可用性校验（照 legadoT `model/CheckSource` + `service/CheckSourceService` 的判定逻辑，
 * 但去掉前台 Service，改为引擎内协程 + [StateFlow] 供 UI 观察）。
 *
 * 单源校验顺序即为源能用的完整链路：
 * 搜索（searchUrl + ruleSearch）→ 详情（ruleBookInfo）→ 目录（ruleToc）→ 正文（ruleContent）。
 * 任何一步抛异常/返回空即判该阶段失效，`respondTime` 按上游语义写回
 * （成功 = 实测耗时，失败 = 180000 + 耗时，书架/源列表按响应时间排序时坏源自然后沉）。
 */
object SourceCheck {

    /** 上游默认校验关键词 */
    const val DEFAULT_KEYWORD: String = "我的"

    /** 单源校验总预算：覆盖四个阶段（搜索/详情/目录/正文）之和 */
    const val DEFAULT_TIMEOUT_MS: Long = 60_000L

    /** 并发校验的源数量：与搜索并发度同量级，别把书源站点打爆 */
    private const val CONCURRENCY = 3

    /** 与 Debug.getRespondTime 的 debugTimeout 一致：失败源的 respondTime 基准 */
    private const val FAILED_RESPOND_BASE = 180_000L

    private const val KEY_STATES = "sourceCheckStates"
    private const val KEY_KEYWORD = "sourceCheckKeyword"

    /** 校验阶段：既用于进度显示，也用于失败归因（是哪条规则坏了） */
    enum class Stage(val label: String) {
        Search("搜索"),
        Info("详情"),
        Toc("目录"),
        Content("正文"),
    }

    /**
     * 一个书源的校验状态。
     *
     * [ok] 为 null 且 [running] 为 false = 本次安装/本次会话还没校验过。
     */
    data class State(
        val sourceUrl: String,
        val running: Boolean = false,
        /** 正在进行（或失败时所处）的阶段 */
        val stage: Stage? = null,
        /** true 可用 / false 不可用 / null 未校验 */
        val ok: Boolean? = null,
        /** 是否为超时（区别于规则解析失败） */
        val timeout: Boolean = false,
        /** 本次校验耗时（毫秒） */
        val elapsedMs: Long = 0L,
        /** 失败原因（一句话，界面直接显示） */
        val message: String = "",
        /** 成功摘要：书名 · N 章 */
        val detail: String = "",
        /** 校验完成时间（毫秒时间戳，0 = 未校验） */
        val checkedAt: Long = 0L,
    )

    /** 持久化形态：只存终态（进度状态没有落盘价值） */
    private data class Persisted(
        val sourceUrl: String = "",
        val ok: Boolean = false,
        val timeout: Boolean = false,
        val elapsedMs: Long = 0L,
        val message: String = "",
        val detail: String = "",
        val checkedAt: Long = 0L,
    )

    private val _states = MutableStateFlow<Map<String, State>>(emptyMap())

    /** sourceUrl → 校验状态，UI 直接 collect 即可 */
    val states: StateFlow<Map<String, State>> = _states.asStateFlow()

    /** 校验关键词（沿用上次输入，首次为「我的」） */
    var keyword: String
        get() = CacheManager.get(KEY_KEYWORD)?.takeIf { it.isNotBlank() } ?: DEFAULT_KEYWORD
        set(value) {
            val trimmed = value.trim()
            if (trimmed.isNotEmpty()) CacheManager.put(KEY_KEYWORD, trimmed)
        }

    /** 按书源类型独立记忆校验关键词（小说源沿用原有 key，漫画等类型独立存取，互不覆盖） */
    fun keywordFor(sourceType: Int?): String {
        if (sourceType == null || sourceType == 0) return keyword
        val key = "${KEY_KEYWORD}_$sourceType"
        return CacheManager.get(key)?.takeIf { it.isNotBlank() } ?: DEFAULT_KEYWORD
    }

    fun setKeywordFor(sourceType: Int?, value: String) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return
        if (sourceType == null || sourceType == 0) {
            keyword = trimmed
        } else {
            CacheManager.put("${KEY_KEYWORD}_$sourceType", trimmed)
        }
    }

    /** 进程启动时恢复上次校验结果（结果跨重启可见，不必每次重跑） */
    fun restore() {
        runCatching {
            val json = CacheManager.get(KEY_STATES) ?: return
            val list = GSON.fromJsonArray<Persisted>(json).getOrThrow()
            _states.value = list
                .filter { it.sourceUrl.isNotBlank() }
                .associate {
                    it.sourceUrl to State(
                        sourceUrl = it.sourceUrl,
                        running = false,
                        ok = it.ok,
                        timeout = it.timeout,
                        elapsedMs = it.elapsedMs,
                        message = it.message,
                        detail = it.detail,
                        checkedAt = it.checkedAt,
                    )
                }
        }
    }

    /**
     * 批量校验。[sourceUrls] 为空 = 全部启用书源。
     *
     * 进度通过 [states] 暴露：每源进入某阶段会刷新 running/stage，结束写终态并落库。
     * 调用方取消协程即可中止（正在跑的源会被恢复成非 running，已完成的保留）。
     */
    suspend fun check(
        sourceUrls: List<String>? = null,
        keyword: String? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        sourceType: Int? = null,
    ) = withContext(Dispatchers.IO) {
        keyword?.let { setKeywordFor(sourceType, it) }
        val key = keyword?.trim()?.takeIf { it.isNotEmpty() } ?: keywordFor(sourceType)
        val sources = resolveSources(sourceUrls)
        if (sources.isEmpty()) return@withContext
        val batchUrls = sources.mapTo(HashSet(sources.size)) { it.bookSourceUrl }
        val semaphore = Semaphore(CONCURRENCY)
        try {
            coroutineScope {
                sources.map { source ->
                    async { semaphore.withPermit { checkOne(source, key, timeoutMs) } }
                }.awaitAll()
            }
        } finally {
            // 兜底：仅清理本批次的「校验中」残留状态，不影响其他分类并发校验
            clearRunningFlags(batchUrls)
            persist()
        }
    }

    /** 清空全部或指定 URL 集合的校验记录（UI 可挂到「清除校验记录」） */
    fun clear(urls: Collection<String>? = null) {
        if (urls == null) {
            _states.value = emptyMap()
            CacheManager.delete(KEY_STATES)
            return
        }
        val urlSet = urls.toSet()
        if (urlSet.isEmpty()) return
        _states.update { current -> current - urlSet }
        if (_states.value.isEmpty()) {
            CacheManager.delete(KEY_STATES)
        } else {
            persist()
        }
    }

    // ---- 内部实现 ----

    private fun resolveSources(sourceUrls: List<String>?): List<BookSource> {
        if (sourceUrls == null) return appDb.bookSourceDao.allEnabled
        return sourceUrls.distinct().chunked(900).flatMap(appDb.bookSourceDao::getByUrls)
    }

    private suspend fun checkOne(source: BookSource, key: String, timeoutMs: Long) {
        val url = source.bookSourceUrl
        val startedAt = System.currentTimeMillis()
        var stage = Stage.Search
        update(url) { State(sourceUrl = url, running = true, stage = stage) }

        val result = try {
            withTimeout(timeoutMs) {
                // 1 · 搜索：搜不到书说明 searchUrl/ruleSearch 已失效（最常见）
                val found = WebBook.searchBookAwait(source, key, 1).firstOrNull()
                    ?: return@withTimeout failed(url, stage, "搜索「$key」无结果", startedAt)
                // 2 · 详情：封面/简介/作者等 ruleBookInfo
                stage = Stage.Info
                setStage(url, stage)
                val book = found.toBook()
                WebBook.getBookInfoAwait(source, book)
                if (book.name.isBlank()) {
                    return@withTimeout failed(url, stage, "详情未解析出书名", startedAt)
                }
                // 3 · 目录：ruleToc（卷标题不算正文章节，与 Debug.tocDebug 同口径）
                stage = Stage.Toc
                setStage(url, stage)
                val chapters = WebBook.getChapterListAwait(source, book).getOrThrow()
                val toc = chapters.filter { !(it.isVolume && it.url.startsWith(it.title)) }
                if (toc.isEmpty()) {
                    return@withTimeout failed(url, stage, "目录为空", startedAt)
                }
                // 4 · 正文：ruleContent（漫画源此处会拿到图片地址串，非空即算通过）
                stage = Stage.Content
                setStage(url, stage)
                val content = WebBook.getContentAwait(
                    bookSource = source,
                    book = book,
                    bookChapter = toc.first(),
                    nextChapterUrl = toc.getOrNull(1)?.url,
                    needSave = false,
                )
                if (content.isBlank()) {
                    return@withTimeout failed(url, stage, "正文为空", startedAt)
                }
                State(
                    sourceUrl = url,
                    running = false,
                    stage = Stage.Content,
                    ok = true,
                    elapsedMs = System.currentTimeMillis() - startedAt,
                    message = "",
                    detail = "${book.name} · ${toc.size} 章",
                    checkedAt = System.currentTimeMillis(),
                )
            }
        } catch (e: TimeoutCancellationException) {
            failed(url, stage, "超时 ${timeoutMs / 1000}s", startedAt, timeout = true)
        } catch (e: CancellationException) {
            update(url) { it.copy(running = false) }
            throw e
        } catch (e: Throwable) {
            failed(url, stage, friendlyMessage(e), startedAt)
        }

        update(url) { result }
        writeRespondTime(source, result)
        persist()
    }

    /** 失败终态：耗时保留（界面上「3.2s 失败」比「失败」有用） */
    private fun failed(
        url: String,
        stage: Stage,
        message: String,
        startedAt: Long,
        timeout: Boolean = false,
    ) = State(
        sourceUrl = url,
        running = false,
        stage = stage,
        ok = false,
        timeout = timeout,
        elapsedMs = System.currentTimeMillis() - startedAt,
        message = message.take(80),
        detail = "",
        checkedAt = System.currentTimeMillis(),
    )

    /** respondTime 落库（上游 CheckSourceService 同款语义），失败不影响校验结论 */
    private fun writeRespondTime(source: BookSource, state: State) {
        runCatching {
            val respondTime = if (state.ok == true) {
                state.elapsedMs
            } else {
                FAILED_RESPOND_BASE + state.elapsedMs
            }
            appDb.bookSourceDao.updateRespondTime(source.bookSourceUrl, respondTime)
        }
    }

    /**
     * 并发安全的状态更新。
     *
     * 并发校验（[CONCURRENCY]）下多个书源同一时刻收尾，`_states.value = ...` 的
     * 读-改-写会互相覆盖（表现为某个源明明校验完了却没有任何徽标），所以走
     * [MutableStateFlow.update] 的 CAS 重试循环。
     */
    private fun update(url: String, transform: (State) -> State) {
        _states.update { current ->
            current.toMutableMap().apply {
                put(url, transform(get(url) ?: State(sourceUrl = url)))
            }
        }
    }

    /** 只改阶段（保留 ok/message 等字段） */
    private fun setStage(url: String, stage: Stage) {
        update(url) { it.copy(running = true, stage = stage) }
    }

    /** 仅清掉本批次的 running 标记（批次收尾兜底，避免取消后徽标一直转「校验中」，且不影响其他分类并发校验） */
    private fun clearRunningFlags(urls: Set<String>) {
        if (urls.isEmpty()) return
        _states.update { current ->
            var changed = false
            val updated = current.mapValues { (url, state) ->
                if (url in urls && state.running) {
                    changed = true
                    state.copy(running = false)
                } else {
                    state
                }
            }
            if (changed) updated else current
        }
    }

    private fun persist() {
        runCatching {
            val list = _states.value.values
                .filter { it.running.not() && it.ok != null }
                .map {
                    Persisted(
                        sourceUrl = it.sourceUrl,
                        ok = it.ok == true,
                        timeout = it.timeout,
                        elapsedMs = it.elapsedMs,
                        message = it.message,
                        detail = it.detail,
                        checkedAt = it.checkedAt,
                    )
                }
            CacheManager.put(KEY_STATES, GSON.toJson(list))
        }
    }

    /**
     * 异常转人话：规则解析类异常常带一长串类名/堆栈，界面只留根因。
     * 典型如 NoStackTraceException 的 message 本身就是结论，直接透出。
     * 网络类异常原始 message 带 IP/端口/本地地址（如
     * `failed to connect to /10.255.255.1 (port 80) from /172.16.1.15`），
     * 界面上既长又看不出结论，这里压成一句。
     */
    private fun friendlyMessage(e: Throwable): String {
        val raw = e.localizedMessage?.trim().orEmpty().ifEmpty { e.javaClass.simpleName }
        val line = raw.lineSequence().firstOrNull()?.trim().orEmpty()
        val lower = line.lowercase()
        return when {
            lower.contains("failed to connect") -> "连接失败（站点不通或已换域名）"
            lower.contains("timed out") || lower.startsWith("timeout") -> "连接超时"
            lower.contains("unable to resolve host") || lower.contains("unknownhost") ->
                "域名解析失败"
            lower.contains("cleartext") -> "明文 HTTP 被系统拦截"
            lower.contains("certificate") || lower.contains("ssl") -> "证书校验失败"
            line.isEmpty() -> "校验失败"
            else -> line.take(60)
        }
    }
}
