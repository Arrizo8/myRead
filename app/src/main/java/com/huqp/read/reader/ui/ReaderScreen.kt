package com.huqp.read.reader.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.os.BatteryManager
import android.text.TextPaint
import android.util.TypedValue
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.huqp.read.offline.OfflineCacheSheet
import com.huqp.read.offline.OfflineDownloadManager
import com.huqp.read.reader.history.ReadingHistoryStore
import com.huqp.read.reader.model.ReaderBook
import io.legado.app.LegadoEngine
import com.huqp.read.reader.library.OnlineLibrary
import com.huqp.read.reader.pagination.ReaderPage
import com.huqp.read.reader.pagination.TextPaginator
import com.huqp.read.reader.prefs.PageTurnMode
import com.huqp.read.reader.prefs.ReaderPreferences
import com.huqp.read.reader.prefs.ReadingProgress
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 一页的完整视图数据（正文 + 页眉标题 + 页脚进度标签） */
private data class PageView(
    val page: ReaderPage?,
    /** 页眉：章节第一页显示书名，其余页显示章节名 */
    val headerTitle: String,
    /** 页脚左侧：全书页码进度（如 3037/3053） */
    val progressLabel: String,
)

/**
 * R2/R3 沉浸式阅读页。
 *
 * - 全屏正文，隐藏系统栏；页眉小字章节名，页脚页码
 * - 卷页曲面铺满全屏：页眉/正文/页脚作为整页快照一起卷（iOS 图书同款）
 * - 左 1/3 点击上一页、右 1/3 下一页、中间 1/3 唤起/隐藏工具栏
 * - 任意位置按住拖动：仿真卷页跟手翻页（legado 移植，见 [CurlPageState]）
 * - 章末再翻进下一章，章首回翻到上一章末页
 */
