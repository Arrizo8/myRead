package com.huqp.read

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.isSystemInDarkTheme
import com.huqp.read.bookdetail.BookDetailScreen
import com.huqp.read.bookshelf.BookSearchState
import com.huqp.read.history.ReadingHistoryScreen
import com.huqp.read.localimport.LocalImportScreen
import com.huqp.read.offline.OfflineDownloadManager
import com.huqp.read.offline.OfflineManagerScreen
import com.huqp.read.reader.history.ReadingHistoryStore
import com.huqp.read.reader.library.BookLibrary
import com.huqp.read.reader.library.OnlineLibrary
import com.huqp.read.reader.model.BookFormat
import com.huqp.read.reader.model.ContentChannel
import com.huqp.read.reader.model.ReaderBook
import com.huqp.read.reader.prefs.AppThemeMode
import com.huqp.read.reader.prefs.ReaderPreferences
import com.huqp.read.reader.prefs.ReaderSettings
import com.huqp.read.reader.ui.ComicReaderScreen
import com.huqp.read.reader.ui.ReaderScreen
import com.huqp.read.reader.ui.SourceSwitchSheet
import com.huqp.read.source.SourceMarketScreen
import com.huqp.read.ui.components.EmptyState
import com.huqp.read.ui.components.EmptyStateAction
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.MYReadTheme
import com.huqp.read.update.UpdateDialogHost
import com.huqp.read.update.UpdateViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

class MainActivity : ComponentActivity() {
    private val updates by viewModels<UpdateViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appContext = applicationContext
            val prefs = remember { ReaderPreferences(appContext) }
            val settings by prefs.settings.collectAsState(initial = ReaderSettings())
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (settings.appThemeMode) {
                AppThemeMode.System -> systemDark
                AppThemeMode.Light -> false
                AppThemeMode.Dark -> true
            }
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val window = (view.context as? Activity)?.window ?: return@SideEffect
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !darkTheme
                    controller.isAppearanceLightNavigationBars = !darkTheme
                }
            }
            MYReadTheme(darkTheme = darkTheme) {
                AppNavHost(updates)
            }
        }
    }
}

/**
 * R6 全屏路由栈（简单状态栈，不引 Navigation 库）：
 * 主 Tab → 书籍详情 → 阅读器；系统返回键逐层出栈。
 * 例外：从阅读器退出直接回到「来时的那个 Tab」（跳过书籍详情页），
 * 从书架（含书架搜索）进来的回书架。
 */
private sealed interface Route {
    data object Main : Route

    /** 本地导入页（legado 式目录浏览 + 批量加入书架） */
    data object LocalImport : Route

    /** 书源广场（内置书源合集一键导入，按进入频道自动定位小说/漫画合集） */
    data class SourceMarket(val initialChannel: ContentChannel = ContentChannel.Novel) : Route

    /** 阅读历史全屏子页 */
    data object History : Route

    /** 方案 B：离线与缓存管理子页 */
    data object OfflineManager : Route

    /** [fromTab] 记录进入详情前所在的主壳页签，供退出阅读时原路返回 */
    data class Detail(val bookId: String, val fromTab: Int) : Route

    /**
     * [chapterIndex] 非空 = 目录跳章；null = 恢复上次阅读位置。
     * [fromTab] 沿用详情页带来的来源页签。
     */
    data class Reader(
        val bookId: String,
        val chapterIndex: Int?,
        val fromTab: Int,
    ) : Route
}

private data class SourceSwitchRequest(
    val bookId: String,
    val chapterIndex: Int? = null,
    val chapterTitle: String? = null,
)

