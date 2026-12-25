package com.huqp.read.history

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.huqp.read.reader.history.HistoryDateGroup
import com.huqp.read.reader.history.ReadingHistoryEntry
import com.huqp.read.reader.history.ReadingHistoryReducer
import com.huqp.read.reader.history.ReadingHistoryStore
import com.huqp.read.reader.library.BookLibrary
import com.huqp.read.reader.library.OnlineLibrary
import com.huqp.read.ui.components.AppFilterChip
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.BookCoverAuto
import com.huqp.read.ui.components.EmptyState
import com.huqp.read.ui.components.ModuleSpacing
import com.huqp.read.ui.components.PagePadding
import com.huqp.read.ui.components.SubPageTopBar
import com.huqp.read.ui.components.groupCardSurface
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import kotlinx.coroutines.launch

private enum class HistoryFilter(val label: String) {
    All("全部"),
    Novel("小说"),
    Comic("漫画"),
}

/**
 * 阅读历史全屏子页：
 * - 仅记录进入阅读器后的书籍（在线小说、在线漫画、本地 TXT 统一呈现）
 * - 支持按日期分组（今天 / 昨天 / 更早）与小说/漫画筛选
 * - 点整行直接续读，未在书架的在线书可一键加入书架，支持单条删除与全部清空
 */
