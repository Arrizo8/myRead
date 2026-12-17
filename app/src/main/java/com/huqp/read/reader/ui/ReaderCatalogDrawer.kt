package com.huqp.read.reader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import com.huqp.read.ui.components.AppShapes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huqp.read.reader.model.Chapter
import com.huqp.read.ui.theme.AppType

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
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex)
        // 快速关开（退出动画未结束时内容未卸载）也要重新定位到当前章
        LaunchedEffect(visible) {
            if (visible) listState.scrollToItem(currentIndex)
        }

        Column(
            modifier = Modifier
                .width(drawerWidth)
                .fillMaxHeight()
                .background(
                    palette.background,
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
                        "共 ${chapters.size} 章",
                        style = AppType.readerMeta,
                        color = palette.secondary,
                        modifier = Modifier.padding(top = 2.dp),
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

            // 章节列表
            LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                itemsIndexed(chapters) { index, chapter ->
                    val selected = index == currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 3.dp)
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
                            color = if (selected) palette.text else palette.text.copy(alpha = 0.75f),
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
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
        }
    }
}
