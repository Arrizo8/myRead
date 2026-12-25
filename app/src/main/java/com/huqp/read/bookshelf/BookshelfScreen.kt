package com.huqp.read.bookshelf

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import com.huqp.read.offline.BookDownloadTask
import com.huqp.read.offline.DownloadTaskStatus
import com.huqp.read.offline.OfflineDownloadManager
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huqp.read.reader.library.BookLibrary
import com.huqp.read.reader.library.OnlineLibrary
import com.huqp.read.reader.model.BookFormat
import com.huqp.read.reader.model.ContentChannel
import com.huqp.read.reader.model.ReaderBook
import com.huqp.read.reader.prefs.ReaderPreferences
import com.huqp.read.reader.prefs.ReadingProgress
import com.huqp.read.ui.components.AppFilterChip
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.BookCoverAuto
import com.huqp.read.ui.components.BookshelfEmptyIllustration
import com.huqp.read.ui.components.EmptyState
import com.huqp.read.ui.components.EmptyStateAction
import com.huqp.read.ui.components.ModuleSpacing
import com.huqp.read.ui.components.PagePadding
import com.huqp.read.ui.components.PageTopPadding
import com.huqp.read.ui.components.groupCardSurface
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import com.huqp.read.ui.theme.MYReadTheme
import io.legado.app.LegadoEngine
import io.legado.app.data.entities.SearchBook
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 小说书架来源筛选维度（漫画架无本地源，不需要此筛选条） */
private enum class NovelFilter(val label: String) {
    All("全部"),
    Online("在线"),
    Local("本地"),
}

/**
 * 书架页（B1 单行极简顶栏 + 小说/漫画双空间）：
 * - 顶部仅占 1 行：左侧「小说 / 漫画」大字切换，右侧搜索圆钮 + 「+」添加菜单
 * - 主体采用 HorizontalPager，支持点击切换与整页左右滑动切换，并记住上次停留频道
 * - 小说页与漫画页各自独立：独立焦点横卡、独立书单、独立菜单与空态、独立下拉追更
 */
