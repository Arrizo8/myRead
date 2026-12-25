package com.huqp.read.bookdetail

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.huqp.read.offline.BookDownloadTask
import com.huqp.read.offline.DownloadTaskStatus
import com.huqp.read.offline.OfflineCacheSheet
import com.huqp.read.offline.OfflineDownloadManager
import com.huqp.read.reader.library.OnlineLibrary
import com.huqp.read.reader.model.Chapter
import com.huqp.read.reader.model.ReaderBook
import com.huqp.read.reader.prefs.ReadingProgress
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.BookCoverAuto
import com.huqp.read.ui.components.ModuleSpacing
import com.huqp.read.ui.components.PagePadding
import com.huqp.read.ui.components.SubPageTopBar
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import com.huqp.read.ui.theme.MYReadTheme
import io.legado.app.LegadoEngine
import kotlinx.coroutines.launch

/**
 * R6 书籍详情页：大书封 + 衬线书名 + 简介 + 目录 + 「立即阅读」胶囊按钮。
 * 链路中的一环：书架（含搜索）→ 详情 → 阅读器。
 *
 * @param progress 当前阅读进度（null = 还没读过），用于「继续阅读」与目录高亮
 * @param onRead 立即/继续阅读：进阅读器并恢复上次位置
 * @param onReadChapter 目录跳章：进阅读器并定位到指定章
 */
@Composable
fun BookDetailScreen(
    book: ReaderBook,
    progress: ReadingProgress?,
    onBack: () -> Unit,
    onRead: () -> Unit,
    onReadChapter: (Int) -> Unit,
    onOpenOfflineManager: (() -> Unit)? = null,
    onShelfChanged: (() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var reverseOrder by rememberSaveable(book.id) { mutableStateOf(false) }
    var showCacheSheet by remember { mutableStateOf(false) }

    val tasksMap by OfflineDownloadManager.tasks.collectAsState()
    val cacheVersion by OfflineDownloadManager.cacheVersion.collectAsState()
    val activeTask = tasksMap[book.id]
    var cachedChapters by remember(book.id) { mutableStateOf<Set<Int>>(emptySet()) }

    LaunchedEffect(book.id, book.isOnline, cacheVersion) {
        if (book.isOnline && OnlineLibrary.isOnlineId(book.id)) {
            cachedChapters = runCatching {
                LegadoEngine.getCachedChapterIndices(OnlineLibrary.bookUrlOf(book.id))
            }.getOrDefault(emptySet())
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        SubPageTopBar(title = "", onBack = onBack)

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = PagePadding,
                end = PagePadding,
                top = 4.dp,
                bottom = ModuleSpacing,
            ),
        ) {
            item {
                Header(
                    book = book,
                    progress = progress,
                    cachedCount = if (book.isOnline) cachedChapters.size else 0,
                )
            }
            item { Spacer(Modifier.height(ModuleSpacing)) }
            item {
                ActionButtonsRow(
                    book = book,
                    progress = progress,
                    downloadTask = activeTask,
                    onRead = onRead,
                    onCacheClick = if (book.isOnline) {
                        { showCacheSheet = true }
                    } else null,
                )
            }
            item { Spacer(Modifier.height(ModuleSpacing)) }
            item { IntroSection(book = book) }
            item { Spacer(Modifier.height(ModuleSpacing)) }
            item {
                CatalogHeader(
                    chapterCount = book.chapterCount,
                    cachedCount = if (book.isOnline) cachedChapters.size else null,
                    unit = if (book.isComic) "话" else "章",
                    reverseOrder = reverseOrder,
                    hasProgress = progress != null && book.chapterCount > 0,
                    onToggleOrder = { reverseOrder = !reverseOrder },
                    onLocateCurrent = {
                        val current = progress?.chapterIndex ?: return@CatalogHeader
                        val displayIdx = if (reverseOrder) {
                            (book.chapterCount - 1 - current).coerceAtLeast(0)
                        } else {
                            current.coerceIn(0, (book.chapterCount - 1).coerceAtLeast(0))
                        }
                        scope.launch { listState.animateScrollToItem(6 + displayIdx) }
                    },
                )
            }
            // 目录逐章懒加载：本地导入书可能上千章，全部塞进单个 item 会一次性组合卡死
            items(book.chapterCount) { pos ->
                val index = if (reverseOrder) book.chapterCount - 1 - pos else pos
                CatalogRow(
                    chapter = book.chapter(index),
                    isCurrent = index == progress?.chapterIndex,
                    isCached = if (book.isOnline) (index in cachedChapters) else null,
                    showDivider = pos < book.chapterCount - 1,
                    onClick = { onReadChapter(index) },
                )
            }
        }
    }

    if (showCacheSheet && book.isOnline) {
        OfflineCacheSheet(
            book = book,
            currentChapterIndex = progress?.chapterIndex ?: 0,
            cachedCount = cachedChapters.size,
            onDismiss = { showCacheSheet = false },
            onOpenOfflineManager = onOpenOfflineManager,
            onAutoAddedToShelf = onShelfChanged,
        )
    }
}

