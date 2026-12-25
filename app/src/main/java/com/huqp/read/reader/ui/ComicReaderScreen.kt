package com.huqp.read.reader.ui

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.NavigateBefore
import androidx.compose.material.icons.outlined.NavigateNext
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.huqp.read.offline.OfflineCacheSheet
import com.huqp.read.offline.OfflineDownloadManager
import com.huqp.read.reader.history.ReadingHistoryStore
import com.huqp.read.reader.library.OnlineLibrary
import com.huqp.read.reader.model.ReaderBook
import com.huqp.read.reader.prefs.ReaderPreferences
import com.huqp.read.reader.prefs.ReadingProgress
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import io.legado.app.LegadoEngine
import io.legado.app.model.comic.ComicChapter
import io.legado.app.model.comic.ComicPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * 漫画（图片书）阅读页。
 *
 * - 纵向连续滚动，图片按屏宽铺满，页与页之间无缝（长条图也不会被裁）
 * - 单击：显示/隐藏工具栏；双击：把当前页放大到全屏（双指缩放、拖动）
 * - 工具栏：目录 / 上一章 / 页码 / 下一章，目录复用文字阅读器的抽屉
 * - 进度：与文字书共用 [ReadingProgress]（chapterIndex + 章内页号 + 全书百分比）
 * - 每页优先用引擎已缓存的本地文件，未缓存时按需下载（带书源 header + 图片解密）
 */