@Composable
fun ReaderScreen(
    book: ReaderBook,
    onBack: () -> Unit,
    /** 指定起始章（目录跳章）：为 null 时从 DataStore 恢复上次阅读位置（R6） */
    initialChapterIndex: Int? = null,
    onSwitchSource: ((chapterIndex: Int?, chapterTitle: String?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // 目录为空兜底：0 章时恢复进度会执行 coerceIn(0, -1) 抛 IllegalArgumentException 直接崩溃
    if (book.chapters.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppTheme.colors.background),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("本书暂无章节", color = AppTheme.colors.secondaryText)
                if (onSwitchSource != null) {
                    TextButton(onClick = { onSwitchSource(initialChapterIndex, null) }) {
                        Text("换源", color = AppTheme.colors.accent)
                    }
                }
            }
        }
        return
    }

    // 隐藏系统栏（退出阅读页时恢复）
    DisposableEffect(Unit) {
        val window = (view.context as Activity).window
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }

    // 阅读偏好（R0 DataStore）：字号/行距改动后整本重新分页。
    // 初值 null：等 DataStore 首次发射后再渲染正文，避免默认值 → 真实值两次发射
    // 把刚恢复的阅读位置冲掉（R6 进度记忆的前提）。
    val prefs = remember { ReaderPreferences(context.applicationContext) }
    val historyStore = remember { ReadingHistoryStore.get(context.applicationContext) }
    val settingsOrNull by prefs.settings.collectAsState(initial = null)
    val loadedSettings = settingsOrNull
    if (loadedSettings == null) {
        Box(
            Modifier
                .fillMaxSize()
                .background(AppTheme.colors.background),
        )
        return
    }
    val settings = loadedSettings
    val palette = rememberReaderPalette(settings)

    var chapterIndex by rememberSaveable(book.id, initialChapterIndex) { mutableIntStateOf(0) }
    var pageIndex by rememberSaveable(book.id, initialChapterIndex) { mutableIntStateOf(0) }
    /** 是否已从 DataStore 恢复过阅读位置（恢复前不写回，防止覆盖存档） */
    var progressRestored by remember(book.id, initialChapterIndex) { mutableStateOf(false) }
    LaunchedEffect(book.id, initialChapterIndex) {
        val saved = prefs.progress(book.id).first()
        chapterIndex = (initialChapterIndex ?: saved?.chapterIndex ?: 0)
            .coerceIn(0, book.chapterCount - 1)
        pageIndex = (if (initialChapterIndex == null) saved?.pageIndex ?: 0 else 0).coerceAtLeast(0)
        progressRestored = true
    }
    var toolbarVisible by remember { mutableStateOf(false) }
    var settingsPanelVisible by remember { mutableStateOf(false) }
    var catalogVisible by remember { mutableStateOf(false) }
    var cacheSheetVisible by remember { mutableStateOf(false) }
    val cacheVersion by OfflineDownloadManager.cacheVersion.collectAsState()
    var cachedChapters by remember(book.id) { mutableStateOf<Set<Int>>(emptySet()) }
    LaunchedEffect(book.id, book.isOnline, cacheVersion, catalogVisible) {
        if (book.isOnline && OnlineLibrary.isOnlineId(book.id)) {
            cachedChapters = runCatching {
                LegadoEngine.getCachedChapterIndices(OnlineLibrary.bookUrlOf(book.id))
            }.getOrDefault(emptySet())
        }
    }
    /** 跨章回翻时，等上一章分页完成后跳到其末页 */
    var pendingJumpToLastPage by remember { mutableStateOf(false) }
    /** 滚动模式显式跳转版本号（初始恢复 / 目录跳章 / 切入滚动 / 排版重排） */
    var scrollJumpToken by remember(book.id) { mutableIntStateOf(0) }
    /** 排版参数变化前的阅读锚点，重排完成后定位到同一段 */
    var pendingAnchorChapter by remember(book.id) { mutableIntStateOf(-1) }
    var pendingAnchorCharOffset by remember(book.id) { mutableIntStateOf(-1) }
    var lastCurrentPages by remember(book.id) { mutableStateOf<Pair<Int, List<ReaderPage>>?>(null) }

    // 滑杆拖动中的临时预览态（拖动实时重排当前章，松手写回 DataStore）
    var liveLineSpacing by remember(settings.lineSpacing) { mutableFloatStateOf(settings.lineSpacing) }
    var liveLetterSpacing by remember(settings.letterSpacing) { mutableFloatStateOf(settings.letterSpacing) }

    /** 顶部「书架」状态：null = 还没查完；true 已在书架；false 未加入（可一键加入） */
    var onShelf by remember(book.id) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(book.id) {
        onShelf = runCatching { OnlineLibrary.isOnShelf(book.id) }.getOrDefault(true)
    }

    val curlState = remember { CurlPageState(scope) }
    val slideState = remember { SlidePageState(scope) }

    val paint = remember(settings.fontSize, palette.text) {
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, settings.fontSize, context.resources.displayMetrics,
            )
            color = palette.text.toArgb()
        }
    }
    val lineHeightPx = paint.textSize * liveLineSpacing

    // 章节首页的大号加粗章标题（番茄同款）：正文 1.3 倍字号
    val titlePaint = remember(settings.fontSize, palette.text) {
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                settings.fontSize * 1.3f,
                context.resources.displayMetrics,
            )
            color = palette.text.toArgb()
        }
    }
    val titleLineHeightPx = titlePaint.textSize * 1.3f
    /** 标题与正文之间空一行 */
    val titleGapPx = lineHeightPx

    // 字号/行距/字距变化时记录当前页起始字符偏移，避免重排跳行
    val typographySignature = Triple(settings.fontSize, liveLineSpacing, liveLetterSpacing)
    var lastTypographySignature by remember(book.id) { mutableStateOf(typographySignature) }
    if (typographySignature != lastTypographySignature) {
        lastTypographySignature = typographySignature
        val prev = lastCurrentPages
        if (prev != null && prev.first == chapterIndex && prev.second.isNotEmpty()) {
            pendingAnchorChapter = chapterIndex
            pendingAnchorCharOffset = chapterCharOffsetForPage(prev.second, pageIndex)
            scrollJumpToken++
        }
    }

    val isScrollMode = settings.pageTurnMode == PageTurnMode.Scroll
    var lastPageTurnMode by remember(book.id) { mutableStateOf(settings.pageTurnMode) }
    if (settings.pageTurnMode != lastPageTurnMode) {
        lastPageTurnMode = settings.pageTurnMode
        if (settings.pageTurnMode == PageTurnMode.Scroll) {
            scrollJumpToken++
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        val contentWidthPx = (constraints.maxWidth - with(density) { 20.dp.roundToPx() } * 2)
            .coerceAtLeast(1)
        val contentHeightPx = (
            constraints.maxHeight - with(density) {
                44.dp.roundToPx() + 48.dp.roundToPx() + 8.dp.roundToPx() * 2
            }
        ).coerceAtLeast(1)

        val pageCache = remember(
            book,
            lineHeightPx,
            liveLetterSpacing,
            paint.textSize,
            contentWidthPx,
            contentHeightPx,
        ) {
            mutableStateMapOf<Int, List<ReaderPage>>()
        }
        val knownChapterPageCounts = remember(pageCache) { mutableStateMapOf<Int, Int>() }
        val failedChapters = remember(book, pageCache) { mutableStateMapOf<Int, Unit>() }
        var retryTick by remember { mutableIntStateOf(0) }

        suspend fun paginateChapter(index: Int): List<ReaderPage>? =
            withContext(Dispatchers.Default) {
                val chapter = book.chapter(index)
                val onlineLoader = book.contentLoader
                val text = try {
                    if (onlineLoader != null) {
                        onlineLoader(index)?.takeIf { it.isNotBlank() } ?: return@withContext null
                    } else {
                        book.localContentLoader?.invoke(index) ?: chapter.text
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return@withContext null
                }
                val paragraphs = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
                TextPaginator(
                    paint = TextPaint(paint),
                    contentWidthPx = contentWidthPx,
                    contentHeightPx = contentHeightPx,
                    lineHeightPx = lineHeightPx,
                    letterSpacingEm = liveLetterSpacing,
                    titlePaint = TextPaint(titlePaint),
                    titleLineHeightPx = titleLineHeightPx,
                    titleGapPx = titleGapPx,
                ).paginate(paragraphs, chapterTitle = chapter.title).takeIf { it.isNotEmpty() }
            }

        // 只保留当前章与相邻章的排版结果；滚动模式下多预载 1 章保证快速滑动不断流。
        LaunchedEffect(pageCache, progressRestored, chapterIndex, isScrollMode, retryTick) {
            if (!progressRestored) return@LaunchedEffect
            val current = chapterIndex
            val wanted = if (isScrollMode) {
                listOf(current, current + 1, current - 1, current + 2, current - 2)
                    .filter { it in book.chapters.indices }
            } else {
                listOf(current, current + 1, current - 1).filter { it in book.chapters.indices }
            }
            pageCache.keys.filterNot { it in wanted }.forEach { pageCache.remove(it) }
            failedChapters.keys.filterNot { it in wanted }.forEach { failedChapters.remove(it) }
            for (index in wanted) {
                if (index in pageCache) continue
                if (index == current) failedChapters.remove(index)
                val pages = paginateChapter(index)
                if (pages == null) {
                    failedChapters[index] = Unit
                } else {
                    failedChapters.remove(index)
                    pageCache[index] = pages
                    knownChapterPageCounts[index] = pages.size
                }
            }
        }

        val currentPages = pageCache[chapterIndex]
        // 本地书首屏完成后防抖 300ms 逐章计算全书页码，避免拖动滑杆时反复全本重排。
        var canCountPages by remember(pageCache) { mutableStateOf(false) }
        LaunchedEffect(currentPages) {
            if (currentPages != null) canCountPages = true
        }
        var pageOffsets by remember(pageCache) { mutableStateOf<IntArray?>(null) }
        LaunchedEffect(pageCache, canCountPages) {
            if (book.isOnline || !canCountPages) return@LaunchedEffect
            delay(300L)
            val offsets = IntArray(book.chapterCount + 1)
            for (index in book.chapters.indices) {
                yield()
                val count = pageCache[index]?.size ?: paginateChapter(index)?.size ?: 0
                offsets[index + 1] = offsets[index] + count
            }
            pageOffsets = offsets
        }

        // 跨章回翻落点 / 排版参数变化后的字符偏移原位恢复
        LaunchedEffect(chapterIndex, currentPages, pendingJumpToLastPage) {
            if (currentPages != null) {
                if (pendingAnchorChapter == chapterIndex && pendingAnchorCharOffset >= 0) {
                    pageIndex = resolvePageIndexForCharOffset(currentPages, pendingAnchorCharOffset)
                    pendingAnchorChapter = -1
                    pendingAnchorCharOffset = -1
                    if (isScrollMode) scrollJumpToken++
                } else {
                    pageIndex = resolveReaderPageIndex(pageIndex, currentPages.size, pendingJumpToLastPage) ?: pageIndex
                }
                pendingJumpToLastPage = false
                lastCurrentPages = chapterIndex to currentPages
            }
        }

        LaunchedEffect(progressRestored, chapterIndex, pageIndex, currentPages, pendingJumpToLastPage) {
            if (!progressRestored || pendingJumpToLastPage) return@LaunchedEffect
            val fraction = readerProgressFraction(chapterIndex, pageIndex, currentPages?.size, book.chapterCount)
                ?: return@LaunchedEffect
            val now = System.currentTimeMillis()
            prefs.saveProgress(
                book.id,
                ReadingProgress(
                    chapterIndex = chapterIndex,
                    pageIndex = pageIndex,
                    fraction = fraction,
                    updatedAt = now,
                    chapterCount = book.chapterCount,
                ),
            )
            historyStore.record(
                book = book,
                chapterIndex = chapterIndex,
                chapterTitle = book.chapters.getOrNull(chapterIndex)?.title.orEmpty(),
                pageIndex = pageIndex,
                fraction = fraction,
                chapterCount = book.chapterCount,
                nowMs = now,
            )
        }

        // 进入阅读器立即写一条历史（即使在线章正文尚未加载完也能记住本次阅读入口）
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

        // 翻页回调：每次重组重新装配，保证闭包读到最新状态（卷页与平移共用）
        val hasNextPage = {
            val pages = pageCache[chapterIndex]
            pages?.let { pageIndex < it.lastIndex || chapterIndex < book.chapterCount - 1 }
                ?: (chapterIndex in failedChapters && chapterIndex < book.chapterCount - 1)
        }
        val hasPrevPage = { chapterIndex > 0 || (chapterIndex in pageCache && pageIndex > 0) }
        curlState.hasNext = hasNextPage
        curlState.hasPrev = hasPrevPage
        slideState.hasNext = hasNextPage
        slideState.hasPrev = hasPrevPage
        val commitTurn: (TurnDirection) -> Unit = { dir ->
            when (dir) {
                TurnDirection.NEXT -> {
                    val pages = pageCache[chapterIndex]
                    if (pages != null && pageIndex < pages.lastIndex) {
                        pageIndex++
                    } else if (chapterIndex < book.chapterCount - 1) {
                        chapterIndex++
                        pageIndex = 0
                        pendingJumpToLastPage = false
                    }
                }
                TurnDirection.PREV -> {
                    if (chapterIndex in pageCache && pageIndex > 0) {
                        pageIndex--
                    } else if (chapterIndex > 0) {
                        pendingJumpToLastPage = true
                        chapterIndex--
                    }
                }
                TurnDirection.NONE -> Unit
            }
        }
        curlState.onCommit = commitTurn
        slideState.onCommit = commitTurn

        // 三页视图数据：跨章边界从缓存取邻居章的末页/首页

        /** 页眉标题：章节第一页显示书名，其余页显示章节名 */
        fun headerTitle(chapter: Int, pageIndexInChapter: Int): String =
            if (pageIndexInChapter == 0) book.title else book.chapter(chapter).title

        /** 页脚进度：全书页码/全书总页数（本地书统计完取精确页数，在线书及统计前按已分页章节实时推算） */
        fun progressLabel(chapter: Int, page: Int): String {
            val (global, total) = resolveGlobalBookPage(
                chapterIndex = chapter,
                pageIndex = page,
                chapterCount = book.chapterCount,
                exactOffsets = pageOffsets,
                knownChapterPageCounts = knownChapterPageCounts,
            ) ?: return ""
            return "$global/$total"
        }

        val prevView = when {
            pageIndex > 0 -> PageView(
                page = pageCache[chapterIndex]?.getOrNull(pageIndex - 1),
                headerTitle = headerTitle(chapterIndex, pageIndex - 1),
                progressLabel = progressLabel(chapterIndex, pageIndex - 1),
            )
            chapterIndex > 0 -> {
                val lastPage = (pageCache[chapterIndex - 1]?.lastIndex ?: 0).coerceAtLeast(0)
                PageView(
                    page = pageCache[chapterIndex - 1]?.lastOrNull(),
                    headerTitle = headerTitle(chapterIndex - 1, lastPage),
                    progressLabel = progressLabel(chapterIndex - 1, lastPage),
                )
            }
            else -> PageView(null, "", "")
        }
        val curView = PageView(
            page = pageCache[chapterIndex]?.getOrNull(pageIndex),
            headerTitle = headerTitle(chapterIndex, pageIndex),
            progressLabel = progressLabel(chapterIndex, pageIndex),
        )
        val nextView = when {
            currentPages != null && pageIndex < currentPages.lastIndex -> PageView(
                page = currentPages[pageIndex + 1],
                headerTitle = headerTitle(chapterIndex, pageIndex + 1),
                progressLabel = progressLabel(chapterIndex, pageIndex + 1),
            )
            chapterIndex < book.chapterCount - 1 -> PageView(
                page = pageCache[chapterIndex + 1]?.firstOrNull(),
                headerTitle = headerTitle(chapterIndex + 1, 0),
                progressLabel = progressLabel(chapterIndex + 1, 0),
            )
            else -> PageView(null, "", "")
        }

        // 页脚右侧：时间（分钟级刷新）+ 电量（系统广播实时更新）
        val clockTime = rememberClock()
        val batteryLevel = rememberBatteryLevel()

        // 全屏正文容器：按 PageTurnMode 三选一装配 仿真卷页 / 水平平移 / 上下连续滚动
        if (isScrollMode) {
            ScrollReaderViewport(
                chapterCount = book.chapterCount,
                pageCache = pageCache,
                failedChapters = failedChapters,
                activeChapterIndex = chapterIndex,
                activePageIndex = pageIndex,
                scrollJumpToken = scrollJumpToken,
                headerTitle = headerTitle(chapterIndex, pageIndex),
                progressLabel = progressLabel(chapterIndex, pageIndex),
                clockTime = clockTime,
                batteryLevel = batteryLevel,
                palette = palette,
                paint = paint,
                lineHeightPx = lineHeightPx,
                titlePaint = titlePaint,
                titleLineHeightPx = titleLineHeightPx,
                titleGapPx = titleGapPx,
                contentHeightPx = contentHeightPx,
                onVisiblePositionChanged = { visibleChapter, visiblePage ->
                    if (visibleChapter in book.chapters.indices) {
                        if (chapterIndex != visibleChapter) {
                            chapterIndex = visibleChapter
                        }
                        if (pageIndex != visiblePage) {
                            pageIndex = visiblePage
                        }
                    }
                },
                onScrollStarted = {
                    if (toolbarVisible) toolbarVisible = false
                    if (settingsPanelVisible) settingsPanelVisible = false
                },
                onToggleToolbar = {
                    if (settingsPanelVisible) {
                        settingsPanelVisible = false
                    } else {
                        toolbarVisible = !toolbarVisible
                    }
                },
                onRetryChapter = { idx ->
                    failedChapters.remove(idx)
                    pageCache.remove(idx)
                    retryTick++
                },
                onSwitchSource = onSwitchSource?.let { open ->
                    { idx -> open(idx, book.chapter(idx).title) }
                },
            )
        } else {
            val useCurl = settings.pageTurnMode == PageTurnMode.Curl
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged {
                        curlState.setViewSize(it.width, it.height)
                        slideState.setViewSize(it.width)
                    }
                    .pointerInput(useCurl) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                // 开始拖页翻页：先把工具栏收掉，避免盖在翻页动画上
                                toolbarVisible = false
                                if (useCurl) {
                                    curlState.onPress(offset.x, offset.y)
                                } else {
                                    slideState.onPress(offset.x)
                                }
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                if (useCurl) {
                                    curlState.onDrag(change.position.x, change.position.y)
                                } else {
                                    slideState.onDrag(change.position.x)
                                }
                            },
                            onDragEnd = {
                                if (useCurl) curlState.onRelease() else slideState.onRelease()
                            },
                            onDragCancel = {
                                if (useCurl) curlState.cancelImmediately() else slideState.cancelImmediately()
                            },
                        )
                    }
                    .pointerInput(useCurl) {
                        detectTapGestures { offset ->
                            val third = size.width / 3f
                            when {
                                // 左右点击翻页：工具栏开着时先收起，再执行翻页
                                offset.x < third -> {
                                    toolbarVisible = false
                                    if (useCurl) curlState.tapPrev() else slideState.tapPrev()
                                }
                                offset.x > third * 2 -> {
                                    toolbarVisible = false
                                    if (useCurl) curlState.tapNext(offset.y) else slideState.tapNext()
                                }
                                else -> toolbarVisible = !toolbarVisible
                            }
                        }
                    },
            ) {
                val pageContent: @Composable (PageView) -> Unit = { v ->
                    FullPage(
                        view = v, paint = paint, lineHeightPx = lineHeightPx,
                        palette = palette, time = clockTime, batteryLevel = batteryLevel,
                        titlePaint = titlePaint, titleLineHeightPx = titleLineHeightPx,
                        titleGapPx = titleGapPx,
                    )
                }
                if (useCurl) {
                    CurlPageStack(
                        state = curlState,
                        backgroundColor = palette.background,
                        prevContent = { pageContent(prevView) },
                        curContent = { pageContent(curView) },
                        nextContent = { pageContent(nextView) },
                    )
                } else {
                    SlidePageStack(
                        state = slideState,
                        backgroundColor = palette.background,
                        prevContent = { pageContent(prevView) },
                        curContent = { pageContent(curView) },
                        nextContent = { pageContent(nextView) },
                    )
                }
            }
        }

        // 顶部工具栏：返回 + 书名
        AnimatedVisibility(
            visible = toolbarVisible || (onSwitchSource != null && chapterIndex in failedChapters),
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            ReaderTopBar(
                title = book.title,
                palette = palette,
                onBack = onBack,
                onShelf = onShelf,
                onSwitchSource = onSwitchSource?.takeIf { progressRestored }?.let { open ->
                    { open(chapterIndex, book.chapter(chapterIndex).title) }
                },
                onAddToShelf = {
                    scope.launch {
                        val added = runCatching { OnlineLibrary.addToShelfFromReader(book.id) }
                            .getOrDefault(false)
                        if (added) {
                            onShelf = true
                            Toast.makeText(context, "已加入书架", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(
                                context,
                                "加入失败：这本书的书源信息已失效，请回书架重新搜索",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                },
            )
        }

        // 底部工具栏：目录 / Aa / 主题（不设章节进度条）
        AnimatedVisibility(
            visible = toolbarVisible && !settingsPanelVisible,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ReaderBottomBar(
                palette = palette,
                onShowToc = { catalogVisible = true },
                onShowSettings = { settingsPanelVisible = true },
                themeLabel = settings.backgroundTheme.shortLabel,
                onCycleTheme = {
                    val next = settings.backgroundTheme.nextInCycle()
                    scope.launch { prefs.setBackgroundTheme(next) }
                },
            )
        }

        if (!isScrollMode && chapterIndex in failedChapters) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Outlined.CloudOff, null, tint = palette.secondary, modifier = Modifier.size(32.dp))
                Text(
                    "本章加载失败", style = AppType.moduleTitle, color = palette.text,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { retryTick++ }) {
                        Text("重试本章", style = AppType.readerChrome, color = palette.text)
                    }
                    if (onSwitchSource != null) {
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { onSwitchSource(chapterIndex, book.chapter(chapterIndex).title) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AppTheme.colors.accent,
                                contentColor = AppTheme.colors.onAccent,
                            ),
                        ) { Text("换源", style = AppType.readerChrome) }
                    }
                }
            }
        }

        // Aa 设置面板
        ReaderSettingsPanel(
            visible = settingsPanelVisible,
            settings = settings,
            palette = palette,
            prefs = prefs,
            onPreviewLineSpacing = { liveLineSpacing = it },
            onPreviewLetterSpacing = { liveLetterSpacing = it },
            onDismiss = { settingsPanelVisible = false },
        )

        // 目录抽屉（R5）：左侧滑出，当前章高亮、点击跳章，在线书支持缓存态标识与快捷缓存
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
                chapterIndex = index
                pageIndex = 0
                pendingJumpToLastPage = false
                if (isScrollMode) scrollJumpToken++
                catalogVisible = false
            },
            onDismiss = { catalogVisible = false },
        )

        if (cacheSheetVisible && book.isOnline) {
            OfflineCacheSheet(
                book = book,
                currentChapterIndex = chapterIndex,
                cachedCount = cachedChapters.size,
                onDismiss = { cacheSheetVisible = false },
                onAutoAddedToShelf = { onShelf = true },
            )
        }
    }
}

