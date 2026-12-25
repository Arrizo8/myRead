package com.huqp.read.offline

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.huqp.read.reader.model.ReaderBook
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import kotlinx.coroutines.launch

/**
 * 离线缓存分档底部面板：
 * - 小说：后 50 章 / 后 200 章 / 后面全部未读 / 缓存整本
 * - 漫画：后 5 话 / 后 10 话 / 后 20 话 / 缓存整本
 * - 若本书正处于下载/暂停中，顶部展示快捷控制卡片（暂停/继续/取消 + 查看队列）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineCacheSheet(
    book: ReaderBook,
    currentChapterIndex: Int,
    cachedCount: Int,
    onDismiss: () -> Unit,
    onOpenOfflineManager: (() -> Unit)? = null,
    onAutoAddedToShelf: (() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val tasks by OfflineDownloadManager.tasks.collectAsState()
    val activeTask = tasks[book.id]
    val unit = if (book.isComic) "话" else "章"
    val presets = OfflineDownloadPreset.presetsFor(book.isComic)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = AppShapes.Sheet,
        containerColor = colors.cardBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "离线缓存 · 《${book.title}》",
                        style = AppType.moduleTitle,
                        color = colors.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "已缓存 $cachedCount / ${book.chapterCount} $unit（已缓存${unit}自动跳过）",
                        style = AppType.caption,
                        color = colors.secondaryText,
                    )
                }
                if (onOpenOfflineManager != null) {
                    Text(
                        text = "管理队列",
                        style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                        color = colors.accent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.accentSoft)
                            .clickable {
                                onDismiss()
                                onOpenOfflineManager()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            if (activeTask != null && (activeTask.isActiveOrPaused || activeTask.status == DownloadTaskStatus.Failed)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Medium)
                        .background(colors.accentSoft)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val statusTitle = when (activeTask.status) {
                            DownloadTaskStatus.Downloading -> "正在缓存中 · ${activeTask.completedCount}/${activeTask.totalCount} $unit"
                            DownloadTaskStatus.Paused -> "缓存已暂停 · ${activeTask.completedCount}/${activeTask.totalCount} $unit"
                            DownloadTaskStatus.Failed -> activeTask.errorMessage ?: "部分章节缓存失败"
                            DownloadTaskStatus.Completed -> "本次缓存已完成"
                        }
                        Text(
                            text = statusTitle,
                            style = AppType.caption.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.accent,
                        )
                        Text(
                            text = "已落盘章节断网可直接阅读",
                            style = AppType.badge,
                            color = colors.secondaryText,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (activeTask.status == DownloadTaskStatus.Downloading) "暂停" else "继续",
                        style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                        color = colors.onAccent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.accent)
                            .clickable {
                                if (activeTask.status == DownloadTaskStatus.Downloading) {
                                    OfflineDownloadManager.pause(book.id)
                                } else {
                                    OfflineDownloadManager.resume(book.id)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "取消",
                        style = AppType.caption,
                        color = colors.statusError,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.cardBackground)
                            .clickable { OfflineDownloadManager.cancel(book.id) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            presets.forEach { preset ->
                val range = OfflineDownloadPreset.resolveRange(
                    preset = preset,
                    currentChapterIndex = currentChapterIndex,
                    totalChapters = book.chapterCount,
                )
                val targetCount = if (range.isEmpty()) 0 else (range.last - range.first + 1)
                val sub = if (targetCount > 0) {
                    "目标第 ${range.first + 1}–${range.last + 1} $unit（共 $targetCount $unit）· ${preset.description}"
                } else {
                    preset.description
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Medium)
                        .background(colors.background)
                        .border(0.5.dp, colors.cardBorder, AppShapes.Medium)
                        .clickable(enabled = targetCount > 0) {
                            scope.launch {
                                val autoAdded = OfflineDownloadManager.enqueue(
                                    context = appContext,
                                    book = book,
                                    preset = preset,
                                    currentChapterIndex = currentChapterIndex,
                                )
                                if (autoAdded) {
                                    onAutoAddedToShelf?.invoke()
                                    Toast.makeText(
                                        appContext,
                                        "已自动加入${if (book.isComic) "漫画架" else "书架"}并开始缓存",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                } else {
                                    Toast.makeText(
                                        appContext,
                                        "已加入离线缓存队列（${preset.label}）",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                onDismiss()
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = preset.label,
                            style = AppType.bodyEmphasis,
                            color = colors.primaryText,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = sub,
                            style = AppType.caption,
                            color = colors.secondaryText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "开始",
                        style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                        color = colors.accent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.accentSoft)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}