@Composable
fun ComicReaderScreen(
    book: ReaderBook,
    onBack: () -> Unit,
    /** 目录跳章：非空时从该章第 1 页开始，否则恢复上次阅读位置 */
    initialChapterIndex: Int? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current

    if (book.chapterCount <= 0) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppTheme.colors.background),
            contentAlignment = Alignment.Center,
        ) {
            Text("本书暂无章节", color = AppTheme.colors.secondaryText)
        }
        return
    }

    // 隐藏系统栏（退出阅读页时恢复，同时取消残留的后台漫画预下载）
    DisposableEffect(book.id) {
        val window = (view.context as Activity).window
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            book.onComicPrefetchCancel?.invoke()
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val prefs = remember { ReaderPreferences(context.applicationContext) }
    val historyStore = remember { ReadingHistoryStore.get(context.applicationContext) }
    // 与文字阅读器一致：等 DataStore 首次发射后再渲染，避免默认值把恢复的位置冲掉
    val settingsOrNull by prefs.settings.collectAsState(initial = null)
    val loadedSettings = settingsOrNull
    if (loadedSettings == null) {
        Box(Modifier.fillMaxSize().background(AppTheme.colors.background))
        return
    }
    val palette = rememberReaderPalette(loadedSettings)

    var chapterIndex by rememberSaveable { mutableIntStateOf(0) }
    var pageIndex by rememberSaveable { mutableIntStateOf(0) }
    var progressRestored by remember { mutableStateOf(false) }
    var toolbarVisible by remember { mutableStateOf(false) }
    var catalogVisible by remember { mutableStateOf(false) }
    var cacheSheetVisible by remember { mutableStateOf(false) }
    var zoomPage by remember { mutableStateOf<ComicPage?>(null) }
    val cacheVersion by OfflineDownloadManager.cacheVersion.collectAsState()
    var cachedChapters by remember(book.id) { mutableStateOf<Set<Int>>(emptySet()) }
    LaunchedEffect(book.id, book.isOnline, cacheVersion, catalogVisible) {
        if (book.isOnline && OnlineLibrary.isOnlineId(book.id)) {
            cachedChapters = runCatching {
                LegadoEngine.getCachedChapterIndices(OnlineLibrary.bookUrlOf(book.id))
            }.getOrDefault(emptySet())
        }
    }

    var comicChapter by remember { mutableStateOf<ComicChapter?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }

    // 恢复阅读位置（只做一次）
    LaunchedEffect(Unit) {
        val saved = runCatching { prefs.progress(book.id).first() }.getOrNull()
        chapterIndex = (initialChapterIndex ?: saved?.chapterIndex ?: 0)
            .coerceIn(0, book.chapterCount - 1)
        pageIndex = (if (initialChapterIndex != null) 0 else saved?.pageIndex ?: 0)
            .coerceAtLeast(0)
        progressRestored = true
    }

    // 拉当前章图片列表（等进度恢复完再拉，避免为第 1 章白跑一次再被取消）
    LaunchedEffect(progressRestored, chapterIndex, retryTick) {
        if (!progressRestored) return@LaunchedEffect
        val loader = book.comicLoader ?: return@LaunchedEffect
        loading = true
        loadError = null
        val result = runCatching { loader(chapterIndex) }
        // 换章/退出导致的取消不能当成"加载失败"显示出来
        if (result.exceptionOrNull() is CancellationException) return@LaunchedEffect
        val loaded = result.getOrNull()
        comicChapter = loaded
        if (loaded == null || loaded.pages.isEmpty()) {
            loadError = result.exceptionOrNull()?.localizedMessage
                ?.takeIf { it.isNotBlank() }
                ?: "本章没有解析到图片，可能是书源规则失效"
        }
        loading = false
    }

    val pages = comicChapter?.pages.orEmpty()
    // 每章一个滚动状态；换章重建，从该章第 1 页开始。
    // key 带 progressRestored：恢复存档前 pageIndex 还是 0，恢复后必须重建才能落到上次的位置
    val listState: LazyListState = key(chapterIndex, progressRestored) {
        rememberLazyListState(
            initialFirstVisibleItemIndex = if (progressRestored) pageIndex else 0,
        )
    }

    // 进入漫画阅读器即记录历史（进入阅读器才记）
    LaunchedEffect(progressRestored, book.id) {
        if (!progressRestored) return@LaunchedEffect
        val saved = runCatching { prefs.progress(book.id).first() }.getOrNull()
        val fallbackFraction = saved?.resolveFraction(book.chapterCount)
            ?: if (book.chapterCount > 0) chapterIndex.toFloat() / book.chapterCount else 0f
        historyStore.record(
            book = book,
            chapterIndex = chapterIndex,
            chapterTitle = book.chapters.getOrNull(chapterIndex)?.title.orEmpty(),
            pageIndex = pageIndex,
            fraction = fallbackFraction,
            chapterCount = book.chapterCount,
        )
    }

    // 滚动即记进度（页号 + 全书百分比）
    LaunchedEffect(chapterIndex, pages, progressRestored) {
        if (pages.isEmpty() || !progressRestored) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                val current = index.coerceIn(0, pages.lastIndex)
                pageIndex = current
                val fraction = (chapterIndex + (current + 1f) / pages.size) / book.chapterCount
                val now = System.currentTimeMillis()
                prefs.saveProgress(
                    book.id,
                    ReadingProgress(
                        chapterIndex = chapterIndex,
                        pageIndex = current,
                        fraction = fraction.coerceIn(0f, 1f),
                        updatedAt = now,
                        chapterCount = book.chapterCount,
                    ),
                )
                historyStore.record(
                    book = book,
                    chapterIndex = chapterIndex,
                    chapterTitle = book.chapters.getOrNull(chapterIndex)?.title.orEmpty(),
                    pageIndex = current,
                    fraction = fraction.coerceIn(0f, 1f),
                    chapterCount = book.chapterCount,
                    nowMs = now,
                )
            }
    }

    // 滑动窗口有序预下载：略延迟 250ms 让首屏可见页先进入高优通道，快速滑动时自动跳过中间页
    LaunchedEffect(chapterIndex, pages, progressRestored) {
        if (pages.isEmpty() || !progressRestored) return@LaunchedEffect
        snapshotFlow {
            val first = listState.firstVisibleItemIndex.coerceIn(0, pages.lastIndex)
            listState.layoutInfo.visibleItemsInfo
                .asSequence()
                .map { it.index }
                .filter { it in pages.indices }
                .maxOrNull()
                ?: first
        }
            .distinctUntilChanged()
            .collectLatest { anchor ->
                delay(COMIC_PREFETCH_DEBOUNCE_MS)
                val prefetchStart = (anchor + 1).coerceAtMost(pages.size)
                val prefetchEnd = (anchor + 1 + COMIC_PREFETCH_WINDOW).coerceAtMost(pages.size)
                if (prefetchStart < prefetchEnd) {
                    book.comicPrefetcher?.invoke(
                        pages.subList(prefetchStart, prefetchEnd).map { it.url },
                    )
                }
            }
    }

    fun goChapter(target: Int) {
        val next = target.coerceIn(0, book.chapterCount - 1)
        if (next == chapterIndex) return
        pageIndex = 0
        chapterIndex = next
        toolbarVisible = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        when {
            loading -> CenterHint(palette, "正在获取本章图片…", showSpinner = true)

            !progressRestored -> CenterHint(palette, "", showSpinner = true)

            loadError != null -> CenterHint(
                palette = palette,
                text = loadError.orEmpty(),
                actionLabel = "重试",
                onAction = { retryTick++ },
            )

            pages.isEmpty() -> CenterHint(
                palette = palette,
                text = "本章没有图片",
                actionLabel = "重试",
                onAction = { retryTick++ },
            )

            else -> LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(pages) {
                        detectTapGestures(
                            onTap = { toolbarVisible = !toolbarVisible },
                            onDoubleTap = {
                                val index = listState.firstVisibleItemIndex
                                    .coerceIn(0, pages.lastIndex)
                                zoomPage = pages.getOrNull(index)
                            },
                        )
                    },
            ) {
                itemsIndexed(pages, key = { _, page -> page.url }) { index, page ->
                    ComicImagePage(
                        pageLoader = book.comicPageLoader,
                        page = page,
                        pageNumber = index + 1,
                        palette = palette,
                    )
                }
                item {
                    ChapterEndHint(
                        palette = palette,
                        hasNext = chapterIndex + 1 < book.chapterCount,
                        onNext = { goChapter(chapterIndex + 1) },
                    )
                }
            }
        }

        // 页码浮标（工具栏隐藏时也能看到位置）
        if (!toolbarVisible && pages.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp)
                    .background(palette.text.copy(alpha = 0.10f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "${pageIndex + 1} / ${pages.size}",
                    style = AppType.readerMeta,
                    color = palette.secondary,
                )
            }
        }

        AnimatedVisibility(
            visible = toolbarVisible,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            ReaderTopBar(title = book.title, palette = palette, onBack = onBack)
        }

        AnimatedVisibility(
            visible = toolbarVisible,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ComicBottomBar(
                palette = palette,
                chapterTitle = book.chapters.getOrNull(chapterIndex)?.title.orEmpty(),
                pageLabel = "${(pageIndex + 1).coerceAtMost(pages.size)} / ${pages.size}",
                canPrevChapter = chapterIndex > 0,
                canNextChapter = chapterIndex + 1 < book.chapterCount,
                onToc = { catalogVisible = true },
                onPrevChapter = { goChapter(chapterIndex - 1) },
                onNextChapter = { goChapter(chapterIndex + 1) },
            )
        }

        ReaderCatalogDrawer(
            visible = catalogVisible,
            chapters = book.chapters,
            currentIndex = chapterIndex,
            palette = palette,
            cachedChapters = if (book.isOnline) cachedChapters else null,
            onOpenCacheSheet = if (book.isOnline) {
                {
                    catalogVisible = false
                    toolbarVisible = false
                    cacheSheetVisible = true
                }
            } else null,
            onJump = { index ->
                catalogVisible = false
                goChapter(index)
            },
            onDismiss = { catalogVisible = false },
        )

        if (cacheSheetVisible && book.isOnline) {
            OfflineCacheSheet(
                book = book,
                currentChapterIndex = chapterIndex,
                cachedCount = cachedChapters.size,
                onDismiss = { cacheSheetVisible = false },
            )
        }
    }

    zoomPage?.let { page ->
        ComicZoomDialog(
            pageLoader = book.comicPageLoader,
            page = page,
            onDismiss = { zoomPage = null },
        )
    }
}