@Composable
private fun AppNavHost(updates: UpdateViewModel) {
    val autoUpdateCheck by updates.autoCheck.collectAsState()
    var stack by remember { mutableStateOf(listOf<Route>(Route.Main)) }
    // 书架刷新信号：导入页每导一批书 +1，书架监听它重拉本地书库
    var importTick by remember { mutableStateOf(0) }
    // 主壳页签：受控，阅读器退出时切回来时的页签。
    // 显式 key：Tab 从四页改三页后，避免恢复旧版本按位置存下的书城时代页签号
    var selectedTab by rememberSaveable(key = "selectedTab") { mutableIntStateOf(0) }
    // 书架当前频道（小说 / 漫画），持久化到 DataStore 并在冷启动恢复
    var shelfChannel by rememberSaveable { mutableStateOf(ContentChannel.Novel) }
    // 书源页当前分栏：切到书源 Tab 时自动跟随 shelfChannel，从书源广场返回时保留用户所在分栏
    var sourceChannel by rememberSaveable { mutableStateOf(ContentChannel.Novel) }
    // 书架搜索态放路由壳层：点搜索结果进详情再返回，搜索结果不丢
    val searchState = remember { BookSearchState() }
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext
    val prefs = remember { ReaderPreferences(appContext) }
    val historyStore = remember { ReadingHistoryStore.get(appContext) }
    LaunchedEffect(appContext) { OfflineDownloadManager.attachContext(appContext) }
    val hostActivity = LocalContext.current as? android.app.Activity
    var sourceSwitch by remember { mutableStateOf<SourceSwitchRequest?>(null) }
    val messages = remember { SnackbarHostState() }
    var restoredChannel by rememberSaveable { mutableStateOf(false) }
    var restoredSwitch by remember { mutableStateOf(false) }
    LaunchedEffect(prefs) {
        try {
            OnlineLibrary.recoverSourceSwitch(prefs)
        } catch (e: IOException) {
            Log.w("MyRead", "未能恢复上次换源的阅读进度", e)
        }
        if (!restoredChannel) {
            val savedChannel = runCatching { prefs.shelfChannel.first() }.getOrDefault(ContentChannel.Novel)
            shelfChannel = savedChannel
            sourceChannel = savedChannel
            restoredChannel = true
        }
        restoredSwitch = true
    }
    if (!restoredSwitch) {
        BlankLoading()
        return
    }

    // 调试/自动化入口：`adb shell am start -n com.huqp.read/.MainActivity --es q 神通者`
    // 仅 debuggable 包生效——模拟器与 CI 输入不了中文，用它把关键词注入搜索框并直接开搜。
    LaunchedEffect(Unit) {
        val debuggable = (appContext.applicationInfo.flags and
            android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable) {
            val launchQuery = hostActivity?.intent?.getStringExtra("q")?.trim()
            if (!launchQuery.isNullOrBlank()) searchState.pendingQuery = launchQuery
        }
    }

    /**
     * 统一的「点开一本书」入口：
     * 有阅读进度 → 跳过详情页直接进阅读器（ReaderScreen 自己恢复上次章节/页码）；
     * 没进度（新书/预览未保存进度）→ 走详情页。
     */
    fun push(route: Route) {
        stack = stack + route
    }

    fun openBook(bookId: String, fromTab: Int = selectedTab) {
        scope.launch {
            val hasProgress = prefs.progress(bookId).first() != null
            if (hasProgress) {
                push(Route.Reader(bookId, chapterIndex = null, fromTab = fromTab))
            } else {
                push(Route.Detail(bookId, fromTab = fromTab))
            }
        }
    }

    /** 从阅读器退出：整栈回到主壳，并落在进入时的那个页签上 */
    fun exitReader(returnTab: Int) {
        stack = listOf(Route.Main)
        selectedTab = returnTab
    }

    fun pop() {
        if (stack.size <= 1) return
        when (val top = stack.last()) {
            is Route.Reader -> exitReader(top.fromTab)
            else -> stack = stack.dropLast(1)
        }
    }

    BackHandler(enabled = stack.size > 1) { pop() }

    // U12 · 页面转场：push 右滑入、pop 左滑出（按栈深增减判断方向）；进阅读器用淡入
    AnimatedContent(
        targetState = stack,
        transitionSpec = {
            val readerPush = targetState.lastOrNull() is Route.Reader
            val forward = targetState.size > initialState.size
            when {
                readerPush ->
                    fadeIn(tween(240)) togetherWith fadeOut(tween(240))
                forward ->
                    (slideInHorizontally(tween(320)) { it } + fadeIn(tween(320))) togetherWith
                        (slideOutHorizontally(tween(320)) { -it / 3 } + fadeOut(tween(320)))
                else ->
                    (slideInHorizontally(tween(320)) { -it / 3 } + fadeIn(tween(320))) togetherWith
                        (slideOutHorizontally(tween(320)) { it } + fadeOut(tween(320)))
            }
        },
        label = "routeNav",
    ) { visibleStack ->
        when (val top = visibleStack.last()) {
            Route.Main -> MainScreen(
                selectedTab = selectedTab,
                onSelectTab = { newTab ->
                    // 切到书源 Tab 时，自动定位到书架刚查看的小说/漫画对应分栏
                    if (newTab == 1 && selectedTab != 1) {
                        sourceChannel = shelfChannel
                    }
                    selectedTab = newTab
                },
                shelfChannel = shelfChannel,
                onSelectShelfChannel = { newChannel ->
                    shelfChannel = newChannel
                    scope.launch { runCatching { prefs.setShelfChannel(newChannel) } }
                },
                sourceChannel = sourceChannel,
                onSelectSourceChannel = { sourceChannel = it },
                searchState = searchState,
                // 有进度直接进阅读器，没进度进详情页
                onOpenBook = { bookId -> openBook(bookId) },
                onImportClick = { push(Route.LocalImport) },
                // 已有的在线小说沿用当前书源，有进度进阅读器、否则进详情。
                onOpenSearchBook = { searchBook ->
                    scope.launch {
                        val added = runCatching { OnlineLibrary.addToShelf(searchBook, prefs) }
                            .getOrNull() ?: return@launch
                        // 若在搜索页内切了频道，退出阅读器回书架时直接落到该频道
                        val targetChannel = searchState.channel
                        if (shelfChannel != targetChannel) {
                            shelfChannel = targetChannel
                            runCatching { prefs.setShelfChannel(targetChannel) }
                        }
                        added.switchedFromId?.let { oldId ->
                            historyStore.migrateBookId(
                                oldBookId = oldId,
                                newBookId = added.bookId,
                                newSourceName = searchBook.originName,
                            )
                        }
                        added.switchedFromOrigin?.let { oldOrigin ->
                            Toast.makeText(
                                appContext,
                                "已换源：$oldOrigin → ${searchBook.originName}",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        openBook(added.bookId)
                    }
                },
                importTick = importTick,
                onOpenMarket = { marketChannel -> push(Route.SourceMarket(marketChannel)) },
                onOpenHistory = { push(Route.History) },
                onOpenOfflineManager = { push(Route.OfflineManager) },
                onCheckForUpdates = { updates.session.check() },
                autoUpdateCheck = autoUpdateCheck.takeIf { updates.configured },
                onAutoUpdateCheck = updates::setAutoCheck,
            )

            Route.LocalImport -> LocalImportScreen(
                onBack = { pop() },
                onImported = { importTick++ },
            )

            is Route.SourceMarket -> SourceMarketScreen(
                initialChannel = top.initialChannel,
                onBack = { pop() },
            )

            Route.History -> ReadingHistoryScreen(
                onBack = { pop() },
                onOpenBook = { entry ->
                    scope.launch {
                        if (entry.isOnline) {
                            val ok = runCatching { OnlineLibrary.ensureAvailable(entry.bookId) }
                                .getOrDefault(false)
                            if (!ok) {
                                Toast.makeText(
                                    appContext,
                                    "书籍记录已失效，请回书架重新搜索",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                return@launch
                            }
                        }
                        push(
                            Route.Reader(
                                bookId = entry.bookId,
                                chapterIndex = null,
                                fromTab = 0,
                            ),
                        )
                    }
                },
                onShelfChanged = { importTick++ },
            )

            Route.OfflineManager -> OfflineManagerScreen(
                onBack = { pop() },
                onOpenBook = { bookId -> openBook(bookId, fromTab = selectedTab) },
            )

            is Route.Detail -> {
                var retryTick by remember(top.bookId) { mutableIntStateOf(0) }
                when (val result = rememberBook(top.bookId, retryTick)) {
                    BookResult.Loading -> BlankLoading()
                    BookResult.NotFound -> pop()
                    is BookResult.Error -> BookLoadErrorPage(
                        message = result.message,
                        onBack = { pop() },
                        onRetry = { retryTick++ },
                        onSwitchSource = if (result.canSwitchSource) {
                            { sourceSwitch = SourceSwitchRequest(top.bookId) }
                        } else null,
                    )
                    is BookResult.Found -> {
                        val book = result.book
                        val progress by prefs.progress(top.bookId).collectAsState(initial = null)
                        BookDetailScreen(
                            book = book,
                            progress = progress,
                            onBack = { pop() },
                            onRead = {
                                push(Route.Reader(book.id, chapterIndex = null, fromTab = top.fromTab))
                            },
                            onReadChapter = { chapter ->
                                push(
                                    Route.Reader(
                                        book.id,
                                        chapterIndex = chapter,
                                        fromTab = top.fromTab,
                                    ),
                                )
                            },
                            onOpenOfflineManager = { push(Route.OfflineManager) },
                            onShelfChanged = { importTick++ },
                        )
                    }
                }
            }

            is Route.Reader -> {
                var retryTick by remember(top.bookId) { mutableIntStateOf(0) }
                when (val result = rememberBook(top.bookId, retryTick)) {
                    BookResult.Loading -> BlankLoading()
                    BookResult.NotFound -> pop()
                    is BookResult.Error -> BookLoadErrorPage(
                        message = result.message,
                        onBack = { exitReader(top.fromTab) },
                        onRetry = { retryTick++ },
                        onSwitchSource = if (result.canSwitchSource) {
                            { sourceSwitch = SourceSwitchRequest(top.bookId, top.chapterIndex) }
                        } else null,
                    )
                    is BookResult.Found -> {
                        // 进入阅读器即视为已看过书源更新：清掉书架"更新"角标
                        LaunchedEffect(top.bookId) {
                            if (OnlineLibrary.isOnlineId(top.bookId)) {
                                runCatching { OnlineLibrary.markUpdateSeen(top.bookId) }
                            }
                        }
                        // 漫画（图片书）走图片阅读器，文本书仍走分页阅读器
                        if (result.book.format == BookFormat.Comic) {
                            ComicReaderScreen(
                                book = result.book,
                                initialChapterIndex = top.chapterIndex,
                                onBack = { exitReader(top.fromTab) },
                            )
                        } else {
                            ReaderScreen(
                                book = result.book,
                                initialChapterIndex = top.chapterIndex,
                                // 退出阅读原路返回：回到进阅读前所在的页签（书架）
                                onBack = { exitReader(top.fromTab) },
                                onSwitchSource = if (result.book.canSwitchSource) {
                                    { index, title ->
                                        sourceSwitch = SourceSwitchRequest(top.bookId, index, title)
                                    }
                                } else null,
                            )
                        }
                    }
                }
            }
        }
    }

    sourceSwitch?.let { request ->
        SourceSwitchSheet(
            bookId = request.bookId,
            chapterIndex = request.chapterIndex,
            chapterTitle = request.chapterTitle,
            prefs = prefs,
            onDismiss = { sourceSwitch = null },
            onSwitched = { bookId, chapter, sourceName ->
                OfflineDownloadManager.cancel(request.bookId)
                OfflineDownloadManager.notifyCacheMutated()
                scope.launch {
                    historyStore.migrateBookId(
                        oldBookId = request.bookId,
                        newBookId = bookId,
                        newSourceName = sourceName,
                        chapterIndex = chapter,
                    )
                }
                stack = stack.map { route ->
                    when (route) {
                        is Route.Reader -> if (route.bookId == request.bookId) {
                            route.copy(bookId = bookId, chapterIndex = chapter)
                        } else route
                        is Route.Detail -> if (route.bookId == request.bookId) {
                            route.copy(bookId = bookId)
                        } else route
                        else -> route
                    }
                }
                sourceSwitch = null
                importTick++
                scope.launch { messages.showSnackbar("已切换至$sourceName") }
            },
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        SnackbarHost(messages, modifier = Modifier.padding(horizontal = 16.dp, vertical = 28.dp)) {
            Snackbar(
                snackbarData = it,
                containerColor = AppTheme.colors.cardBackground,
                contentColor = AppTheme.colors.primaryText,
            )
        }
    }
    // 后台检查即使有结果，也等离开阅读器后再提示。
    if (stack.last() == Route.Main) UpdateDialogHost(updates)
}

/** 书籍查找结果：本地导入书 / 在线书均需异步加载 */
private sealed interface BookResult {
    data object Loading : BookResult
    data object NotFound : BookResult

    /** U16 · 在线书加载失败（网络 / 书源异常），展示错误页可重试 */
    data class Error(val message: String, val canSwitchSource: Boolean) : BookResult
    data class Found(val book: ReaderBook) : BookResult
}

@Composable
private fun rememberBook(bookId: String, retryTick: Int = 0): BookResult {
    val appContext = LocalContext.current.applicationContext
    var result by remember(bookId) { mutableStateOf<BookResult>(BookResult.Loading) }
    LaunchedEffect(bookId, retryTick) {
        if (OnlineLibrary.isOnlineId(bookId)) {
            // 在线书：本地有目录直接用（秒开），否则拉详情 + 全量目录（引擎内落库）；
            // 抛异常（网络 / 书源失效）进错误页，返回 null（书已不在库）才视为不存在
            val loaded = runCatching { OnlineLibrary.load(bookId) }
            result = loaded.fold(
                onSuccess = { book -> if (book != null) BookResult.Found(book) else BookResult.NotFound },
                onFailure = {
                    if (it is CancellationException) throw it
                    BookResult.Error(
                        it.localizedMessage ?: "网络加载失败，请检查网络或稍后重试",
                        OnlineLibrary.canSwitchSource(bookId),
                    )
                },
            )
        } else {
            val book = runCatching { BookLibrary.get(appContext).load(bookId) }.getOrNull()
            result = if (book != null) BookResult.Found(book) else BookResult.NotFound
        }
    }
    return result
}

/** 在线书加载失败页。可换源的小说显示换源入口。 */
@Composable
private fun BookLoadErrorPage(
    message: String,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSwitchSource: (() -> Unit)?,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppTheme.colors.background),
        contentAlignment = Alignment.Center,
    ) {
        EmptyState(
            icon = Icons.Outlined.CloudOff,
            title = "加载失败",
            description = message,
            modifier = Modifier.padding(horizontal = 24.dp),
            actions = buildList {
                add(EmptyStateAction("返回", onBack))
                onSwitchSource?.let { add(EmptyStateAction("换源", it)) }
                add(EmptyStateAction("重试", onRetry, isPrimary = true))
            },
        )
    }
}

@Composable
private fun BlankLoading() {
    Box(Modifier.fillMaxSize().background(AppTheme.colors.background))
}