@Composable
fun BookshelfScreen(
    channel: ContentChannel = ContentChannel.Novel,
    onSelectChannel: (ContentChannel) -> Unit = {},
    onOpenBook: (String) -> Unit = {},
    onImportClick: () -> Unit = {},
    importTick: Int = 0,
    // 搜索态由路由壳层持有（进详情再返回不丢结果）；默认值仅供 Preview 使用
    searchState: BookSearchState = remember { BookSearchState() },
    onOpenSearchBook: (SearchBook) -> Unit = {},
    onOpenMarket: (ContentChannel) -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenOfflineManager: () -> Unit = {},
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val prefs = remember { ReaderPreferences(appContext) }
    val library = remember { BookLibrary.get(appContext) }
    val scope = rememberCoroutineScope()

    val progressMap by prefs.allProgress.collectAsState(initial = emptyMap())
    val downloadTasksMap by OfflineDownloadManager.tasks.collectAsState()
    val activeDownloadTasks = remember(downloadTasksMap) {
        downloadTasksMap.values
            .filter { it.isActiveOrPaused }
            .sortedByDescending { it.createdAt }
    }
    var imported by remember { mutableStateOf<List<ReaderBook>>(emptyList()) }
    var onlineBooks by remember { mutableStateOf<List<ReaderBook>>(emptyList()) }
    var pendingDelete by remember { mutableStateOf<ReaderBook?>(null) }
    // 追更检查状态：检查中 / 结果提示（"2 本有更新" / "已是最新"）
    var checking by remember { mutableStateOf(false) }
    var checkMessage by remember { mutableStateOf<String?>(null) }

    // 搜索态里按系统返回 = 退回书架默认页，而不是退出 App
    BackHandler(enabled = searchState.searching) { searchState.searching = false }

    fun runSearch(key: String, targetChannel: ContentChannel = searchState.channel) {
        searchState.search(scope, key) { query, publish ->
            LegadoEngine.searchBook(
                key = query,
                sourceType = targetChannel.sourceType,
                onSourceResult = publish,
            )
        }
    }

    /**
     * 端到端验证入口：壳层从 Intent 拿到 `--es q 关键词` 后写入 [BookSearchState.pendingQuery]，
     * 这里消费一次并直接开搜（模拟器/CI 输入不了中文，用它把关键词注入搜索框并直接开搜）。
     */
    LaunchedEffect(searchState.pendingQuery) {
        val pending = searchState.pendingQuery ?: return@LaunchedEffect
        searchState.pendingQuery = null
        searchState.open(channel)
        searchState.query = pending
        runSearch(pending, channel)
    }

    suspend fun loadShelf() {
        imported = library.list().map { it.toShelfBook() }
        onlineBooks = runCatching { OnlineLibrary.listShelf() }.getOrDefault(emptyList())
    }

    fun refresh() {
        scope.launch { loadShelf() }
    }

    /**
     * 检查书源目录是否更新到最新章节。
     * [onlyStale] = true 时自动检查全部频道距上次超过 [STALE_CHECK_MS] 的书；
     * 手动下拉刷新时只检查当前频道 [targetChannel] 下的在线书。
     */
    suspend fun checkUpdates(onlyStale: Boolean, targetChannel: ContentChannel? = null) {
        if (checking) return
        val now = System.currentTimeMillis()
        val scoped = when (targetChannel) {
            ContentChannel.Novel -> onlineBooks.filter { !it.isComic }
            ContentChannel.Comic -> onlineBooks.filter { it.isComic }
            null -> onlineBooks
        }
        val targets = scoped
            .filter { !onlyStale || now - it.lastCheckTime > STALE_CHECK_MS }
            .map { it.id }
        if (targets.isEmpty()) {
            if (!onlyStale) {
                val label = targetChannel?.label ?: "书籍"
                checkMessage = "没有可检查的在线$label"
            }
            return
        }
        checking = true
        checkMessage = null
        try {
            val results = OnlineLibrary.checkUpdates(targets)
            if (results.isNotEmpty()) {
                withContext(NonCancellable) {
                    runCatching {
                        prefs.syncChapterCounts(
                            results.associate {
                                it.bookId to (it.totalChapterCount to it.previousChapterCount)
                            },
                        )
                    }
                }
            }
            loadShelf()
            val updated = results.count { it.newChapterCount > 0 }
            checkMessage = when {
                results.isEmpty() -> "检查失败，请稍后再试"
                updated > 0 -> "$updated 本有更新"
                else -> "已是最新"
            }
        } finally {
            checking = false
        }
    }

    LaunchedEffect(Unit) {
        loadShelf()
        // 进书架自动检查一次（限流：30 分钟内查过的书跳过）
        checkUpdates(onlyStale = true)
    }
    // 检查结果提示 3 秒后自动消失，避免永久挂在顶部
    LaunchedEffect(checkMessage) {
        if (checkMessage != null) {
            delay(3000)
            checkMessage = null
        }
    }
    // 从本地导入页回来（导过书）时重拉书库
    LaunchedEffect(importTick) { if (importTick > 0) refresh() }

    // 同一形态下的同一本书只占一格：key 含 format，确保同名小说与漫改漫画互不折叠覆盖
    val onlineUnique = onlineBooks
        .groupBy { book ->
            val title = book.title.trim()
            val author = book.author.trim()
            if (title.isNotEmpty() && author.isNotEmpty()) {
                "${book.format}::book:$title|$author"
            } else {
                "id:${book.id}"
            }
        }
        .map { (_, group) ->
            group.maxWithOrNull(
                compareBy<ReaderBook> { progressMap[it.id]?.updatedAt ?: 0L }
                    .thenBy { it.totalChapterCount },
            ) ?: group.first()
        }

    val recentOrder = compareByDescending<ReaderBook> { progressMap[it.id]?.updatedAt ?: 0L }
        .thenByDescending { book -> progressMap[book.id]?.resolveFraction(book.chapterCount) ?: 0f }

    val novelBooks = remember(onlineUnique, imported, progressMap) {
        (onlineUnique.filter { !it.isComic } + imported).sortedWith(recentOrder)
    }
    val comicBooks = remember(onlineUnique, progressMap) {
        onlineUnique.filter { it.isComic }.sortedWith(recentOrder)
    }

    if (searchState.searching) {
        BookSearchView(
            state = searchState,
            onSearch = { runSearch(searchState.query, searchState.channel) },
            onSwitchChannel = { target ->
                val shouldRun = searchState.switchChannel(target)
                if (shouldRun) runSearch(searchState.query, target)
            },
            onBack = { searchState.searching = false },
            onOpenBook = onOpenSearchBook,
        )
    } else {
        BookshelfDualContent(
            channel = channel,
            onSelectChannel = onSelectChannel,
            novelBooks = novelBooks,
            comicBooks = comicBooks,
            checking = checking,
            checkMessage = checkMessage,
            progressMap = progressMap,
            // 打开书即视为已看过书源更新（清书架角标）
            onOpenBook = { bookId ->
                onOpenBook(bookId)
                if (OnlineLibrary.isOnlineId(bookId)) {
                    scope.launch {
                        runCatching { OnlineLibrary.markUpdateSeen(bookId) }
                        loadShelf()
                    }
                }
            },
            onImportClick = onImportClick,
            onCheckUpdates = { targetChannel ->
                scope.launch { checkUpdates(onlyStale = false, targetChannel = targetChannel) }
            },
            onBookLongClick = { book ->
                // 在线书与本地导入书可长按删除
                if (OnlineLibrary.isOnlineId(book.id) || book.isImported) pendingDelete = book
            },
            onSearchClick = { targetChannel ->
                searchState.open(targetChannel)
            },
            onOpenMarket = onOpenMarket,
            onOpenHistory = onOpenHistory,
            activeDownloadTasks = activeDownloadTasks,
            onOpenOfflineManager = onOpenOfflineManager,
        )
    }

    // 删除确认
    pendingDelete?.let { book ->
        val shelfName = if (book.isComic) "漫画架" else "书架"
        AlertDialog(
            shape = AppShapes.Large,
            onDismissRequest = { pendingDelete = null },
            title = { Text("移出$shelfName") },
            text = {
                Text(
                    if (OnlineLibrary.isOnlineId(book.id)) {
                        "确定把《${book.title}》移出${shelfName}吗？阅读进度将一并删除。"
                    } else {
                        "确定把《${book.title}》移出${shelfName}吗？本地文件与阅读进度将一并删除。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        if (OnlineLibrary.isOnlineId(book.id)) {
                            // 同形态同书多源的历史残留一起删，逐个清掉各自的阅读进度与活跃下载
                            OfflineDownloadManager.cancel(book.id)
                            OnlineLibrary.remove(book.id).forEach {
                                OfflineDownloadManager.cancel(it)
                                prefs.clearProgress(it)
                            }
                            OfflineDownloadManager.notifyCacheMutated()
                        } else {
                            library.remove(book.id)
                        }
                        prefs.clearProgress(book.id)
                        refresh()
                    }
                    pendingDelete = null
                }) { Text("删除", color = AppTheme.colors.statusError) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
}

/** 书库元数据 → 书架格用的轻量书籍模型（无正文，cover = 0 走文字封面） */
private fun com.huqp.read.reader.library.ImportedBookMeta.toShelfBook() = ReaderBook(
    id = id,
    title = title,
    author = author,
    cover = 0,
    intro = "",
    chapters = emptyList(),
    totalChapterCount = chapterCount,
)

/**
 * B1 双空间容器：顶部 1 行极简切换栏（小说 / 漫画 + 搜索 + 添加）+ 下方 HorizontalPager 左右滑切。
 */
@Composable
private fun BookshelfDualContent(
    channel: ContentChannel,
    onSelectChannel: (ContentChannel) -> Unit,
    novelBooks: List<ReaderBook>,
    comicBooks: List<ReaderBook>,
    checking: Boolean,
    checkMessage: String?,
    progressMap: Map<String, ReadingProgress>,
    onOpenBook: (String) -> Unit,
    onImportClick: () -> Unit,
    onCheckUpdates: (ContentChannel) -> Unit,
    onBookLongClick: (ReaderBook) -> Unit,
    onSearchClick: (ContentChannel) -> Unit,
    onOpenMarket: (ContentChannel) -> Unit,
    onOpenHistory: () -> Unit = {},
    activeDownloadTasks: List<BookDownloadTask> = emptyList(),
    onOpenOfflineManager: () -> Unit = {},
) {
    val colors = AppTheme.colors
    val scope = rememberCoroutineScope()
    val channels = ContentChannel.entries
    val pagerState = rememberPagerState(initialPage = channel.ordinal) { channels.size }
    val latestOnSelect by rememberUpdatedState(onSelectChannel)

    // 用户滑页或点标签落定后，通知外层更新并持久化当前频道
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .drop(1)
            .collect { page ->
                latestOnSelect(channels[page])
            }
    }

    // 外部恢复频道（如冷启动异步读出 DataStore 存档）时静默对齐页码
    LaunchedEffect(channel) {
        if (!pagerState.isScrollInProgress && pagerState.currentPage != channel.ordinal) {
            pagerState.scrollToPage(channel.ordinal)
        }
    }

    val activeChannel = channels[pagerState.targetPage.coerceIn(0, channels.lastIndex)]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding(),
    ) {
        BookshelfTopBar(
            activeChannel = activeChannel,
            onSelectChannel = { target ->
                if (pagerState.targetPage != target.ordinal) {
                    scope.launch { pagerState.animateScrollToPage(target.ordinal) }
                }
            },
            onSearchClick = { onSearchClick(activeChannel) },
            onHistoryClick = onOpenHistory,
            onImportClick = onImportClick,
            onOpenMarket = { onOpenMarket(activeChannel) },
        )

        if (activeDownloadTasks.isNotEmpty()) {
            ActiveDownloadBanner(
                tasks = activeDownloadTasks,
                onClick = onOpenOfflineManager,
            )
        }

        if (checkMessage != null) {
            Text(
                text = checkMessage,
                style = AppType.caption,
                color = colors.accent,
                modifier = Modifier.padding(horizontal = PagePadding, vertical = 2.dp),
            )
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { page ->
            val pageChannel = channels[page]
            ShelfPageContent(
                channel = pageChannel,
                books = if (pageChannel == ContentChannel.Novel) novelBooks else comicBooks,
                checking = checking,
                progressMap = progressMap,
                onOpenBook = onOpenBook,
                onImportClick = onImportClick,
                onCheckUpdates = { onCheckUpdates(pageChannel) },
                onBookLongClick = onBookLongClick,
                onSearchClick = { onSearchClick(pageChannel) },
                onOpenMarket = { onOpenMarket(pageChannel) },
            )
        }
    }
}

/**
 * B1 单行极简顶栏：左侧「小说 / 漫画」平滑大字切换，右侧搜索圆钮 + 「+」添加菜单。
 */
@Composable
private fun BookshelfTopBar(
    activeChannel: ContentChannel,
    onSelectChannel: (ContentChannel) -> Unit,
    onSearchClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onImportClick: () -> Unit,
    onOpenMarket: () -> Unit,
) {
    val colors = AppTheme.colors
    var addMenuExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PagePadding,
                end = PagePadding,
                top = PageTopPadding,
                bottom = 6.dp,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                ContentChannel.entries.forEach { item ->
                    val selected = item == activeChannel
                    val fontSize by animateFloatAsState(
                        targetValue = if (selected) 22f else 16f,
                        animationSpec = tween(180),
                        label = "channelFontSize",
                    )
                    val textColor by animateColorAsState(
                        targetValue = if (selected) colors.primaryText else colors.secondaryText,
                        animationSpec = tween(180),
                        label = "channelTextColor",
                    )
                    val indicatorColor by animateColorAsState(
                        targetValue = if (selected) colors.accent else Color.Transparent,
                        animationSpec = tween(180),
                        label = "channelIndicatorColor",
                    )
                    val interactionSource = remember { MutableInteractionSource() }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null,
                            ) { onSelectChannel(item) }
                            .padding(horizontal = 2.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = item.label,
                            style = AppType.tab.copy(
                                fontSize = fontSize.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = textColor,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(indicatorColor),
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            // 搜索圆钮（40dp 标准触控热区）
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.cardBackground)
                    .border(0.5.dp, colors.cardBorder, CircleShape)
                    .clickable(onClick = onSearchClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = "搜索${activeChannel.label}",
                    tint = colors.primaryText,
                    modifier = Modifier.size(20.dp),
                )
            }

            Spacer(Modifier.width(8.dp))

            // 阅读历史圆钮（40dp 标准触控热区）
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.cardBackground)
                    .border(0.5.dp, colors.cardBorder, CircleShape)
                    .clickable(onClick = onHistoryClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.History,
                    contentDescription = "阅读历史",
                    tint = colors.primaryText,
                    modifier = Modifier.size(20.dp),
                )
            }

            Spacer(Modifier.width(8.dp))

            // 添加菜单圆钮
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.secondaryBackground)
                    .clickable { addMenuExpanded = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "添加",
                    tint = colors.primaryText,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Box(modifier = Modifier.align(Alignment.TopEnd)) {
            DropdownMenu(
                expanded = addMenuExpanded,
                onDismissRequest = { addMenuExpanded = false },
            ) {
                if (activeChannel == ContentChannel.Novel) {
                    DropdownMenuItem(
                        text = { Text("导入本地 TXT", style = AppType.body, color = colors.primaryText) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = {
                            addMenuExpanded = false
                            onImportClick()
                        },
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            "搜索在线${activeChannel.label}",
                            style = AppType.body,
                            color = colors.primaryText,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        addMenuExpanded = false
                        onSearchClick()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            "逛逛${activeChannel.label}书源广场",
                            style = AppType.body,
                            color = colors.primaryText,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.GridView,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        addMenuExpanded = false
                        onOpenMarket()
                    },
                )
            }
        }
    }
}