/** 单页：优先本地缓存文件，未缓存按需下载；失败可点重试 */
@Composable
private fun ComicImagePage(
    pageLoader: (suspend (String) -> String?)?,
    page: ComicPage,
    pageNumber: Int,
    palette: ReaderPalette,
) {
    val context = LocalContext.current
    var localPath by remember(page.url) { mutableStateOf(page.localPath) }
    var failed by remember(page.url) { mutableStateOf(false) }
    var attempt by remember(page.url) { mutableIntStateOf(0) }

    LaunchedEffect(page.url, attempt) {
        if (localPath != null) return@LaunchedEffect
        failed = false
        // 前台可见页直接走引擎高优通道；偶发抖动再补试一次
        repeat(2) { round ->
            val path = try {
                pageLoader?.invoke(page.url)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (path != null) {
                localPath = path
                return@LaunchedEffect
            }
            if (round == 0) delay(400L)
        }
        failed = true
    }

    val placeholderColor = palette.text.copy(alpha = 0.06f)
    val path = localPath
    Box(modifier = Modifier.fillMaxWidth()) {
        when {
            failed -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f)
                    .background(placeholderColor)
                    .clickable {
                        path?.let { runCatching { File(it).delete() } }
                        localPath = null
                        failed = false
                        attempt++
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "第 $pageNumber 页加载失败\n点击重试",
                    style = AppType.readerChrome,
                    color = palette.secondary,
                )
            }

            path != null -> AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(File(path))
                    // 文件已在引擎缓存里，再进 coil 磁盘缓存等于双份占用
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build(),
                contentDescription = "第 $pageNumber 页",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth(),
                onError = { failed = true },
            )

            else -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f)
                    .background(placeholderColor),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = palette.secondary,
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}

