package com.huqp.read.offline

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import com.huqp.read.reader.library.OnlineLibrary
import com.huqp.read.reader.model.ReaderBook
import com.huqp.read.reader.prefs.ReaderPreferences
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
import io.legado.app.LegadoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private enum class OfflineBookFilter(val label: String) {
    All("全部"),
    Novel("小说"),
    Comic("漫画"),
}

/**
 * 方案 B：独立的「离线与缓存管理」子页
 * - 顶部空间总览卡（小说 / 漫画 / 临时分段条 + 可离线本数 + 右上「清临时」）
 * - 分区 1：下载队列（支持全部暂停/继续、单本暂停/继续/重试/取消）
 * - 分区 2：已缓存书籍列表（按空间倒序，支持全部/小说/漫画筛选、续缓与单本清缓存）
 */
@Composable
fun OfflineManagerScreen(
    onBack: () -> Unit,
    onOpenBook: (String) -> Unit,
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    val appContext = context.applicationContext
    val prefs = remember { ReaderPreferences(appContext) }
    val imageLoader = remember { SingletonImageLoader.get(appContext) }
    val scope = rememberCoroutineScope()

    val tasksMap by OfflineDownloadManager.tasks.collectAsState()
    val cacheVersion by OfflineDownloadManager.cacheVersion.collectAsState()

    var overview by remember { mutableStateOf<LegadoEngine.EngineCacheOverview?>(null) }
    var coilCacheBytes by remember { mutableStateOf(0L) }
    var filter by remember { mutableStateOf(OfflineBookFilter.All) }
    var clearingTemp by remember { mutableStateOf(false) }
    var pendingClearBook by remember { mutableStateOf<LegadoEngine.CachedBookSummary?>(null) }
    var sheetTarget by remember { mutableStateOf<Triple<ReaderBook, Int, Int>?>(null) }

    suspend fun reloadOverview() {
        val (ov, coil) = withContext(Dispatchers.IO) {
            val engineOv = runCatching { LegadoEngine.getCacheOverview() }
                .getOrDefault(LegadoEngine.EngineCacheOverview(emptyList(), 0L, 0L, 0L))
            val coilBytes = runCatching {
                val dir = imageLoader.diskCache?.directory?.toFile()
                    ?: File(appContext.cacheDir, "image_cache")
                dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
            }.getOrDefault(0L)
            engineOv to coilBytes
        }
        overview = ov
        coilCacheBytes = coil
    }

    LaunchedEffect(cacheVersion) {
        reloadOverview()
    }

    val queueTasks = remember(tasksMap) {
        tasksMap.values
            .filter { it.isActiveOrPaused || it.status == DownloadTaskStatus.Failed }
            .sortedByDescending { it.createdAt }
    }
    val hasRunning = queueTasks.any { it.status == DownloadTaskStatus.Downloading }

    val cachedBooks = overview?.books.orEmpty()
    val filteredBooks = remember(cachedBooks, filter) {
        when (filter) {
            OfflineBookFilter.All -> cachedBooks
            OfflineBookFilter.Novel -> cachedBooks.filter { !it.isComic }
            OfflineBookFilter.Comic -> cachedBooks.filter { it.isComic }
        }
    }

    val novelBytes = overview?.novelBytes ?: 0L
    val comicBytes = overview?.comicBytes ?: 0L
    val tempBytes = (overview?.tempBytes ?: 0L) + coilCacheBytes
    val totalBytes = novelBytes + comicBytes + tempBytes

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        SubPageTopBar(
            title = "离线与缓存",
            onBack = onBack,
            actions = {
                TextButton(
                    enabled = !clearingTemp && tempBytes > 0L,
                    onClick = {
                        clearingTemp = true
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { LegadoEngine.clearTempEngineCache() }
                                runCatching {
                                    imageLoader.diskCache?.directory?.toFile()
                                        ?.takeIf { it.exists() }
                                        ?.listFiles()
                                        ?.forEach { it.deleteRecursively() }
                                }
                            }
                            OfflineDownloadManager.notifyCacheMutated()
                            reloadOverview()
                            clearingTemp = false
                            Toast.makeText(appContext, "已清理临时缓存", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text(
                        text = if (clearingTemp) "清理中…" else if (tempBytes > 0L) "清临时" else "已清理",
                        style = AppType.body,
                        color = if (tempBytes > 0L) colors.accent else colors.secondaryText,
                    )
                }
            },
        )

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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 顶部空间概览卡
            item(key = "storage-overview") {
                StorageOverviewCard(
                    totalBytes = totalBytes,
                    novelBytes = novelBytes,
                    comicBytes = comicBytes,
                    tempBytes = tempBytes,
                    offlineBookCount = cachedBooks.count { it.cachedChapterCount > 0 },
                )
            }

            // 分区 1：下载任务队列
            if (queueTasks.isNotEmpty()) {
                item(key = "queue-section") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "下载队列 (${queueTasks.size})",
                                style = AppType.moduleTitle,
                                color = colors.primaryText,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = if (hasRunning) "全部暂停" else "全部继续",
                                style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                                color = colors.accent,
                                modifier = Modifier
                                    .clip(AppShapes.Medium)
                                    .clickable {
                                        if (hasRunning) {
                                            OfflineDownloadManager.pauseAll()
                                        } else {
                                            OfflineDownloadManager.resumeAll()
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .groupCardSurface(),
                        ) {
                            queueTasks.forEachIndexed { idx, task ->
                                QueueTaskRow(
                                    task = task,
                                    onToggle = {
                                        if (task.status == DownloadTaskStatus.Downloading) {
                                            OfflineDownloadManager.pause(task.bookId)
                                        } else {
                                            OfflineDownloadManager.resume(task.bookId)
                                        }
                                    },
                                    onCancel = { OfflineDownloadManager.cancel(task.bookId) },
                                    onClick = { onOpenBook(task.bookId) },
                                )
                                if (idx < queueTasks.lastIndex) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = colors.divider,
                                        modifier = Modifier.padding(start = 76.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 分区 2：按书管理已缓存空间
            item(key = "cached-books-header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "已缓存书籍 (${filteredBooks.size})",
                            style = AppType.moduleTitle,
                            color = colors.primaryText,
                        )
                        Spacer(Modifier.weight(1f))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OfflineBookFilter.entries.forEach { item ->
                                AppFilterChip(
                                    label = item.label,
                                    selected = filter == item,
                                    onClick = { filter = item },
                                )
                            }
                        }
                    }

                    if (filteredBooks.isEmpty()) {
                        EmptyState(
                            icon = Icons.Outlined.CloudDownload,
                            title = "暂无已缓存书籍",
                            description = "在书籍详情页或阅读器目录中点击「离线缓存」\n缓存后的小说与漫画断网也能顺畅阅读",
                            modifier = Modifier.padding(top = 28.dp, bottom = 16.dp),
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .groupCardSurface(),
                        ) {
                            filteredBooks.forEachIndexed { idx, summary ->
                                CachedBookRow(
                                    summary = summary,
                                    onClick = { onOpenBook(OnlineLibrary.bookIdOf(summary.bookUrl)) },
                                    onContinueCache = {
                                        scope.launch {
                                            val bookId = OnlineLibrary.bookIdOf(summary.bookUrl)
                                            val loaded = runCatching { OnlineLibrary.load(bookId) }.getOrNull()
                                            if (loaded == null) {
                                                Toast.makeText(appContext, "无法打开书籍目录", Toast.LENGTH_SHORT).show()
                                                return@launch
                                            }
                                            val curIdx = runCatching {
                                                prefs.progress(bookId).first()?.chapterIndex
                                            }.getOrNull() ?: 0
                                            sheetTarget = Triple(loaded, curIdx, summary.cachedChapterCount)
                                        }
                                    },
                                    onClear = { pendingClearBook = summary },
                                )
                                if (idx < filteredBooks.lastIndex) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = colors.divider,
                                        modifier = Modifier.padding(start = 74.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "单本清理仅释放离线章节与图片文件，保留书架与阅读进度",
                            style = AppType.caption,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }

    pendingClearBook?.let { summary ->
        AlertDialog(
            shape = AppShapes.Large,
            onDismissRequest = { pendingClearBook = null },
            title = { Text("清理离线缓存") },
            text = {
                Text(
                    "确定清理《${summary.title}》的已缓存内容（${formatOfflineBytes(summary.sizeBytes)}）吗？\n书架记录与阅读进度会保留。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            val bookId = OnlineLibrary.bookIdOf(summary.bookUrl)
                            OfflineDownloadManager.cancel(bookId)
                            LegadoEngine.clearBookCache(summary.bookUrl)
                            OfflineDownloadManager.notifyCacheMutated()
                            reloadOverview()
                            Toast.makeText(appContext, "已清理《${summary.title}》缓存", Toast.LENGTH_SHORT).show()
                        }
                        pendingClearBook = null
                    },
                ) { Text("清理", color = colors.statusError) }
            },
            dismissButton = {
                TextButton(onClick = { pendingClearBook = null }) { Text("取消") }
            },
        )
    }

    sheetTarget?.let { (book, currentIdx, cachedCnt) ->
        OfflineCacheSheet(
            book = book,
            currentChapterIndex = currentIdx,
            cachedCount = cachedCnt,
            onDismiss = { sheetTarget = null },
        )
    }
}

@Composable
private fun StorageOverviewCard(
    totalBytes: Long,
    novelBytes: Long,
    comicBytes: Long,
    tempBytes: Long,
    offlineBookCount: Int,
) {
    val colors = AppTheme.colors
    val denom = totalBytes.coerceAtLeast(1L).toFloat()
    val novelWeight = (novelBytes / denom).coerceIn(0f, 1f)
    val comicWeight = (comicBytes / denom).coerceIn(0f, 1f)
    val tempWeight = (tempBytes / denom).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .groupCardSurface()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "离线缓存总占用",
                    style = AppType.caption,
                    color = colors.secondaryText,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = formatOfflineBytes(totalBytes),
                    style = AppType.heroBookTitle.copy(fontSize = 24.sp),
                    color = colors.primaryText,
                )
            }
            Text(
                text = "$offlineBookCount 本可离线读",
                style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                color = colors.accent,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.accentSoft)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        // 三段式占用比例条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(colors.secondaryBackground),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (novelWeight > 0.005f) {
                Box(
                    Modifier
                        .weight(novelWeight)
                        .fillMaxHeight()
                        .background(colors.accent),
                )
            }
            if (comicWeight > 0.005f) {
                Box(
                    Modifier
                        .weight(comicWeight)
                        .fillMaxHeight()
                        .background(colors.statusWarning),
                )
            }
            if (tempWeight > 0.005f) {
                Box(
                    Modifier
                        .weight(tempWeight)
                        .fillMaxHeight()
                        .background(colors.secondaryText.copy(alpha = 0.45f)),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            StorageLegendDot(color = colors.accent, label = "小说 ${formatOfflineBytes(novelBytes)}")
            StorageLegendDot(color = colors.statusWarning, label = "漫画 ${formatOfflineBytes(comicBytes)}")
            StorageLegendDot(
                color = colors.secondaryText.copy(alpha = 0.5f),
                label = "临时 ${formatOfflineBytes(tempBytes)}",
            )
        }
    }
}

@Composable
private fun StorageLegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(5.dp))
        Text(text = label, style = AppType.badge, color = AppTheme.colors.secondaryText)
    }
}

