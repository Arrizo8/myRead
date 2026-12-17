package com.huqp.read.reader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.huqp.read.reader.library.OnlineLibrary
import com.huqp.read.reader.prefs.ReaderPreferences
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import io.legado.app.LegadoEngine
import io.legado.app.data.entities.SearchBook
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceSwitchSheet(
    bookId: String,
    chapterIndex: Int?,
    chapterTitle: String?,
    prefs: ReaderPreferences,
    onDismiss: () -> Unit,
    onSwitched: (bookId: String, chapterIndex: Int, sourceName: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = AppTheme.colors
    var context by remember { mutableStateOf<OnlineLibrary.SourceSwitchContext?>(null) }
    var candidates by remember { mutableStateOf(emptyList<SearchBook>()) }
    var attempt by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(true) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var switchError by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    var chapterChoice by remember { mutableStateOf<LegadoEngine.SourceSwitchTarget?>(null) }

    LaunchedEffect(bookId, attempt) {
        searching = true
        candidates = emptyList()
        searchError = null
        try {
            val current = OnlineLibrary.getSourceSwitchContext(bookId, chapterIndex, chapterTitle, prefs)
            context = current
            LegadoEngine.findSourceSwitchCandidates(current.book) { candidate ->
                withContext(Dispatchers.Main.immediate) { candidates = candidates + candidate }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            searchError = e.localizedMessage ?: "搜索书源失败"
        } finally {
            searching = false
        }
    }

    suspend fun switchChapter(
        current: OnlineLibrary.SourceSwitchContext,
        target: LegadoEngine.SourceSwitchTarget,
        index: Int,
    ) {
        working = "正在试读目标章节…"
        val content = withTimeoutOrNull(20_000L) {
            LegadoEngine.verifySourceSwitchChapter(target, index)
        } ?: error("试读超时，请重试或选择其他书源")
        working = "正在切换书源…"
        val newId = OnlineLibrary.switchSource(current, target, index, content, prefs)
        onSwitched(newId, index, target.originName)
    }

    fun trySwitch(message: String, action: suspend (OnlineLibrary.SourceSwitchContext) -> Unit) {
        val current = context ?: return
        if (working != null) return
        working = message
        switchError = null
        scope.launch {
            try {
                action(current)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                switchError = e.localizedMessage ?: "换源失败，请重试或选择其他书源"
            } finally {
                working = null
            }
        }
    }

    val choice = chapterChoice
    val busy = working != null
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        sheetGesturesEnabled = !busy,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !busy),
        shape = AppShapes.Sheet,
        containerColor = colors.cardBackground,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (choice != null) {
                IconButton(
                    enabled = !busy,
                    onClick = {
                        chapterChoice = null
                        switchError = null
                    },
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回书源", tint = colors.primaryText)
                }
            }
            Text(
                text = if (choice == null) "换源" else "选择接着读的章节",
                modifier = Modifier.weight(1f),
                style = AppType.moduleTitle,
                color = colors.primaryText,
            )
            IconButton(enabled = !busy, onClick = onDismiss) {
                Icon(Icons.Outlined.Close, "关闭换源", tint = colors.secondaryText)
            }
        }
        val subtitle = if (choice == null) context?.let { "当前源 · ${it.sourceName}" }
            else context?.chapterTitle?.let { "原章节 · $it" } ?: "无法识别原章节"
        subtitle?.let {
            Text(
                it,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
                style = AppType.body,
                color = colors.secondaryText,
            )
        }
        working?.let {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                color = colors.accent,
                trackColor = colors.secondaryBackground,
            )
            SheetMessage(it)
        }
        switchError?.let { SheetMessage(it, error = true) }

        if (choice == null) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                items(candidates, key = { it.origin }) { candidate ->
                    SwitchOption(
                        title = candidate.originName,
                        subtitle = candidate.latestChapterTitle?.takeIf { it.isNotBlank() }
                            ?.let { "最新 · $it" } ?: "暂无最新章节信息",
                        enabled = !busy,
                    ) {
                        trySwitch("正在读取目录…") { current ->
                            val target = withTimeoutOrNull(20_000L) {
                                LegadoEngine.prepareSourceSwitch(
                                    current.book, candidate, current.chapterIndex, current.chapterTitle,
                                )
                            } ?: error("读取目录超时，请重试或选择其他书源")
                            val index = target.matchedIndex
                            if (index == null) chapterChoice = target
                            else switchChapter(current, target, index)
                        }
                    }
                }
                if (searching) item { SheetMessage("正在查找同一本书…") }
                if (!searching && candidates.isEmpty()) item {
                    SheetMessage(searchError ?: "其他已启用的书源暂未找到这本书", error = searchError != null)
                    TextButton(onClick = { attempt++ }, modifier = Modifier.padding(start = 8.dp)) {
                        Text("重新搜索", color = colors.accent)
                    }
                }
            }
        } else {
            val initialIndex = choice.chapters.indexOfFirst { it.index == choice.suggestedIndex }
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex.coerceAtLeast(0))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp), state = listState) {
                items(choice.chapters, key = { it.index }) { chapter ->
                    SwitchOption(
                        title = chapter.title,
                        subtitle = if (chapter.index == choice.suggestedIndex) "建议章节" else null,
                        enabled = !busy,
                    ) {
                        trySwitch("正在试读目标章节…") { current ->
                            switchChapter(current, choice, chapter.index)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetMessage(message: String, error: Boolean = false) {
    val colors = AppTheme.colors
    Text(
        message,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        style = AppType.body,
        color = if (error) colors.statusError else colors.secondaryText,
    )
}

@Composable
private fun SwitchOption(
    title: String,
    subtitle: String?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title, style = AppType.body, color = colors.primaryText, maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let {
                Text(
                    it, style = AppType.caption, color = colors.secondaryText, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = colors.secondaryText)
    }
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = colors.divider)
}