/** 章末：读完本章给下一章入口（最后一章给结束提示） */
@Composable
private fun ChapterEndHint(palette: ReaderPalette, hasNext: Boolean, onNext: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (hasNext) {
            Box(
                modifier = Modifier
                    .background(palette.text.copy(alpha = 0.08f), CircleShape)
                    .clickable(onClick = onNext)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            ) {
                Text("已读完本章 · 点此进入下一章", style = AppType.readerChrome, color = palette.text)
            }
        } else {
            Text("— 已是本书最后一章 —", style = AppType.readerMeta, color = palette.secondary)
        }
    }
}

/** 底部工具栏：目录 / 上一章 / 页码 / 下一章 */
@Composable
private fun ComicBottomBar(
    palette: ReaderPalette,
    chapterTitle: String,
    pageLabel: String,
    canPrevChapter: Boolean,
    canNextChapter: Boolean,
    onToc: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.background.copy(alpha = 0.97f))
            .padding(bottom = 8.dp),
    ) {
        Text(
            text = chapterTitle,
            style = AppType.readerMeta,
            color = palette.secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ComicBarItem(
                icon = { Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, "目录", tint = palette.text) },
                label = "目录",
                enabled = true,
                palette = palette,
                onClick = onToc,
            )
            ComicBarItem(
                icon = { Icon(Icons.Outlined.NavigateBefore, "上一章", tint = palette.text) },
                label = "上一章",
                enabled = canPrevChapter,
                palette = palette,
                onClick = onPrevChapter,
            )
            Text(
                text = pageLabel,
                style = AppType.readerChrome,
                color = palette.secondary,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            ComicBarItem(
                icon = { Icon(Icons.Outlined.NavigateNext, "下一章", tint = palette.text) },
                label = "下一章",
                enabled = canNextChapter,
                palette = palette,
                onClick = onNextChapter,
            )
        }
    }
}

@Composable
private fun ComicBarItem(
    icon: @Composable () -> Unit,
    label: String,
    enabled: Boolean,
    palette: ReaderPalette,
    onClick: () -> Unit,
) {
    val alpha = if (enabled) 1f else 0.35f
    Column(
        modifier = Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.graphicsLayer(alpha = alpha)) { icon() }
        Spacer(Modifier.height(2.dp))
        Text(label, style = AppType.readerTabLabel, color = palette.text.copy(alpha = alpha))
    }
}

/** 居中提示：加载中 / 空 / 失败重试 */
@Composable
private fun CenterHint(
    palette: ReaderPalette,
    text: String,
    showSpinner: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showSpinner) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                color = palette.secondary,
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.height(14.dp))
        }
        if (text.isNotEmpty()) {
            Text(
                text = text,
                style = AppType.body,
                color = palette.secondary,
                modifier = Modifier.padding(horizontal = 36.dp),
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .background(palette.text.copy(alpha = 0.08f), CircleShape)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 26.dp, vertical = 9.dp),
            ) {
                Text(actionLabel, style = AppType.readerChrome, color = palette.text)
            }
        }
    }
}

/** 全屏查看：双指缩放 + 拖动，右上角关闭 */
@Composable
private fun ComicZoomDialog(
    pageLoader: (suspend (String) -> String?)?,
    page: ComicPage,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var path by remember(page.url) { mutableStateOf(page.localPath) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(page.url) {
        if (path == null) {
            path = pageLoader?.let { runCatching { it(page.url) }.getOrNull() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        offset = if (scale > 1f) offset + pan else Offset.Zero
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            path?.let { filePath ->
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(File(filePath))
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
                )
            } ?: CircularProgressIndicator(color = Color.White)

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp),
            ) {
                Icon(Icons.Outlined.ZoomOutMap, contentDescription = "关闭", tint = Color.White)
            }
        }
    }
}

/** 漫画滚动时的向后预下载页数窗口 */
private const val COMIC_PREFETCH_WINDOW = 6

/** 触发后台预下载前的防抖延迟：让当前屏可见页先占住高优通道，快速滚动时跳过中间页 */
private const val COMIC_PREFETCH_DEBOUNCE_MS = 250L