@Composable
fun ReadingHistoryScreen(
    onBack: () -> Unit,
    onOpenBook: (ReadingHistoryEntry) -> Unit,
    onShelfChanged: () -> Unit = {},
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    val appContext = context.applicationContext
    val store = remember { ReadingHistoryStore.get(appContext) }
    val library = remember { BookLibrary.get(appContext) }
    val scope = rememberCoroutineScope()

    val entries by store.entries.collectAsState()
    var filter by remember { mutableStateOf(HistoryFilter.All) }
    var showClearDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<ReadingHistoryEntry?>(null) }

    // 记录在线书当前是否在书架、本地书是否仍存在
    val shelfStatus = remember { mutableStateMapOf<String, Boolean>() }
    val localExists = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(Unit) {
        store.ensureLoaded()
    }

    LaunchedEffect(entries) {
        entries.forEach { entry ->
            if (entry.isOnline) {
                shelfStatus[entry.bookId] = runCatching { OnlineLibrary.isOnShelf(entry.bookId) }
                    .getOrDefault(false)
            } else {
                localExists[entry.bookId] = runCatching { library.contains(entry.bookId) }
                    .getOrDefault(false)
            }
        }
    }

    val hasNovel = remember(entries) { entries.any { !it.isComic } }
    val hasComic = remember(entries) { entries.any { it.isComic } }
    val showFilterRow = hasNovel && hasComic
    if (!showFilterRow && filter != HistoryFilter.All) {
        filter = HistoryFilter.All
    }

    val filtered = remember(entries, filter) {
        when (filter) {
            HistoryFilter.All -> entries
            HistoryFilter.Novel -> entries.filter { !it.isComic }
            HistoryFilter.Comic -> entries.filter { it.isComic }
        }
    }

    val nowMs = remember(filtered) { System.currentTimeMillis() }
    val grouped = remember(filtered, nowMs) {
        val byGroup = filtered.groupBy { ReadingHistoryReducer.dateGroupOf(it.lastReadAt, nowMs) }
        HistoryDateGroup.entries.mapNotNull { group ->
            byGroup[group]?.takeIf { it.isNotEmpty() }?.let { group to it }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        SubPageTopBar(
            title = "阅读历史",
            onBack = onBack,
            actions = {
                if (entries.isNotEmpty()) {
                    TextButton(onClick = { showClearDialog = true }) {
                        Text("清空", style = AppType.body, color = colors.secondaryText)
                    }
                }
            },
        )

        if (showFilterRow) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = PagePadding, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HistoryFilter.entries.forEach { item ->
                    AppFilterChip(
                        label = item.label,
                        selected = filter == item,
                        onClick = { filter = item },
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                EmptyState(
                    icon = Icons.Outlined.History,
                    title = "暂无阅读历史",
                    description = "打开书籍或漫画进入阅读器后\n会自动记录在这里，方便随时续读",
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = PagePadding,
                    end = PagePadding,
                    top = 8.dp,
                    bottom = ModuleSpacing,
                ),
            ) {
                grouped.forEach { (group, groupEntries) ->
                    item(key = "header:${group.name}") {
                        Text(
                            text = group.label,
                            style = AppType.caption,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 6.dp),
                        )
                    }
                    item(key = "card:${group.name}") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .groupCardSurface(),
                        ) {
                            groupEntries.forEachIndexed { idx, entry ->
                                val onShelf = if (entry.isOnline) {
                                    shelfStatus[entry.bookId]
                                } else {
                                    localExists[entry.bookId]
                                }
                                HistoryRow(
                                    entry = entry,
                                    onShelf = onShelf,
                                    timeLabel = ReadingHistoryReducer.formatRelativeTime(entry.lastReadAt, nowMs),
                                    onClick = {
                                        if (!entry.isOnline && localExists[entry.bookId] == false) {
                                            Toast.makeText(
                                                appContext,
                                                "该本地文件已移出书架，无法直接打开",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                            return@HistoryRow
                                        }
                                        onOpenBook(entry)
                                    },
                                    onLongClick = { pendingDelete = entry },
                                    onAddToShelf = if (entry.isOnline && onShelf == false) {
                                        {
                                            scope.launch {
                                                val ok = runCatching {
                                                    OnlineLibrary.addToShelfFromReader(entry.bookId)
                                                }.getOrDefault(false)
                                                if (ok) {
                                                    shelfStatus[entry.bookId] = true
                                                    onShelfChanged()
                                                    Toast.makeText(
                                                        appContext,
                                                        if (entry.isComic) "已加入漫画架" else "已加入书架",
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                } else {
                                                    Toast.makeText(
                                                        appContext,
                                                        "书源记录已失效，请回书架重新搜索",
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }
                                        }
                                    } else null,
                                    onDelete = { pendingDelete = entry },
                                )
                                if (idx < groupEntries.lastIndex) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = colors.divider,
                                        modifier = Modifier.padding(start = 76.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            shape = AppShapes.Large,
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除历史记录") },
            text = { Text("确定移除《${target.title}》的阅读历史吗？不会影响书架与已缓存内容。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch { store.remove(target.bookId) }
                        pendingDelete = null
                    },
                ) { Text("删除", color = colors.statusError) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }

    if (showClearDialog) {
        AlertDialog(
            shape = AppShapes.Large,
            onDismissRequest = { showClearDialog = false },
            title = { Text("清空阅读历史") },
            text = { Text("确定清空全部 ${entries.size} 条阅读历史吗？书架与离线缓存不受影响。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch { store.clearAll() }
                        showClearDialog = false
                    },
                ) { Text("清空", color = colors.statusError) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryRow(
    entry: ReadingHistoryEntry,
    onShelf: Boolean?,
    timeLabel: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onAddToShelf: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val colors = AppTheme.colors
    val unit = if (entry.isComic) "话" else "章"
    val chapterLine = buildString {
        if (entry.chapterTitle.isNotBlank()) {
            append(entry.chapterTitle)
        } else {
            append("第 ${entry.chapterIndex + 1} $unit")
        }
        if (entry.chapterCount > 0 || entry.fraction > 0f) {
            append(" · ${entry.displayPercent}%")
        }
    }
    val metaLine = buildString {
        if (entry.author.isNotBlank()) {
            append(entry.author)
            append(" · ")
        }
        append(entry.sourceName.ifBlank { if (entry.isComic) "在线漫画" else if (entry.isOnline) "在线书源" else "本地 TXT" })
        if (timeLabel.isNotBlank()) {
            append(" · ")
            append(timeLabel)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCoverAuto(
            title = entry.title,
            author = entry.author,
            coverUrl = entry.coverUrl,
            modifier = Modifier
                .width(48.dp)
                .aspectRatio(3f / 4f),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.title,
                    style = AppType.bookTitle,
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (entry.isComic) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "漫画",
                        style = AppType.badge,
                        color = colors.accent,
                        modifier = Modifier
                            .clip(AppShapes.Small)
                            .background(colors.accentSoft)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = chapterLine,
                style = AppType.caption,
                color = colors.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = metaLine,
                style = AppType.caption,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.width(8.dp))

        when {
            onAddToShelf != null -> {
                Text(
                    text = "加书架",
                    style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                    color = colors.accent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.accentSoft)
                        .clickable(onClick = onAddToShelf)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            entry.isOnline && onShelf == true -> {
                Text(
                    text = "在架",
                    style = AppType.badge,
                    color = colors.secondaryText,
                )
            }
            !entry.isOnline && onShelf == false -> {
                Text(
                    text = "已移除",
                    style = AppType.badge,
                    color = colors.secondaryText,
                )
            }
        }

        IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "删除历史",
                tint = colors.secondaryText,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
