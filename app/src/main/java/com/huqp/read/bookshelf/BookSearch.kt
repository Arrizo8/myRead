package com.huqp.read.bookshelf

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.huqp.read.reader.model.ContentChannel
import com.huqp.read.ui.components.AppFilterChip
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.BookCoverAuto
import com.huqp.read.ui.components.EmptyState
import com.huqp.read.ui.components.EmptyStateAction
import com.huqp.read.ui.components.ModuleSpacing
import com.huqp.read.ui.components.PagePadding
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import com.huqp.read.ui.theme.MYReadTheme
import io.legado.app.data.entities.SearchBook
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 书架搜索态。由 AppNavHost 持有：点搜索结果进详情时书架页会离开组合，
 * 状态放这里，返回书架时结果不丢。
 *
 * 按 [ContentChannel]（小说 / 漫画）隔离搜索范围与缓存快照：
 * 从小说架点搜索默认只搜小说源，从漫画架点搜索默认只搜漫画源，避免互相淹没与串台。
 */
class BookSearchState {
    private data class ChannelSnapshot(
        val query: String = "",
        val error: String? = null,
        val results: List<SearchBook> = emptyList(),
        val hasSearched: Boolean = false,
    )

    private val snapshots = mutableMapOf<ContentChannel, ChannelSnapshot>()

    var searching by mutableStateOf(false)
    var channel by mutableStateOf(ContentChannel.Novel)
    var query by mutableStateOf("")
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var results by mutableStateOf<List<SearchBook>>(emptyList(), referentialEqualityPolicy())

    /** 本轮输入是否已经点过搜索：「没有搜到」空态只在真正搜过之后才出现 */
    var hasSearched by mutableStateOf(false)

    /** 每次从书架页点进搜索态 +1，搜索框据此只在进入那一刻拉起键盘 */
    var openTick by mutableIntStateOf(0)

    /**
     * 待执行的自动搜索关键词（来自 `am start --es q 关键词`，仅 debuggable 包写入）：
     * 模拟器/CI 无法输入中文，用它注入关键词做端到端验证。
     */
    var pendingQuery by mutableStateOf<String?>(null)

    private var searchJob: Job? = null
    private var searchRequest = 0L

    /** 从书架指定频道打开搜索页：保存另一频道快照并恢复目标频道上次搜索态 */
    fun open(targetChannel: ContentChannel) {
        if (channel != targetChannel) {
            saveCurrentSnapshot()
            cancelOngoing()
            channel = targetChannel
            restoreSnapshot(targetChannel)
        }
        searching = true
        openTick++
    }

    /**
     * 在搜索页内切换频道（小说 ↔ 漫画）。
     * 若当前输入框有关键词则保留关键词供立即重搜；若为空则恢复目标频道历史快照。
     * 返回 true 表示有非空关键词需要立即重搜。
     */
    fun switchChannel(targetChannel: ContentChannel): Boolean {
        if (channel == targetChannel) return false
        val carryQuery = query.trim()
        saveCurrentSnapshot()
        cancelOngoing()
        channel = targetChannel
        return if (carryQuery.isNotEmpty()) {
            query = carryQuery
            error = null
            results = emptyList()
            hasSearched = false
            true
        } else {
            restoreSnapshot(targetChannel)
            false
        }
    }

    private fun saveCurrentSnapshot() {
        snapshots[channel] = ChannelSnapshot(
            query = query,
            error = error,
            results = results,
            hasSearched = hasSearched,
        )
    }

    private fun restoreSnapshot(target: ContentChannel) {
        val snap = snapshots[target] ?: ChannelSnapshot()
        query = snap.query
        error = snap.error
        results = snap.results
        hasSearched = snap.hasSearched
        busy = false
    }

    private fun cancelOngoing() {
        ++searchRequest
        searchJob?.cancel()
        searchJob = null
        busy = false
    }

    internal fun search(
        scope: CoroutineScope,
        keyword: String,
        find: suspend (String, suspend (List<SearchBook>) -> Unit) -> List<SearchBook>,
    ) {
        if (keyword.isBlank()) return
        val request = ++searchRequest
        searchJob?.cancel()
        hasSearched = true
        busy = true
        error = null
        results = emptyList()
        searchJob = scope.launch {
            val uiContext = coroutineContext.minusKey(Job)
            try {
                val found = find(keyword) { snapshot ->
                    withContext(uiContext) {
                        if (request == searchRequest) results = snapshot
                    }
                }
                if (request == searchRequest) results = found
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (request == searchRequest) error = e.localizedMessage ?: "搜索失败"
            } finally {
                if (request == searchRequest) busy = false
            }
        }
    }
}

/**
 * 全屏搜索态：返回 + 胶囊搜索框 + 频道范围切换（小说源 / 漫画源）+ 多源聚合结果。
 * 点结果进详情（加入书架 + 拉取详情/目录在路由侧完成）。
 */
