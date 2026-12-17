package io.legado.app.model.comic

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class ComicImageSchedulerTest {

    @Test
    fun `foreground blocks prefetch and prefetch resumes strictly in page order`() = runBlocking {
        withTimeout(5_000) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                // 后台 worker=1 便于验证严格按页序领取任务
                val scheduler = ComicImageScheduler(
                    scope = scope,
                    foregroundConcurrency = 3,
                    prefetchConcurrency = 1,
                )
                val fgStarted = CompletableDeferred<Unit>()
                val releaseFg = CompletableDeferred<Unit>()
                val prefetchOrder = Collections.synchronizedList(mutableListOf<String>())
                val allPrefetchDone = CompletableDeferred<Unit>()

                val fgJob = async(Dispatchers.Default) {
                    scheduler.fetchForeground(
                        key = "page-1",
                        cachedLookup = { null },
                        download = {
                            fgStarted.complete(Unit)
                            releaseFg.await()
                            "/cache/page-1.webp"
                        },
                    )
                }

                // 等前台下载已进入高优通道后再派发后台预下载
                fgStarted.await()
                val prefetchKeys = listOf("page-2", "page-3", "page-4")
                scheduler.schedulePrefetch(
                    prefetchKeys.map { key ->
                        ComicImageScheduler.PrefetchItem(
                            key = key,
                            cachedLookup = { null },
                            download = {
                                prefetchOrder.add(key)
                                if (prefetchOrder.size == prefetchKeys.size) {
                                    allPrefetchDone.complete(Unit)
                                }
                                "/cache/$key.webp"
                            },
                        )
                    },
                )

                // 前台未结束前，后台必须让路，不能偷跑任何请求
                delay(120)
                assertTrue("前台下载期间不应发起后台预下载，实际已发起: $prefetchOrder", prefetchOrder.isEmpty())

                // 释放前台后，前台拿到结果且后台按严格页序依次完成
                releaseFg.complete(Unit)
                assertEquals("/cache/page-1.webp", fgJob.await())
                allPrefetchDone.await()
                assertEquals(prefetchKeys, prefetchOrder)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun `single flight deduplicates concurrent downloads for same key`() = runBlocking {
        withTimeout(5_000) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val scheduler = ComicImageScheduler(scope = scope)
                val downloadCalls = AtomicInteger(0)
                val started = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()

                val first = async(Dispatchers.Default) {
                    scheduler.fetchForeground(
                        key = "page-1",
                        cachedLookup = { null },
                        download = {
                            downloadCalls.incrementAndGet()
                            started.complete(Unit)
                            release.await()
                            "/cache/page-1.webp"
                        },
                    )
                }
                started.await()

                val second = async(Dispatchers.Default) {
                    scheduler.fetchForeground(
                        key = "page-1",
                        cachedLookup = { null },
                        download = {
                            downloadCalls.incrementAndGet()
                            "/cache/should-not-run.webp"
                        },
                    )
                }
                // 给 second 充分时间进入单飞等待队列
                delay(60)
                release.complete(Unit)

                assertEquals("/cache/page-1.webp", first.await())
                assertEquals("/cache/page-1.webp", second.await())
                assertEquals(1, downloadCalls.get())
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun `foreground takes over when joined background prefetch is cancelled`() = runBlocking {
        withTimeout(5_000) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val scheduler = ComicImageScheduler(
                    scope = scope,
                    foregroundConcurrency = 2,
                    prefetchConcurrency = 1,
                )
                val bgStarted = CompletableDeferred<Unit>()
                val bgBlocked = CompletableDeferred<Unit>()
                val bgCancelled = CompletableDeferred<Unit>()
                val fgDownloadCalls = AtomicInteger(0)

                scheduler.schedulePrefetch(
                    listOf(
                        ComicImageScheduler.PrefetchItem(
                            key = "page-2",
                            cachedLookup = { null },
                            download = {
                                bgStarted.complete(Unit)
                                try {
                                    bgBlocked.await()
                                    "/cache/from-bg.webp"
                                } catch (e: CancellationException) {
                                    bgCancelled.complete(Unit)
                                    throw e
                                }
                            },
                        ),
                    ),
                )
                bgStarted.await()

                // 前台请求同一张正在后台下载的图（先搭车）
                val fgJob = async(Dispatchers.Default) {
                    scheduler.fetchForeground(
                        key = "page-2",
                        cachedLookup = { null },
                        download = {
                            fgDownloadCalls.incrementAndGet()
                            "/cache/from-fg-takeover.webp"
                        },
                    )
                }
                // 等待前台挂到同一个 inFlight 上
                delay(60)

                // 模拟切窗口/取消后台预下载：前台应自动接管并成功返回
                scheduler.cancelPrefetch()
                bgCancelled.await()

                assertEquals("/cache/from-fg-takeover.webp", fgJob.await())
                assertEquals(1, fgDownloadCalls.get())
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun `new prefetch window cancels stale items and cancelled foreground does not leak counter`() = runBlocking {
        withTimeout(5_000) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val scheduler = ComicImageScheduler(
                    scope = scope,
                    foregroundConcurrency = 2,
                    prefetchConcurrency = 1,
                )

                // 1. 前台任务被中途取消后，不能泄漏 activeForeground 导致后续后台永久挂起
                val fgStarted = CompletableDeferred<Unit>()
                val fgNeverDone = CompletableDeferred<Unit>()
                val fgJob = async(Dispatchers.Default) {
                    scheduler.fetchForeground(
                        key = "page-cancel",
                        cachedLookup = { null },
                        download = {
                            fgStarted.complete(Unit)
                            fgNeverDone.await()
                            "/cache/never.webp"
                        },
                    )
                }
                fgStarted.await()
                fgJob.cancel()
                runCatching { fgJob.await() }

                // 2. 启动旧预下载队列（第 1 项阻塞，第 2 项排队），随后用新窗口替换
                val oldFirstStarted = CompletableDeferred<Unit>()
                val oldSecondExecuted = AtomicInteger(0)
                val newWindowDone = CompletableDeferred<Unit>()

                scheduler.schedulePrefetch(
                    listOf(
                        ComicImageScheduler.PrefetchItem(
                            key = "old-1",
                            cachedLookup = { null },
                            download = {
                                oldFirstStarted.complete(Unit)
                                CompletableDeferred<Unit>().await()
                                "/cache/old-1.webp"
                            },
                        ),
                        ComicImageScheduler.PrefetchItem(
                            key = "old-2",
                            cachedLookup = { null },
                            download = {
                                oldSecondExecuted.incrementAndGet()
                                "/cache/old-2.webp"
                            },
                        ),
                    ),
                )
                oldFirstStarted.await()

                scheduler.schedulePrefetch(
                    listOf(
                        ComicImageScheduler.PrefetchItem(
                            key = "new-1",
                            cachedLookup = { null },
                            download = {
                                newWindowDone.complete(Unit)
                                "/cache/new-1.webp"
                            },
                        ),
                    ),
                )

                // 若前台取消没泄漏计数，新窗口应立刻顺利执行
                newWindowDone.await()
                assertEquals(0, oldSecondExecuted.get())
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun `cached lookup returns immediately without triggering download`() = runBlocking {
        withTimeout(5_000) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val scheduler = ComicImageScheduler(scope = scope)
                var downloaded = false
                val path = scheduler.fetchForeground(
                    key = "page-cached",
                    cachedLookup = { "/cache/already-there.webp" },
                    download = {
                        downloaded = true
                        "/cache/re-downloaded.webp"
                    },
                )
                assertEquals("/cache/already-there.webp", path)
                assertFalse(downloaded)
            } finally {
                scope.cancel()
            }
        }
    }
}