/**
 * 整页快照：页眉 + 正文 + 页脚，铺满全屏并带不透明底色，
 * 作为卷页动画里「一页纸」的完整内容（页眉页脚跟着一起卷）。
 *
 * 布局（对齐参考截图）：
 * - 页眉左侧：章节名；章节第一页显示书名
 * - 页脚左侧：全书页码/总页数
 * - 页脚右侧：当前时间 + 电量图标
 */
@Composable
private fun FullPage(
    view: PageView,
    paint: TextPaint,
    lineHeightPx: Float,
    palette: ReaderPalette,
    time: String,
    batteryLevel: Int,
    titlePaint: TextPaint,
    titleLineHeightPx: Float,
    titleGapPx: Float,
) {
    Column(
        Modifier
            .fillMaxSize()
            .readerPaperBackground(palette),
    ) {
        ReaderPageHeader(title = view.headerTitle, palette = palette)

        if (view.page != null) {
            ReaderPageContent(
                page = view.page,
                paint = paint,
                lineHeightPx = lineHeightPx,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                titlePaint = titlePaint,
                titleLineHeightPx = titleLineHeightPx,
                titleGapPx = titleGapPx,
            )
        } else {
            Box(Modifier.weight(1f))
        }

        ReaderPageFooter(
            progressLabel = view.progressLabel,
            time = time,
            batteryLevel = batteryLevel,
            palette = palette,
        )
    }
}