/** 方案 B 书架轻进度条：仅在有下载任务进行中/暂停时出现，无任务时完全隐身零占位 */
@Composable
private fun ActiveDownloadBanner(
    tasks: List<BookDownloadTask>,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val first = tasks.first()
    val unit = if (first.isComic) "话" else "章"
    val running = tasks.any { it.status == DownloadTaskStatus.Downloading }
    val title = buildString {
        append(if (running) "正在缓存《${first.title}》" else "缓存已暂停《${first.title}》")
        if (tasks.size > 1) append(" 等 ${tasks.size} 本")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePadding, vertical = 4.dp)
            .clip(AppShapes.Medium)
            .background(colors.cardBackground)
            .border(0.8.dp, colors.accent.copy(alpha = 0.45f), AppShapes.Medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.CloudDownload,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppType.caption.copy(fontWeight = FontWeight.SemiBold),
                color = colors.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${first.completedCount}/${first.totalCount} $unit · 点击管理下载队列",
                style = AppType.badge,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(18.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShelfPageContent(
    channel: ContentChannel,
    books: List<ReaderBook>,
    checking: Boolean,
    progressMap: Map<String, ReadingProgress>,
    onOpenBook: (String) -> Unit,
    onImportClick: () -> Unit,
    onCheckUpdates: () -> Unit,
    onBookLongClick: (ReaderBook) -> Unit,
    onSearchClick: () -> Unit,
    onOpenMarket: () -> Unit,
) {
    val colors = AppTheme.colors
    var novelFilter by remember { mutableStateOf(NovelFilter.All) }

    val featuredBook = books.firstOrNull()?.takeIf { progressMap[it.id] != null }
    val featuredProgress = featuredBook?.let { progressMap[it.id] }

    // 仅小说页且同时存在在线和本地 TXT 时展示来源筛选条
    val showNovelFilters = channel == ContentChannel.Novel &&
        books.any { OnlineLibrary.isOnlineId(it.id) } &&
        books.any { !OnlineLibrary.isOnlineId(it.id) }
    if (!showNovelFilters && novelFilter != NovelFilter.All) {
        novelFilter = NovelFilter.All
    }

    val filteredBooks = remember(books, channel, novelFilter) {
        if (channel != ContentChannel.Novel) {
            books
        } else {
            when (novelFilter) {
                NovelFilter.All -> books
                NovelFilter.Online -> books.filter { OnlineLibrary.isOnlineId(it.id) }
                NovelFilter.Local -> books.filter { !OnlineLibrary.isOnlineId(it.id) }
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = checking,
        onRefresh = onCheckUpdates,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = PagePadding,
                end = PagePadding,
                top = 6.dp,
                bottom = ModuleSpacing,
            ),
        ) {
            if (books.isEmpty()) {
                item {
                    if (channel == ContentChannel.Novel) {
                        EmptyState(
                            icon = Icons.Outlined.AutoStories,
                            illustration = { BookshelfEmptyIllustration() },
                            title = "小说架还空着",
                            description = "导入本地 TXT，或添加小说书源\n开启你的第一段阅读",
                            modifier = Modifier.padding(top = 56.dp),
                            actions = listOf(
                                EmptyStateAction("去书源广场导入", onOpenMarket, isPrimary = true),
                                EmptyStateAction("导入本地书", onImportClick),
                            ),
                            footerLink = EmptyStateAction("已有书源？搜索在线小说", onSearchClick),
                        )
                    } else {
                        EmptyState(
                            icon = Icons.Outlined.PhotoLibrary,
                            title = "漫画架还空着",
                            description = "从书源广场导入漫画源\n搜索并收藏你喜欢的漫画",
                            modifier = Modifier.padding(top = 64.dp),
                            actions = listOf(
                                EmptyStateAction("去书源广场导入", onOpenMarket, isPrimary = true),
                                EmptyStateAction("搜索在线漫画", onSearchClick),
                            ),
                        )
                    }
                }
            } else {
                if (featuredBook != null && featuredProgress != null) {
                    item {
                        FeaturedReadingCard(
                            book = featuredBook,
                            progress = featuredProgress,
                            channel = channel,
                            onClick = { onOpenBook(featuredBook.id) },
                            onLongClick = { onBookLongClick(featuredBook) },
                        )
                    }
                    item { Spacer(Modifier.height(18.dp)) }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "全部${channel.label} (${filteredBooks.size})",
                            style = AppType.moduleTitle,
                            color = colors.primaryText,
                        )
                        Spacer(Modifier.weight(1f))
                    }
                }
                if (showNovelFilters) {
                    item {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NovelFilter.entries.forEach { filter ->
                                AppFilterChip(
                                    label = filter.label,
                                    selected = novelFilter == filter,
                                    onClick = { novelFilter = filter },
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(14.dp)) }
                items(
                    items = filteredBooks.chunked(3),
                    key = { row -> "shelf:${channel.name}:${row.first().id}" },
                ) { row ->
                    ShelfRow(
                        books = row,
                        channel = channel,
                        progressMap = progressMap,
                        onOpenBook = onOpenBook,
                        onBookLongClick = onBookLongClick,
                    )
                }
            }
        }
    }
}

/**
 * 顶部焦点横卡：
 * 书封投影仅在焦点位开启，按频道区分「正在阅读 / 正在追漫」与「章 / 话」。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeaturedReadingCard(
    book: ReaderBook,
    progress: ReadingProgress,
    channel: ContentChannel,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val percent = progress.displayPercent(book.chapterCount)
    val barFraction = progress.displayBarFraction(book.chapterCount)
    val unit = channel.chapterUnit
    val displayChapter = if (book.chapterCount > 0) {
        progress.chapterIndex.coerceIn(0, book.chapterCount - 1) + 1
    } else {
        progress.chapterIndex + 1
    }
    val chapterLabel = if (book.chapterCount > 0) {
        "读至第 $displayChapter / ${book.chapterCount} $unit"
    } else {
        "读至第 $displayChapter $unit"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .groupCardSurface()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCoverAuto(
            book = book,
            withShadow = true,
            modifier = Modifier
                .width(48.dp)
                .aspectRatio(3f / 4f),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (channel == ContentChannel.Comic) "正在追漫" else "正在阅读",
                    style = AppType.badge,
                    color = colors.accent,
                )
                if (book.newChapterCount > 0) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "+${if (book.newChapterCount > 99) "99+" else book.newChapterCount} 新$unit",
                        style = AppType.badge,
                        color = colors.onAccent,
                        modifier = Modifier
                            .clip(AppShapes.Small)
                            .background(colors.accent)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = book.title,
                style = AppType.bookTitle.copy(fontSize = 15.sp),
                color = colors.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = chapterLabel,
                style = AppType.caption,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(colors.divider),
                ) {
                    if (percent > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(barFraction.coerceIn(0.02f, 1f))
                                .clip(CircleShape)
                                .background(colors.accent),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (percent <= 0) "刚开始" else "$percent%",
                    style = AppType.badge,
                    color = colors.accent,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .height(30.dp)
                .clip(CircleShape)
                .background(colors.accent)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "继续",
                style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                color = colors.onAccent,
            )
        }
    }
}

/** 书架 3 列书封网格，衬线书名 + 次要作者，有进度的书展示已读百分比 */
@Composable
private fun ShelfRow(
    books: List<ReaderBook>,
    channel: ContentChannel,
    progressMap: Map<String, ReadingProgress>,
    onOpenBook: (String) -> Unit,
    onBookLongClick: (ReaderBook) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        books.forEach { book ->
            ShelfCell(
                book = book,
                channel = channel,
                progress = progressMap[book.id],
                onClick = { onOpenBook(book.id) },
                onLongClick = { onBookLongClick(book) },
                modifier = Modifier.weight(1f),
            )
        }
        repeat(3 - books.size) { Spacer(Modifier.weight(1f)) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfCell(
    book: ReaderBook,
    channel: ContentChannel,
    progress: ReadingProgress?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val unit = channel.chapterUnit
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(bottom = 4.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            BookCoverAuto(
                book = book,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f),
            )
            // 书源目录有新章节：封面右上角小号数字徽标（已分空间，封面左上角不再贴冗余「漫画」角标）
            if (book.newChapterCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                        .clip(CircleShape)
                        .background(colors.accent)
                        .padding(horizontal = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (book.newChapterCount > 99) "99+" else "${book.newChapterCount}",
                        style = AppType.badge.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onAccent,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = book.title,
            style = AppType.shelfBookTitle.copy(lineHeight = 18.sp),
            color = colors.primaryText,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = book.author,
            style = AppType.shelfBookAuthor,
            color = colors.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val percent = progress?.displayPercent(book.chapterCount) ?: 0
        val displayChapter = progress?.let {
            if (book.chapterCount > 0) {
                it.chapterIndex.coerceIn(0, book.chapterCount - 1) + 1
            } else {
                it.chapterIndex + 1
            }
        } ?: 1
        when {
            book.newChapterCount > 0 && progress != null -> {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (percent > 0) {
                        "$percent% · 有更新"
                    } else {
                        "读至第 $displayChapter $unit · 有更新"
                    },
                    style = AppType.badge,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            book.newChapterCount > 0 -> {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "更新至 ${book.latestChapterTitle ?: "最新$unit"}",
                    style = AppType.badge,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            progress != null -> {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (percent > 0) "已读 $percent%" else "读至第 $displayChapter $unit",
                    style = AppType.badge,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Preview(name = "浅色", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun BookshelfScreenLightPreview() {
    MYReadTheme(darkTheme = false) {
        BookshelfDualContent(
            channel = ContentChannel.Novel,
            onSelectChannel = {},
            novelBooks = previewShelfBooks,
            comicBooks = previewComicBooks,
            checking = false,
            checkMessage = "2 本有更新",
            progressMap = mapOf("preview-1" to ReadingProgress(2, 1, 0.42f)),
            onOpenBook = {},
            onImportClick = {},
            onCheckUpdates = {},
            onBookLongClick = {},
            onSearchClick = {},
            onOpenMarket = {},
        )
    }
}

@Preview(name = "深色", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun BookshelfScreenDarkPreview() {
    MYReadTheme(darkTheme = true) {
        BookshelfDualContent(
            channel = ContentChannel.Comic,
            onSelectChannel = {},
            novelBooks = previewShelfBooks,
            comicBooks = previewComicBooks,
            checking = false,
            checkMessage = null,
            progressMap = mapOf("preview-comic-1" to ReadingProgress(18, 0, 0.56f)),
            onOpenBook = {},
            onImportClick = {},
            onCheckUpdates = {},
            onBookLongClick = {},
            onSearchClick = {},
            onOpenMarket = {},
        )
    }
}

@Preview(name = "空书架·浅色", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun BookshelfEmptyLightPreview() {
    MYReadTheme(darkTheme = false) {
        BookshelfDualContent(
            channel = ContentChannel.Novel,
            onSelectChannel = {},
            novelBooks = emptyList(),
            comicBooks = emptyList(),
            checking = false,
            checkMessage = null,
            progressMap = emptyMap(),
            onOpenBook = {},
            onImportClick = {},
            onCheckUpdates = {},
            onBookLongClick = {},
            onSearchClick = {},
            onOpenMarket = {},
        )
    }
}

/** 预览用占位书架（仅 IDE 预览可见，不参与运行时） */
private val previewShelfBooks = listOf(
    ReaderBook(id = "preview-1", title = "示例小说", author = "示例作者", cover = 0, intro = "", chapters = emptyList()),
    ReaderBook(id = "preview-2", title = "另一本小说", author = "同样虚构", cover = 0, intro = "", chapters = emptyList()),
)

private val previewComicBooks = listOf(
    ReaderBook(
        id = "preview-comic-1",
        title = "示例漫画",
        author = "示例漫画家",
        cover = 0,
        intro = "",
        chapters = emptyList(),
        format = BookFormat.Comic,
    ),
)

/** 进书架自动检查更新的限流间隔：30 分钟内检查过的书跳过 */
private const val STALE_CHECK_MS = 30 * 60 * 1000L
