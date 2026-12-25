package com.huqp.read.reader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.huqp.read.ui.components.AppShapes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huqp.read.reader.model.Chapter
import com.huqp.read.ui.theme.AppType
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/**
 * R5 目录抽屉：左侧滑出的全高面板（替换 R4 的临时目录弹层）。
 *
 * - 头部「目录 + 共 N 章」+ 关闭按钮，遮罩点击关闭
 * - 章节列表；当前章高亮（底色 + 加粗 + 「当前」角标），打开时自动定位到当前章
 * - 点击章节跳章（页码重置与抽屉关闭由 ReaderScreen 处理）
 */
@Composable
fun BoxScope.ReaderCatalogDrawer(
    visible: Boolean,
    chapters: List<Chapter>,
    currentIndex: Int,
    palette: ReaderPalette,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit,
    cachedChapters: Set<Int>? = null,
    onOpenCacheSheet: (() -> Unit)? = null,
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val drawerWidth = minOf(screenWidth * 0.82f, 340.dp)

    // 遮罩：点击空白处关闭
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.32f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
    }

    // 抽屉主体：左缘滑入，右缘 18dp 圆角呼应全局卡片语言
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally { -it } + fadeIn(),
        exit = slideOutHorizontally { -it } + fadeOut(),
        modifier = Modifier.align(Alignment.CenterStart),
    ) {
        val safeCurrentIndex = currentIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeCurrentIndex)
        // 快速关开（退出动画未结束时内容未卸载）也要重新定位到当前章
        LaunchedEffect(visible) {
            if (visible && chapters.isNotEmpty()) {
                listState.scrollToItem(currentIndex.coerceIn(0, chapters.lastIndex))
            }
        }
        val isScrollable by remember {
            derivedStateOf {
                val info = listState.layoutInfo
                val total = info.totalItemsCount
                val visibleItems = info.visibleItemsInfo
                total > 0 && visibleItems.isNotEmpty() &&
                    (visibleItems.size < total || listState.canScrollForward || listState.canScrollBackward)
            }
        }

        Column(
            modifier = Modifier
                .width(drawerWidth)
                .fillMaxHeight()
                .background(
                    palette.chromeBackground,
                    RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp),
                ),
        ) {
            // 头部：标题 + 章节数 + 关闭
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 24.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "目录",
                        fontSize = 20.sp,
                        color = palette.text,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (cachedChapters != null) {
                            "共 ${chapters.size} 章 · 已缓 ${cachedChapters.size}"
                        } else {
                            "共 ${chapters.size} 章"
                        },
                        style = AppType.readerMeta,
                        color = palette.secondary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (onOpenCacheSheet != null) {
                    Text(
                        text = "缓存",
                        style = AppType.readerChrome,
                        color = palette.text,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(CircleShape)
                            .background(palette.text.copy(alpha = 0.08f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onOpenCacheSheet,
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "关闭",
                    tint = palette.secondary,
                    modifier = Modifier
                        .size(40.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss,
                        )
                        .padding(8.dp),
                )
            }

            // 分隔线
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(1.dp)
                    .background(palette.secondary.copy(alpha = 0.15f)),
            )

            // 章节列表 + 右侧可拖拽快速进度条
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(chapters) { index, chapter ->
                        val selected = index == currentIndex
                        val cached = cachedChapters != null && index in cachedChapters
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = 12.dp,
                                    end = if (isScrollable) 24.dp else 12.dp,
                                    top = 3.dp,
                                    bottom = 3.dp,
                                )
                                .clip(AppShapes.Medium)
                                .background(
                                    if (selected) palette.text.copy(alpha = 0.08f) else Color.Transparent,
                                )
                                .clickable { onJump(index) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                chapter.title,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = when {
                                    selected -> palette.text
                                    cachedChapters != null && !cached -> palette.secondary.copy(alpha = 0.72f)
                                    else -> palette.text.copy(alpha = 0.82f)
                                },
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            if (cached && !selected) {
                                Text(
                                    "已缓",
                                    style = AppType.readerTabLabel,
                                    color = palette.secondary,
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                            if (selected) {
                                Text(
                                    "当前",
                                    style = AppType.readerTabLabel,
                                    color = palette.text,
                                    modifier = Modifier
                                        .padding(start = 8.dp)
                                        .border(1.dp, palette.text, AppShapes.Medium)
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }

                if (isScrollable) {
                    CatalogFastScrollbar(
                        listState = listState,
                        chapters = chapters,
                        palette = palette,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

private data class CatalogScrollMetrics(
    val progress: Float,
    val avgItemPx: Float,
    val maxScrollPx: Float,
    val visibleRatio: Float,
)

/**
 * 目录右侧可拖拽快速进度条：
 * - 右缘 32dp 透明拖拽热区（不挤占章节文字），按下即响应并支持点按跳转与拖动浏览
 * - 视觉滑块常驻 6dp 宽（最小高 48dp），拖动时加宽至 10dp 并显示当前章节预览气泡
 */
@Composable
private fun CatalogFastScrollbar(
    listState: LazyListState,
    chapters: List<Chapter>,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val verticalInsetPx = with(density) { 12.dp.toPx() }
    var viewportHeightPx by remember { mutableStateOf(0f) }
    var bubbleHeightPx by remember { mutableStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    var dragChapterIndex by remember { mutableStateOf(0) }

    val metrics by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val totalItems = info.totalItemsCount
            val visibleItems = info.visibleItemsInfo
            val viewportPx = info.viewportSize.height.toFloat()
            val avgItemPx = if (visibleItems.isNotEmpty()) {
                visibleItems.sumOf { it.size }.toFloat() / visibleItems.size
            } else {
                1f
            }
            val estimatedTotalPx = (totalItems * avgItemPx).coerceAtLeast(viewportPx)
            val maxScrollPx = (estimatedTotalPx - viewportPx).coerceAtLeast(0f)
            val scrollPx = listState.firstVisibleItemIndex * avgItemPx + listState.firstVisibleItemScrollOffset
            val progress = when {
                !listState.canScrollBackward -> 0f
                !listState.canScrollForward -> 1f
                maxScrollPx > 0f -> (scrollPx / maxScrollPx).coerceIn(0f, 1f)
                else -> 0f
            }
            val visibleRatio = if (estimatedTotalPx > 0f) (viewportPx / estimatedTotalPx).coerceIn(0f, 1f) else 1f
            CatalogScrollMetrics(progress, avgItemPx, maxScrollPx, visibleRatio)
        }
    }

    val currentChapters by rememberUpdatedState(chapters)
    val currentMetrics by rememberUpdatedState(metrics)
    val currentViewportHeightPx by rememberUpdatedState(viewportHeightPx)

    LaunchedEffect(listState) {
        snapshotFlow { if (isDragging) dragFraction else null }
            .collectLatest { fraction ->
                if (fraction == null) return@collectLatest
                val items = currentChapters
                if (items.isEmpty()) return@collectLatest
                val m = currentMetrics
                when {
                    fraction <= 0.001f -> listState.scrollToItem(0, 0)
                    fraction >= 0.999f -> listState.scrollToItem(items.lastIndex, 0)
                    else -> {
                        val targetPx = fraction * m.maxScrollPx
                        val avg = m.avgItemPx.coerceAtLeast(1f)
                        val targetItem = (targetPx / avg).toInt().coerceIn(0, items.lastIndex)
                        val targetOffset = (targetPx - targetItem * avg).roundToInt().coerceAtLeast(0)
                        listState.scrollToItem(targetItem, targetOffset)
                    }
                }
            }
    }

    val trackHeightPx = (viewportHeightPx - verticalInsetPx * 2f).coerceAtLeast(1f)
    val minThumbPx = with(density) { (if (isDragging) 56.dp else 48.dp).toPx() }.coerceAtMost(trackHeightPx)
    val maxThumbPx = (trackHeightPx * 0.45f).coerceIn(minThumbPx, trackHeightPx)
    val thumbHeightPx = (trackHeightPx * metrics.visibleRatio).coerceIn(minThumbPx, maxThumbPx)
    val scrollableRangePx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
    val activeFraction = if (isDragging) dragFraction else metrics.progress
    val thumbTopPx = verticalInsetPx + activeFraction * scrollableRangePx
    val thumbCenterPx = thumbTopPx + thumbHeightPx / 2f

    val trackWidth by animateDpAsState(if (isDragging) 4.dp else 3.dp, tween(120), label = "trackWidth")
    val trackColor by animateColorAsState(
        palette.secondary.copy(alpha = if (isDragging) 0.28f else 0.16f),
        tween(120),
        label = "trackColor",
    )
    val thumbWidth by animateDpAsState(if (isDragging) 10.dp else 6.dp, tween(120), label = "thumbWidth")
    val thumbColor by animateColorAsState(
        if (isDragging) palette.text.copy(alpha = 0.78f) else palette.secondary.copy(alpha = 0.55f),
        tween(120),
        label = "thumbColor",
    )

    Box(modifier = modifier.onSizeChanged { viewportHeightPx = it.height.toFloat() }) {
        // 拖动时在滑块左侧显示章节预览气泡
        val previewIndex = dragChapterIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        val previewTopPx = (thumbCenterPx - bubbleHeightPx / 2f)
            .coerceIn(verticalInsetPx, (viewportHeightPx - verticalInsetPx - bubbleHeightPx).coerceAtLeast(verticalInsetPx))
        AnimatedVisibility(
            visible = isDragging && chapters.isNotEmpty(),
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 42.dp)
                .offset { IntOffset(0, previewTopPx.roundToInt()) },
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .onSizeChanged { bubbleHeightPx = it.height.toFloat() }
                    .widthIn(min = 100.dp, max = 220.dp)
                    .shadow(elevation = 4.dp, shape = AppShapes.Medium)
                    .clip(AppShapes.Medium)
                    .background(palette.chromeBackground)
                    .border(0.8.dp, palette.secondary.copy(alpha = 0.22f), AppShapes.Medium)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    text = chapters.getOrNull(previewIndex)?.title.orEmpty(),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${previewIndex + 1} / ${chapters.size}",
                    fontSize = 11.sp,
                    color = palette.secondary,
                )
            }
        }

        // 右缘 32dp 透明拖拽热区（滑块与轨道中心对齐在距右缘 10dp 处）
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(32.dp)
                .pointerInput(Unit) {
                    fun updateFromY(y: Float) {
                        val tHeight = (currentViewportHeightPx - verticalInsetPx * 2f).coerceAtLeast(1f)
                        val activeMinThumb = with(density) { 56.dp.toPx() }.coerceAtMost(tHeight)
                        val tMaxThumb = (tHeight * 0.45f).coerceIn(activeMinThumb, tHeight)
                        val tThumbH = (tHeight * currentMetrics.visibleRatio).coerceIn(activeMinThumb, tMaxThumb)
                        val range = (tHeight - tThumbH).coerceAtLeast(1f)
                        val fraction = ((y - verticalInsetPx - tThumbH / 2f) / range).coerceIn(0f, 1f)
                        val lastIdx = (currentChapters.size - 1).coerceAtLeast(0)
                        dragFraction = fraction
                        dragChapterIndex = (fraction * lastIdx).roundToInt().coerceIn(0, lastIdx)
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        try {
                            updateFromY(down.position.y)
                            isDragging = true
                            do {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.pressed) {
                                    change.consume()
                                    updateFromY(change.position.y)
                                }
                            } while (change.pressed)
                        } finally {
                            isDragging = false
                        }
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .fillMaxHeight()
                    .width(20.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset { IntOffset(0, verticalInsetPx.roundToInt()) }
                        .width(trackWidth)
                        .height(with(density) { trackHeightPx.toDp() })
                        .background(trackColor, CircleShape),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset { IntOffset(0, thumbTopPx.roundToInt()) }
                        .width(thumbWidth)
                        .height(with(density) { thumbHeightPx.toDp() })
                        .background(thumbColor, CircleShape),
                )
            }
        }
    }
}
