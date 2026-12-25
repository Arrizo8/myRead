package com.huqp.read.offline

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.huqp.read.reader.library.OnlineLibrary
import com.huqp.read.reader.model.ReaderBook
import io.legado.app.LegadoEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/** 离线缓存分档（小说与漫画差异化步长，均含「缓存整本」） */
enum class OfflineDownloadPreset(
    val label: String,
    val description: String,
    val isForComic: Boolean,
    val count: Int?, // null 表示全本或后面全部
    val fromStart: Boolean = false,
) {
    NovelNext50("缓存后 50 章", "自动跳过已缓存章节", isForComic = false, count = 50),
    NovelNext200("缓存后 200 章", "适合长途通勤离线阅读", isForComic = false, count = 200),
    NovelRemainingAll("缓存后面全部未读", "从当前阅读章至最新章", isForComic = false, count = null, fromStart = false),
    NovelWholeBook("缓存整本", "从第 1 章缓存至最新章", isForComic = false, count = null, fromStart = true),

    ComicNext5("缓存后 5 话", "轻量缓存，节省存储空间", isForComic = true, count = 5),
    ComicNext10("缓存后 10 话", "前台阅读页始终优先加载", isForComic = true, count = 10),
    ComicNext20("缓存后 20 话", "图片较多，建议 Wi-Fi 环境", isForComic = true, count = 20),
    ComicWholeBook("缓存整本", "从第 1 话缓存至最新话（占用空间较大）", isForComic = true, count = null, fromStart = true),
    ;

    companion object {
        fun presetsFor(isComic: Boolean): List<OfflineDownloadPreset> =
            entries.filter { it.isForComic == isComic }

        /** 计算目标章节索引区间（闭区间，无合法章时返回 IntRange.EMPTY） */
        fun resolveRange(
            preset: OfflineDownloadPreset,
            currentChapterIndex: Int,
            totalChapters: Int,
        ): IntRange {
            if (totalChapters <= 0) return IntRange.EMPTY
            val lastIndex = totalChapters - 1
            val start = if (preset.fromStart) 0 else currentChapterIndex.coerceIn(0, lastIndex)
            val end = when (val count = preset.count) {
                null -> lastIndex
                else -> (start + count - 1).coerceAtMost(lastIndex)
            }
            return if (start <= end) start..end else IntRange.EMPTY
        }
    }
}

enum class DownloadTaskStatus {
    Downloading,
    Paused,
    Completed,
    Failed,
}

/** 单本书的离线下载任务快照 */
data class BookDownloadTask(
    val bookId: String,
    val bookUrl: String,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val origin: String,
    val originName: String,
    val isComic: Boolean,
    val targetIndices: List<Int>,
    val completedCount: Int,
    val failedCount: Int,
    val status: DownloadTaskStatus,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val totalCount: Int get() = targetIndices.size
    val progress: Float
        get() = if (totalCount > 0) (completedCount.toFloat() / totalCount).coerceIn(0f, 1f) else 0f
    val isActiveOrPaused: Boolean
        get() = status == DownloadTaskStatus.Downloading || status == DownloadTaskStatus.Paused
}

/**
 * 全局离线下载调度器（单例）：
 * - 按书源域名 [origin] 隔离并发限流（单源小说 3 并发，漫画 1 话串行 + 话内图片 2 并发），防反爬封 IP；
 * - 直接复用引擎磁盘缓存，天然断点续传（已缓存章节自动跳过）；
 * - 未入架书籍点下载时自动加入书架（`onShelf = true`）；
 * - Android 侧联动轻量按需 [OfflineDownloadService] 切后台保活，队列跑完自动销毁服务。
 */
object OfflineDownloadManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val originSemaphores = ConcurrentHashMap<String, Semaphore>()
    private val jobs = ConcurrentHashMap<String, Job>()

    private val _tasks = MutableStateFlow<Map<String, BookDownloadTask>>(emptyMap())
    val tasks: StateFlow<Map<String, BookDownloadTask>> = _tasks.asStateFlow()

    /** 每次有章节缓存落地或手动清缓存时递增，供详情页/目录抽屉/管理页自动刷新 */
    private val _cacheVersion = MutableStateFlow(0)
    val cacheVersion: StateFlow<Int> = _cacheVersion.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    fun attachContext(context: Context) {
        appContext = context.applicationContext
    }

    /** 通知外层缓存已发生变化（例如手动清除了单本缓存或临时缓存） */
    fun notifyCacheMutated() {
        _cacheVersion.update { it + 1 }
    }

    /**
     * 入队离线下载任务。
     * @return 是否同时把原本未入架的书籍自动加入了书架
     */
    suspend fun enqueue(
        context: Context,
        book: ReaderBook,
        preset: OfflineDownloadPreset,
        currentChapterIndex: Int,
    ): Boolean {
        attachContext(context)
        if (!OnlineLibrary.isOnlineId(book.id)) return false
        val bookUrl = OnlineLibrary.bookUrlOf(book.id)
        val engineBook = LegadoEngine.getBook(bookUrl) ?: return false
        // 确保目录已落库
        if (LegadoEngine.getChapterCount(bookUrl) <= 0) {
            runCatching { LegadoEngine.getChapterList(engineBook, existingOnly = true) }
        }
        val total = maxOf(book.chapterCount, LegadoEngine.getChapterCount(bookUrl))
        val range = OfflineDownloadPreset.resolveRange(preset, currentChapterIndex, total)
        if (range.isEmpty()) return false

        val autoAddedToShelf = if (!engineBook.onShelf) {
            LegadoEngine.setBookOnShelf(bookUrl, true)
        } else {
            false
        }

        val indices = range.toList()
        val cached = runCatching { LegadoEngine.getCachedChapterIndices(bookUrl) }.getOrDefault(emptySet())
        val alreadyDone = indices.count { it in cached }
        val status = if (alreadyDone >= indices.size) {
            DownloadTaskStatus.Completed
        } else {
            DownloadTaskStatus.Downloading
        }

        val task = BookDownloadTask(
            bookId = book.id,
            bookUrl = bookUrl,
            title = book.title,
            author = book.author,
            coverUrl = book.coverUrl,
            origin = engineBook.origin,
            originName = engineBook.originName.ifBlank { engineBook.origin },
            isComic = book.isComic,
            targetIndices = indices,
            completedCount = alreadyDone,
            failedCount = 0,
            status = status,
        )

        jobs.remove(book.id)?.cancel()
        _tasks.update { it + (book.id to task) }
        if (status == DownloadTaskStatus.Downloading) {
            launchTask(task)
        } else {
            notifyCacheMutated()
        }
        return autoAddedToShelf
    }

    /** 从离线管理页为已有书发起续缓 */
    suspend fun enqueueBySummary(
        context: Context,
        summary: LegadoEngine.CachedBookSummary,
        preset: OfflineDownloadPreset,
        currentChapterIndex: Int,
    ): Boolean {
        val bookId = OnlineLibrary.bookIdOf(summary.bookUrl)
        val loaded = runCatching { OnlineLibrary.load(bookId) }.getOrNull() ?: return false
        return enqueue(context, loaded, preset, currentChapterIndex)
    }

    fun pause(bookId: String) {
        jobs.remove(bookId)?.cancel()
        _tasks.update { map ->
            val current = map[bookId] ?: return@update map
            if (current.status != DownloadTaskStatus.Downloading) return@update map
            map + (bookId to current.copy(status = DownloadTaskStatus.Paused))
        }
        syncForegroundService()
    }

    fun resume(bookId: String) {
        val current = _tasks.value[bookId] ?: return
        if (current.status == DownloadTaskStatus.Downloading) return
        val resumed = current.copy(status = DownloadTaskStatus.Downloading, failedCount = 0, errorMessage = null)
        _tasks.update { it + (bookId to resumed) }
        launchTask(resumed)
    }

    fun cancel(bookId: String) {
        jobs.remove(bookId)?.cancel()
        _tasks.update { it - bookId }
        syncForegroundService()
    }

    fun pauseAll() {
        val downloadingIds = _tasks.value.values
            .filter { it.status == DownloadTaskStatus.Downloading }
            .map { it.bookId }
        downloadingIds.forEach { jobs.remove(it)?.cancel() }
        _tasks.update { map ->
            map.mapValues { (_, task) ->
                if (task.status == DownloadTaskStatus.Downloading) {
                    task.copy(status = DownloadTaskStatus.Paused)
                } else {
                    task
                }
            }
        }
        syncForegroundService()
    }

    fun resumeAll() {
        val paused = _tasks.value.values.filter {
            it.status == DownloadTaskStatus.Paused || it.status == DownloadTaskStatus.Failed
        }
        paused.forEach { resume(it.bookId) }
    }

    fun cancelAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        _tasks.value = emptyMap()
        syncForegroundService()
    }

    fun dismissCompleted(bookId: String) {
        _tasks.update { map ->
            val t = map[bookId]
            if (t != null && (t.status == DownloadTaskStatus.Completed || t.status == DownloadTaskStatus.Failed)) {
                map - bookId
            } else {
                map
            }
        }
    }

    private fun launchTask(initialTask: BookDownloadTask) {
        jobs.remove(initialTask.bookId)?.cancel()
        val job = scope.launch {
            try {
                syncForegroundService()
                val cachedSet = runCatching {
                    LegadoEngine.getCachedChapterIndices(initialTask.bookUrl)
                }.getOrDefault(emptySet())
                val pending = initialTask.targetIndices.filterNot { it in cachedSet }
                var completed = initialTask.targetIndices.size - pending.size
                var failed = 0
                updateTaskProgress(initialTask.bookId, completed, failed, DownloadTaskStatus.Downloading)

                if (pending.isEmpty()) {
                    updateTaskProgress(initialTask.bookId, initialTask.totalCount, 0, DownloadTaskStatus.Completed)
                    notifyCacheMutated()
                    return@launch
                }

                val concurrency = if (initialTask.isComic) 1 else 3
                val originKey = "${if (initialTask.isComic) "comic" else "text"}::${initialTask.origin}"
                val semaphore = originSemaphores.computeIfAbsent(originKey) { Semaphore(concurrency) }

                val progressLock = Any()
                var lastEmitCount = completed

                coroutineScope {
                    pending.map { chapterIdx ->
                        async {
                            semaphore.withPermit {
                                currentCoroutineContext().ensureActive()
                                val ok = runCatching {
                                    LegadoEngine.downloadChapterForOffline(initialTask.bookUrl, chapterIdx)
                                }.onFailure { e ->
                                    if (e is CancellationException) throw e
                                    Log.w("OfflineDownload", "下载失败 ${initialTask.title} #$chapterIdx: ${e.message}")
                                }.getOrDefault(false)

                                val (c, f, shouldBumpCache) = synchronized(progressLock) {
                                    if (ok) completed++ else failed++
                                    val bump = ok && (completed - lastEmitCount >= 3 || completed + failed == initialTask.totalCount)
                                    if (bump) lastEmitCount = completed
                                    Triple(completed, failed, bump)
                                }
                                updateTaskProgress(initialTask.bookId, c, f, DownloadTaskStatus.Downloading)
                                if (shouldBumpCache) notifyCacheMutated()
                            }
                        }
                    }.awaitAll()
                }

                val finalStatus = if (failed > 0 && completed < initialTask.totalCount) {
                    DownloadTaskStatus.Failed
                } else {
                    DownloadTaskStatus.Completed
                }
                val errMsg = if (failed > 0) "$failed ${if (initialTask.isComic) "话" else "章"}下载失败，可点击重试" else null
                updateTaskProgress(initialTask.bookId, completed, failed, finalStatus, errMsg)
                notifyCacheMutated()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _tasks.update { map ->
                    val curr = map[initialTask.bookId] ?: return@update map
                    map + (initialTask.bookId to curr.copy(
                        status = DownloadTaskStatus.Failed,
                        errorMessage = e.localizedMessage ?: "离线下载异常",
                    ))
                }
            } finally {
                jobs.remove(initialTask.bookId)
                syncForegroundService()
            }
        }
        jobs[initialTask.bookId] = job
    }

    private fun updateTaskProgress(
        bookId: String,
        completed: Int,
        failed: Int,
        status: DownloadTaskStatus,
        errorMessage: String? = null,
    ) {
        _tasks.update { map ->
            val current = map[bookId] ?: return@update map
            map + (bookId to current.copy(
                completedCount = completed.coerceIn(0, current.totalCount),
                failedCount = failed,
                status = status,
                errorMessage = errorMessage,
            ))
        }
    }

    private fun syncForegroundService() {
        val ctx = appContext ?: return
        val hasDownloading = _tasks.value.values.any { it.status == DownloadTaskStatus.Downloading }
        val intent = Intent(ctx, OfflineDownloadService::class.java)
        runCatching {
            if (hasDownloading) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ctx.startForegroundService(intent)
                } else {
                    ctx.startService(intent)
                }
            } else {
                ctx.stopService(intent)
            }
        }.onFailure {
            // Android 12+ 后台限制等场景下优雅降级为进程内下载，不崩溃
            Log.w("OfflineDownload", "切换前台下载服务失败: ${it.message}")
        }
    }
}