@Composable
fun BookSearchView(
    state: BookSearchState,
    onSearch: () -> Unit,
    onSwitchChannel: (ContentChannel) -> Unit,
    onBack: () -> Unit,
    onOpenBook: (SearchBook) -> Unit,
) {
    val colors = AppTheme.colors
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val channel = state.channel
    val otherChannel = if (channel == ContentChannel.Novel) ContentChannel.Comic else ContentChannel.Novel

    // 只在从书架页进入搜索态时自动聚焦拉键盘；从详情页返回时不打扰用户看结果
    LaunchedEffect(state.openTick) { focusRequester.requestFocus() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = PagePadding, top = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = colors.primaryText,
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(CircleShape)
                    .background(colors.cardBackground)
                    .border(0.5.dp, colors.cardBorder, CircleShape)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = colors.secondaryText,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = state.query,
                    onValueChange = {
                        state.query = it
                        // 重新输入视为新一轮搜索：先收起上一轮的空态判断
                        state.hasSearched = false
                    },
                    singleLine = true,
                    textStyle = AppType.body.copy(color = colors.primaryText),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboard?.hide()
                            onSearch()
                        },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester),
                    decorationBox = { innerField ->
                        Box {
                            if (state.query.isEmpty()) {
                                Text(
                                    text = "搜索${channel.label}名 / 作者",
                                    style = AppType.body,
                                    color = colors.secondaryText,
                                    maxLines = 1,
                                )
                            }
                            innerField()
                        }
                    },
                )
                if (state.query.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "清空",
                        tint = colors.secondaryText,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .clickable {
                                state.query = ""
                                state.hasSearched = false
                            },
                    )
                }
            }
        }

        // 搜索范围切换条：默认锁定进入时的频道，支持一键切到另一频道重搜
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PagePadding, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ContentChannel.entries.forEach { target ->
                AppFilterChip(
                    label = "搜${target.label}源",
                    selected = channel == target,
                    onClick = {
                        if (channel != target) {
                            keyboard?.hide()
                            onSwitchChannel(target)
                        }
                    },
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = PagePadding,
                end = PagePadding,
                top = 4.dp,
                bottom = ModuleSpacing,
            ),
        ) {
            val searchError = state.error
            when {
                state.busy && state.results.isEmpty() -> {
                    item {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator() }
                    }
                }
                searchError != null -> {
                    item {
                        Text(
                            text = searchError,
                            style = AppType.body,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
                !state.busy && state.hasSearched && state.results.isEmpty() && state.query.isNotBlank() -> {
                    item {
                        EmptyState(
                            icon = Icons.Outlined.Search,
                            title = "没有搜到「${state.query}」",
                            description = "当前仅在${channel.label}书源中搜索\n换个关键词，或检查${channel.label}书源是否已启用",
                            modifier = Modifier.padding(top = 48.dp),
                            actions = listOf(
                                EmptyStateAction(
                                    label = "改搜${otherChannel.label}源",
                                    onClick = { onSwitchChannel(otherChannel) },
                                ),
                            ),
                        )
                    }
                }
                else -> {
                    itemsIndexed(
                        items = state.results,
                        key = { _, book -> "${book.type}::${book.name}::${book.author}" },
                    ) { index, book ->
                        SearchResultRow(book, onClick = { onOpenBook(book) })
                        if (index < state.results.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = colors.divider,
                                modifier = Modifier.padding(start = 68.dp),
                            )
                        }
                    }
                    if (state.busy) {
                        item(key = "searching-footer") {
                            // 流式搜索提示：已有结果先展示，其余源还在路上
                            Text(
                                text = "正在搜索其余${channel.label}书源…",
                                style = AppType.caption,
                                color = colors.secondaryText,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(book: SearchBook, onClick: () -> Unit) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Medium)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCoverAuto(
            title = book.name,
            author = book.author,
            coverUrl = book.coverUrl,
            modifier = Modifier
                .width(56.dp)
                .aspectRatio(3f / 4f),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = book.name,
                style = AppType.bookTitle,
                color = colors.primaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildAnnotatedString {
                    if (book.author.isNotBlank()) {
                        withStyle(AppType.bookAuthor.toSpanStyle()) { append(book.author) }
                        append(" · ")
                    }
                    append(book.originName.ifBlank { "在线书源" })
                },
                style = AppType.caption,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            book.latestChapterTitle?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "最新：$it",
                    style = AppType.caption,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Preview(name = "浅色", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun BookSearchViewLightPreview() {
    MYReadTheme(darkTheme = false) {
        BookSearchView(
            state = remember { BookSearchState() },
            onSearch = {},
            onSwitchChannel = {},
            onBack = {},
            onOpenBook = {},
        )
    }
}

@Preview(name = "深色", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun BookSearchViewDarkPreview() {
    MYReadTheme(darkTheme = true) {
        BookSearchView(
            state = remember { BookSearchState() },
            onSearch = {},
            onSwitchChannel = {},
            onBack = {},
            onOpenBook = {},
        )
    }
}