/** 共享页眉：左侧小字（章节首页显示书名，其余页显示章节名）。 */
@Composable
internal fun ReaderPageHeader(title: String, palette: ReaderPalette) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(title, style = AppType.readerChrome, color = palette.secondary, maxLines = 1)
    }
}

/** 共享页脚：左 = 全书页码进度，右 = 当前时间 + 电量图标。 */
@Composable
internal fun ReaderPageFooter(
    progressLabel: String,
    time: String,
    batteryLevel: Int,
    palette: ReaderPalette,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(progressLabel, style = AppType.readerMeta, color = palette.secondary)
        Spacer(Modifier.weight(1f))
        Text(time, style = AppType.readerMeta, color = palette.secondary)
        Spacer(Modifier.width(6.dp))
        BatteryIcon(level = batteryLevel, tint = palette.secondary)
    }
}

/** 当前时间（HH:mm），对齐到分钟边界刷新 */
@Composable
private fun rememberClock(): String {
    fun now(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    var time by remember { mutableStateOf(now()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = now()
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    return time
}

/** 电量百分比（0-100，未知为 -1）：sticky 广播取初值，之后监听系统电量广播 */
@Composable
private fun rememberBatteryLevel(): Int {
    val context = LocalContext.current
    fun levelOf(intent: Intent?): Int {
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) level * 100 / scale else -1
    }
    var level by remember {
        mutableIntStateOf(
            levelOf(context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))),
        )
    }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                level = levelOf(intent)
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    return level
}

/** 页脚电量小图标：外壳 + 电极 + 按电量比例填充（≤20% 变红） */
@Composable
private fun BatteryIcon(level: Int, tint: Color) {
    val fillColor = if (level in 0..20) Color(0xFFE53935) else tint
    Canvas(Modifier.size(width = 20.dp, height = 10.dp)) {
        val stroke = 1.dp.toPx()
        val tipW = size.height * 0.18f
        val tipGap = 1.dp.toPx()
        val bodyW = size.width - tipW - tipGap
        val radius = 2.dp.toPx()
        // 外壳
        drawRoundRect(
            color = tint,
            size = Size(bodyW, size.height),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(stroke),
        )
        // 正极
        drawRoundRect(
            color = tint,
            topLeft = Offset(bodyW + tipGap, size.height * 0.28f),
            size = Size(tipW, size.height * 0.44f),
            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
        )
        // 电量填充
        if (level > 0) {
            val inset = stroke + 1.dp.toPx()
            val innerW = (bodyW - inset * 2) * level.coerceAtMost(100) / 100f
            if (innerW > 0f) {
                drawRect(
                    color = fillColor,
                    topLeft = Offset(inset, inset),
                    size = Size(innerW, size.height - inset * 2),
                )
            }
        }
    }
}