@Composable
private fun QueueTaskRow(
    task: BookDownloadTask,
    onToggle: () -> Unit,
    onCancel: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val unit = if (task.isComic) "话" else "章"
    val statusText = when (task.status) {
        DownloadTaskStatus.Downloading -> "缓存中"
        DownloadTaskStatus.Paused -> "已暂停"
        DownloadTaskStatus.Failed -> "部分失败"
        DownloadTaskStatus.Completed -> "已完成"
    }
    val statusColor = when (task.status) {
        DownloadTaskStatus.Downloading -> colors.accent
        DownloadTaskStatus.Failed -> colors.statusError
        else -> colors.secondaryText
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCoverAuto(
            title = task.title,
            author = task.author,
            coverUrl = task.coverUrl,
            modifier = Modifier
                .width(44.dp)
                .aspectRatio(3f / 4f),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = task.title,
                    style = AppType.bookTitle,
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(text = statusText, style = AppType.badge, color = statusColor)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(colors.secondaryBackground),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(task.progress)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(
                            if (task.status == DownloadTaskStatus.Downloading) colors.accent
                            else colors.secondaryText,
                        ),
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "${task.completedCount} / ${task.totalCount} $unit",
                    style = AppType.badge,
                    color = colors.secondaryText,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${(task.progress * 100f).toInt()}%",
                    style = AppType.badge,
                    color = colors.secondaryText,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        IconButton(
            onClick = onToggle,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(colors.accentSoft),
        ) {
            Icon(
                imageVector = when (task.status) {
                    DownloadTaskStatus.Downloading -> Icons.Outlined.Pause
                    DownloadTaskStatus.Failed -> Icons.Outlined.Refresh
                    else -> Icons.Outlined.PlayArrow
                },
                contentDescription = if (task.status == DownloadTaskStatus.Downloading) "暂停" else "继续",
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        IconButton(
            onClick = onCancel,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(colors.secondaryBackground),
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "取消下载",
                tint = colors.secondaryText,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun CachedBookRow(
    summary: LegadoEngine.CachedBookSummary,
    onClick: () -> Unit,
    onContinueCache: () -> Unit,
    onClear: () -> Unit,
) {
    val colors = AppTheme.colors
    val unit = if (summary.isComic) "话" else "章"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCoverAuto(
            title = summary.title,
            author = summary.author,
            coverUrl = summary.coverUrl,
            modifier = Modifier
                .width(44.dp)
                .aspectRatio(3f / 4f),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = summary.title,
                    style = AppType.bookTitle,
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (summary.isComic) "漫画" else "小说",
                    style = AppType.badge,
                    color = colors.secondaryText,
                    modifier = Modifier
                        .clip(AppShapes.Small)
                        .background(colors.secondaryBackground)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = "已缓 ${summary.cachedChapterCount} / ${summary.totalChapterCount} $unit · ${formatOfflineBytes(summary.sizeBytes)}",
                style = AppType.caption,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = "续缓",
            style = AppType.caption.copy(fontWeight = FontWeight.Medium),
            color = colors.accent,
            modifier = Modifier
                .clip(CircleShape)
                .background(colors.accentSoft)
                .clickable(onClick = onContinueCache)
                .padding(horizontal = 11.dp, vertical = 6.dp),
        )
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onClear, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "清理本书缓存",
                tint = colors.statusError,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

fun formatOfflineBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.ROOT, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.ROOT, "%.1f MB", mb)
    return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0)
}
