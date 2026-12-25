package com.huqp.read.reader.ui

import android.text.TextPaint
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.huqp.read.reader.pagination.ReaderPage
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import kotlinx.coroutines.flow.distinctUntilChanged

/** 计算滚动模式下某页切片顶部的衔接间距（章间留白 / 跨页补齐段距）。 */
internal fun scrollPageTopGapPx(
    chapterIndex: Int,
    page: ReaderPage,
    lineHeightPx: Float,
    paragraphSpacingPx: Float = lineHeightPx * 0.5f,
): Float = when {
    chapterIndex > 0 && page.indexInChapter == 0 -> lineHeightPx * 1.8f
    page.indexInChapter > 0 && page.lines.firstOrNull()?.isParagraphFirst == true -> paragraphSpacingPx
    else -> 0f
}

/** 计算滚动模式下某页切片的真实紧致内容高度（不含分页底部的空白余量）。 */
internal fun scrollPageContentHeightPx(
    page: ReaderPage,
    lineHeightPx: Float,
    titleLineHeightPx: Float,
    titleGapPx: Float,
): Float {
    var height = 0f
    if (page.titleLines.isNotEmpty()) {
        height += page.titleLines.size * titleLineHeightPx + titleGapPx
    }
    for (line in page.lines) {
        height += line.spaceBeforePx + lineHeightPx
    }
    return height.coerceAtLeast(lineHeightPx)
}

private sealed class ScrollSlot(val key: String) {
    class Page(
        val chapterIndex: Int,
        val page: ReaderPage,
        val topGapPx: Float,
        val contentHeightPx: Float,
    ) : ScrollSlot("p_${chapterIndex}_${page.indexInChapter}")

    class Failed(val chapterIndex: Int) : ScrollSlot("f_$chapterIndex")

    class Loading(val chapterIndex: Int) : ScrollSlot("l_$chapterIndex")

    data object BookEnd : ScrollSlot("book_end")
}

/**
 * 上下连续滚动阅读视口（方案 B 交互）：
 * - 固定纸感底纹、顶部页眉（书名/章节名）与底部页脚（全书页码 + 时间电量）；
 * - 中间区域以 `ReaderPage` 紧致高度切片无缝拼接，支持跨章连续上下滚动与零跳动预加载；
 * - 单击屏幕任意位置仅唤起/隐藏工具栏，开始手指滚动时自动收起工具栏。
 */
