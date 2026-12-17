package io.legado.app.model.comic

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * 漫画图片优先级调度器：解决「点开漫画第 1 页被后台预下载挤到队尾转圈很久」的问题。
 *
 * 调度策略：
 * 1. **前台绝对优先**：当前屏幕可见页走独立高优通道（[foregroundConcurrency]），
 *    只要有任意前台下载在跑（`activeForeground > 0`），后台预下载暂停派发新任务，把连接与带宽全部让给可见页；
 * 2. **同图单飞去重（Single-Flight）**：同一张图若已在下载中（无论前台或后台发起），
 *    直接共享同一个进行中的 [CompletableDeferred]，不重复发请求、不轮询空等、且不重复占用并发名额；
 *    若前台搭车的后台任务中途被取消，前台会自动接管重下，不会把取消误判为失败；
 * 3. **后台有序可取消**：后台预下载按固定并发数（[prefetchConcurrency]）严格按页序依次领取，
 *    切换窗口 / 切章 / 退出阅读器时立刻取消旧预下载队列，无信号量泄漏。
 */
internal class ComicImageScheduler(
    private val scope: CoroutineScope,
    foregroundConcurrency: Int = 3,
    private val prefetchConcurrency: Int = 2,
) {
    private val foregroundPermits = Semaphore(foregroundConcurrency.coerceAtLeast(1))
    private val workerLimit = prefetchConcurrency.coerceAtLeast(1)

    private val activeForeground = MutableStateFlow(0)
    private val stateMutex = Mutex()
    private val inFlight = HashMap<String, InFlightEntry>()
    private var prefetchJob: Job? = null

    private class InFlightEntry(
        val deferred: CompletableDeferred<String?>,
        val fromForeground: Boolean,
    )

    data class PrefetchItem(
        val key: String,
        val cachedLookup: () -> String?,
        val download: suspend () -> String?,
    )

    /**
     * 前台可见页加载：缓存命中秒返；未命中立即走高优通道（若已在下载则共享结果）。
     */
    suspend fun fetchForeground(
        key: String,
        cachedLookup: () -> String?,
        download: suspend () -> String?,
    ): String? {
        cachedLookup()?.let { return it }
        incrementForeground(1)
        try {
            repeat(2) { attempt ->
                cachedLookup()?.let { return it }
                val outcome = runSingleFlight(
                    key = key,
                    isForeground = true,
                    cachedLookup = cachedLookup,
                    download = download,
                )
                if (outcome.path != null) return outcome.path
                // 若搭车等待的是一个后台预下载任务且它中途被取消，立刻由前台自己接管重试一次
                if (!(outcome.joinedBackground && attempt == 0)) return null
            }
            return null
        } finally {
            withContext(NonCancellable) {
                incrementForeground(-1)
            }
        }
    }

    /**
     * 启动新的有序后台预下载窗口（自动取消上一轮未完成的预下载队列）。
     */
    fun schedulePrefetch(items: List<PrefetchItem>) {
        prefetchJob?.cancel()
        if (items.isEmpty()) {
            prefetchJob = null
            return
        }
        val nextIndex = AtomicInteger(0)
        val workers = minOf(workerLimit, items.size)
        prefetchJob = scope.launch {
            repeat(workers) {
                launch {
                    while (true) {
                        val idx = nextIndex.getAndIncrement()
                        if (idx >= items.size) break
                        val item = items[idx]
                        if (item.cachedLookup() != null) continue
                        // 等所有前台可见页下载完成再发新后台请求，不与首屏抢连接和带宽
                        activeForeground.first { it == 0 }
                        if (item.cachedLookup() != null) continue
                        runSingleFlight(
                            key = item.key,
                            isForeground = false,
                            cachedLookup = item.cachedLookup,
                            download = item.download,
                        )
                    }
                }
            }
        }
    }

    /** 取消当前后台预下载队列（切章 / 换书 / 退出漫画阅读器时调用） */
    fun cancelPrefetch() {
        prefetchJob?.cancel()
        prefetchJob = null
    }

    private data class FlightOutcome(
        val path: String?,
        val joinedBackground: Boolean,
    )

    private suspend fun runSingleFlight(
        key: String,
        isForeground: Boolean,
        cachedLookup: () -> String?,
        download: suspend () -> String?,
    ): FlightOutcome {
        var created: InFlightEntry? = null
        val target: InFlightEntry = stateMutex.withLock {
            inFlight[key]?.let { return@withLock it }
            InFlightEntry(CompletableDeferred(), fromForeground = isForeground).also {
                inFlight[key] = it
                created = it
            }
        }

        val mine = created
        if (mine == null) {
            return FlightOutcome(
                path = target.deferred.await(),
                joinedBackground = !target.fromForeground,
            )
        }

        var result: String? = null
        try {
            result = if (isForeground) {
                foregroundPermits.withPermit {
                    cachedLookup() ?: safeDownload(download)
                }
            } else {
                cachedLookup() ?: safeDownload(download)
            }
            return FlightOutcome(path = result, joinedBackground = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return FlightOutcome(path = null, joinedBackground = false)
        } finally {
            withContext(NonCancellable) {
                stateMutex.withLock {
                    if (inFlight[key] === mine) inFlight.remove(key)
                }
                if (!mine.deferred.isCompleted) {
                    mine.deferred.complete(result)
                }
            }
        }
    }

    private suspend fun safeDownload(download: suspend () -> String?): String? =
        try {
            download()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }

    private suspend fun incrementForeground(delta: Int) {
        stateMutex.withLock {
            activeForeground.value = (activeForeground.value + delta).coerceAtLeast(0)
        }
    }
}