/** 头部：大书封（唯一允许投影的焦点位）+ 衬线书名/作者 + 进度与缓存信息 */
@Composable
private fun Header(book: ReaderBook, progress: ReadingProgress?, cachedCount: Int = 0) {
    val colors = AppTheme.colors
    Row(modifier = Modifier.fillMaxWidth()) {
        BookCoverAuto(
            book = book,
            withShadow = true,
            modifier = Modifier
                .height(190.dp)
                .aspectRatio(3f / 4f),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.heightIn(min = 190.dp)) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = book.title,
                style = AppType.heroBookTitle,
                color = colors.primaryText,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = book.author,
                style = AppType.bookAuthor,
                color = colors.secondaryText,
            )
            Spacer(Modifier.height(12.dp))
            val unit = if (book.isComic) "话" else "章"
            Text(
                text = "共 ${book.chapterCount} $unit · ${
                    when {
                        book.isComic -> "在线漫画源"
                        book.isOnline -> "在线书源"
                        else -> "本地导入"
                    }
                }",
                style = AppType.caption,
                color = colors.secondaryText,
            )
            // 书源侧最新章节：让用户知道书源是否已经更新到最新
            if (book.isOnline) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = book.latestChapterTitle?.let {
                        if (book.isComic) "最新话：$it" else "最新章节：$it"
                    } ?: "书源暂无最新更新信息",
                    style = AppType.caption,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (book.newChapterCount > 0) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "书源已更新 ${book.newChapterCount} $unit",
                        style = AppType.caption,
                        color = colors.statusWarning,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (progress != null) {
                val percent = progress.displayPercent(book.chapterCount)
                val displayChapter = if (book.chapterCount > 0) {
                    progress.chapterIndex.coerceIn(0, book.chapterCount - 1) + 1
                } else {
                    progress.chapterIndex + 1
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "已读 $percent% · 读至第 $displayChapter $unit",
                    style = AppType.caption,
                    color = colors.accent,
                )
            }
            if (book.isOnline && cachedCount > 0) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "离线已缓存 $cachedCount $unit",
                    style = AppType.caption,
                    color = colors.statusOk,
                )
            }
        }
    }
}

/** 立即/继续阅读主胶囊 + 在线书「离线缓存」次胶囊（下载中内联展示进度条） */
@Composable
private fun ActionButtonsRow(
    book: ReaderBook,
    progress: ReadingProgress?,
    downloadTask: BookDownloadTask?,
    onRead: () -> Unit,
    onCacheClick: (() -> Unit)?,
) {
    val colors = AppTheme.colors
    val label = if (progress == null || book.chapterCount <= 0) {
        "立即阅读"
    } else {
        "继续阅读 · ${book.chapter(progress.chapterIndex.coerceIn(0, book.chapterCount - 1)).title}"
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .clip(CircleShape)
                .background(colors.accent)
                .clickable(onClick = onRead)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = AppType.bodyEmphasis,
                color = colors.onAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onCacheClick != null) {
            val isActive = downloadTask != null && downloadTask.isActiveOrPaused
            val cacheLabel = when (downloadTask?.status) {
                DownloadTaskStatus.Downloading -> "${downloadTask.completedCount}/${downloadTask.totalCount}"
                DownloadTaskStatus.Paused -> "已暂停"
                DownloadTaskStatus.Failed -> "重试缓存"
                else -> "离线缓存"
            }
            Box(
                modifier = Modifier
                    .height(48.dp)
                    .clip(CircleShape)
                    .background(colors.cardBackground)
                    .border(0.8.dp, if (isActive) colors.accent else colors.cardBorder, CircleShape)
                    .clickable(onClick = onCacheClick),
                contentAlignment = Alignment.Center,
            ) {
                if (isActive) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .align(Alignment.CenterStart),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(downloadTask.progress)
                                .fillMaxHeight()
                                .background(colors.accentSoft),
                        )
                    }
                }
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudDownload,
                        contentDescription = null,
                        tint = if (isActive) colors.accent else colors.primaryText,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = cacheLabel,
                        style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                        color = if (isActive) colors.accent else colors.primaryText,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 简介模块：超过 3 行默认折叠，行尾「展开 / 收起」切换；短简介界面零变化 */