@Composable
fun ScrollReaderViewport(
    chapterCount: Int,
    pageCache: Map<Int, List<ReaderPage>>,
    failedChapters: Map<Int, Unit>,
    activeChapterIndex: Int,
    activePageIndex: Int,
    scrollJumpToken: Int,
    headerTitle: String,
    progressLabel: String,
    clockTime: String,
    batteryLevel: Int,
    palette: ReaderPalette,
    paint: TextPaint,
    lineHeightPx: Float,
    titlePaint: TextPaint,
    titleLineHeightPx: Float,
    titleGapPx: Float,
    contentHeightPx: Int,
    onVisiblePositionChanged: (chapterIndex: Int, pageIndex: Int) -> Unit,
    onScrollStarted: () -> Unit,
    onToggleToolbar: () -> Unit,
    onRetryChapter: (chapterIndex: Int) -> Unit,
    onSwitchSource: ((chapterIndex: Int) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val currentOnVisiblePositionChanged by rememberUpdatedState(onVisiblePositionChanged)
    val currentOnScrollStarted by rememberUpdatedState(onScrollStarted)
    val currentOnToggleToolbar by rememberUpdatedState(onToggleToolbar)

    val slots by remember(
        chapterCount,
        lineHeightPx,
        titleLineHeightPx,
        titleGapPx,
    ) {
        derivedStateOf {
            val out = ArrayList<ScrollSlot>(chapterCount + 32)
            for (c in 0 until chapterCount) {
                val pages = pageCache[c]
                when {
                    pages != null && pages.isNotEmpty() -> {
                        for (pg in pages) {
                            out += ScrollSlot.Page(
                                chapterIndex = c,
                                page = pg,
                                topGapPx = scrollPageTopGapPx(c, pg, lineHeightPx),
                                contentHeightPx = scrollPageContentHeightPx(
                                    page = pg,
                                    lineHeightPx = lineHeightPx,
                                    titleLineHeightPx = titleLineHeightPx,
                                    titleGapPx = titleGapPx,
                                ),
                            )
                        }
                    }
                    c in failedChapters -> out += ScrollSlot.Failed(c)
                    else -> out += ScrollSlot.Loading(c)
                }
            }
            if (chapterCount > 0) out += ScrollSlot.BookEnd
            out
        }
    }

    var lastHandledJumpToken by remember { mutableIntStateOf(-1) }
    var pendingJump by remember { mutableStateOf(true) }

    if (scrollJumpToken != lastHandledJumpToken) {
        lastHandledJumpToken = scrollJumpToken
        pendingJump = true
    }

    // 初始打开、目录跳章、切入滚动模式或字号/间距重排时精准定位到目标 (chapterIndex, pageIndex)
    LaunchedEffect(
        pendingJump,
        scrollJumpToken,
        activeChapterIndex,
        activePageIndex,
        pageCache[activeChapterIndex],
        failedChapters[activeChapterIndex],
    ) {
        if (!pendingJump) return@LaunchedEffect
        val targetPages = pageCache[activeChapterIndex]
        val resolvedPage = if (targetPages != null && targetPages.isNotEmpty()) {
            activePageIndex.coerceIn(0, targetPages.lastIndex)
        } else {
            0
        }
        val targetIndex = slots.indexOfFirst { slot ->
            when (slot) {
                is ScrollSlot.Page ->
                    slot.chapterIndex == activeChapterIndex && slot.page.indexInChapter == resolvedPage
                is ScrollSlot.Failed -> slot.chapterIndex == activeChapterIndex
                is ScrollSlot.Loading -> slot.chapterIndex == activeChapterIndex
                ScrollSlot.BookEnd -> false
            }
        }
        if (targetIndex >= 0) {
            listState.scrollToItem(targetIndex, 0)
        }
        if (targetPages != null || activeChapterIndex in failedChapters) {
            pendingJump = false
        }
    }

    // 实时追踪视口内阅读基准线（顶部下移 25%）对应的 (chapterIndex, pageIndex)
    LaunchedEffect(listState) {
        snapshotFlow {
            if (pendingJump) return@snapshotFlow null
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) return@snapshotFlow null
            val anchor = info.viewportStartOffset +
                (info.viewportEndOffset - info.viewportStartOffset) / 4
            val item = visible.firstOrNull { it.offset <= anchor && it.offset + it.size > anchor }
                ?: visible.first()
            when (val slot = slots.getOrNull(item.index)) {
                is ScrollSlot.Page -> slot.chapterIndex to slot.page.indexInChapter
                is ScrollSlot.Loading -> slot.chapterIndex to 0
                is ScrollSlot.Failed -> slot.chapterIndex to 0
                ScrollSlot.BookEnd, null -> null
            }
        }
            .distinctUntilChanged()
            .collect { pos ->
                if (pos != null) {
                    currentOnVisiblePositionChanged(pos.first, pos.second)
                }
            }
    }

    // 手指开始滑动即自动收起工具栏
    val hideOnScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && kotlin.math.abs(available.y) > 0.5f) {
                    currentOnScrollStarted()
                }
                return Offset.Zero
            }
        }
    }

    val placeholderHeightDp = with(density) { contentHeightPx.coerceAtLeast(160).toDp() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .readerPaperBackground(palette),
    ) {
        ReaderPageHeader(title = headerTitle, palette = palette)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .nestedScroll(hideOnScrollConnection)
                .pointerInput(Unit) {
                    detectTapGestures { currentOnToggleToolbar() }
                },
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(items = slots, key = { it.key }) { slot ->
                    when (slot) {
                        is ScrollSlot.Page -> {
                            val topGapDp = with(density) { slot.topGapPx.toDp() }
                            val heightDp = with(density) { slot.contentHeightPx.toDp() }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp),
                            ) {
                                if (slot.topGapPx > 0.5f) {
                                    Spacer(Modifier.height(topGapDp))
                                }
                                ReaderPageContent(
                                    page = slot.page,
                                    paint = paint,
                                    lineHeightPx = lineHeightPx,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(heightDp),
                                    titlePaint = titlePaint,
                                    titleLineHeightPx = titleLineHeightPx,
                                    titleGapPx = titleGapPx,
                                )
                            }
                        }

                        is ScrollSlot.Loading -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(placeholderHeightDp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.secondary.copy(alpha = 0.65f),
                                )
                            }
                        }

                        is ScrollSlot.Failed -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(placeholderHeightDp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Outlined.CloudOff,
                                        contentDescription = null,
                                        tint = palette.secondary,
                                        modifier = Modifier.size(30.dp),
                                    )
                                    Text(
                                        "本章加载失败",
                                        style = AppType.moduleTitle,
                                        color = palette.text,
                                        modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { onRetryChapter(slot.chapterIndex) }) {
                                            Text("重试本章", style = AppType.readerChrome, color = palette.text)
                                        }
                                        if (onSwitchSource != null) {
                                            Spacer(Modifier.width(8.dp))
                                            Button(
                                                onClick = { onSwitchSource(slot.chapterIndex) },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = AppTheme.colors.accent,
                                                    contentColor = AppTheme.colors.onAccent,
                                                ),
                                            ) {
                                                Text("换源", style = AppType.readerChrome)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        ScrollSlot.BookEnd -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "— 已读至最新章节 —",
                                    style = AppType.readerMeta,
                                    color = palette.secondary,
                                )
                            }
                        }
                    }
                }
            }
        }

        ReaderPageFooter(
            progressLabel = progressLabel,
            time = clockTime,
            batteryLevel = batteryLevel,
            palette = palette,
        )
    }
}