@Composable
private fun IntroSection(book: ReaderBook) {
    val colors = AppTheme.colors
    var expanded by rememberSaveable(book.id) { mutableStateOf(false) }
    // 简介是否真的超过折叠行数（决定要不要显示展开按钮）
    var hasOverflow by remember(book.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
    ) {
        Text(
            text = "简介",
            style = AppType.moduleTitle,
            color = colors.primaryText,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = book.intro,
            style = AppType.body,
            color = colors.primaryText,
            maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_INTRO_LINES,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout ->
                // 折叠态超行 → 显示「展开」；展开态曾超行 → 保留「收起」
                if (!expanded) hasOverflow = layout.hasVisualOverflow
            },
        )
        if (hasOverflow) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = AppType.caption,
                    color = colors.accent,
                    modifier = Modifier
                        .clip(AppShapes.Medium)
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

private const val COLLAPSED_INTRO_LINES = 3

/** 目录模块标题行：章数 + 已缓存数 + 定位当前章 + 正序/倒序切换 */
@Composable
private fun CatalogHeader(
    chapterCount: Int,
    cachedCount: Int? = null,
    unit: String = "章",
    reverseOrder: Boolean,
    hasProgress: Boolean,
    onToggleOrder: () -> Unit,
    onLocateCurrent: () -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "目录",
            style = AppType.moduleTitle,
            color = colors.primaryText,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (cachedCount != null && cachedCount > 0) {
                "共 $chapterCount $unit · 已缓 $cachedCount"
            } else {
                "共 $chapterCount $unit"
            },
            style = AppType.caption,
            color = colors.secondaryText,
        )
        Spacer(Modifier.weight(1f))
        if (hasProgress) {
            Text(
                text = "定位",
                style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                color = colors.accent,
                modifier = Modifier
                    .clip(AppShapes.Medium)
                    .clickable(onClick = onLocateCurrent)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Text(
            text = if (reverseOrder) "倒序" else "正序",
            style = AppType.caption.copy(fontWeight = FontWeight.Medium),
            color = colors.secondaryText,
            modifier = Modifier
                .clip(AppShapes.Medium)
                .clickable(onClick = onToggleOrder)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
    Spacer(Modifier.height(4.dp))
}

/** 目录单行：当前读到的章高亮，在线书显示已缓标识，点击直接跳章阅读 */
@Composable
private fun CatalogRow(
    chapter: Chapter,
    isCurrent: Boolean,
    isCached: Boolean? = null,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppShapes.Medium)
                .clickable(onClick = onClick)
                .padding(vertical = 12.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = chapter.title,
                style = if (isCurrent) AppType.bodyEmphasis else AppType.body,
                color = when {
                    isCurrent -> colors.accent
                    isCached == false -> colors.secondaryText
                    else -> colors.primaryText
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isCurrent) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "读至此处",
                    style = AppType.caption,
                    color = colors.accent,
                )
            }
            if (isCached == true) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "已缓",
                    style = AppType.badge,
                    color = colors.accent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.accentSoft)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
        }
    }
}

@Preview(name = "浅色", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun BookDetailLightPreview() {
    MYReadTheme(darkTheme = false) {
        BookDetailScreen(
            book = previewBook,
            progress = ReadingProgress(chapterIndex = 1, pageIndex = 2, fraction = 0.3f),
            onBack = {},
            onRead = {},
            onReadChapter = {},
        )
    }
}

/** 预览用占位书（仅 IDE 预览可见，不参与运行时） */
private val previewBook = ReaderBook(
    id = "preview",
    title = "示例书籍",
    author = "示例作者",
    cover = 0,
    intro = "这是一段用于预览排版的示例简介文字。",
    chapters = listOf(
        Chapter(index = 0, title = "第1章 示例一", text = "示例正文。"),
        Chapter(index = 1, title = "第2章 示例二", text = "示例正文。"),
    ),
)

@Preview(name = "深色", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun BookDetailDarkPreview() {
    MYReadTheme(darkTheme = true) {
        BookDetailScreen(
            book = previewBook,
            progress = null,
            onBack = {},
            onRead = {},
            onReadChapter = {},
        )
    }
}
