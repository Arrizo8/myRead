package com.huqp.read.source

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huqp.read.reader.model.ContentChannel
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.AppSwitch
import com.huqp.read.ui.components.EmptyState
import com.huqp.read.ui.components.EmptyStateAction
import com.huqp.read.ui.components.HeaderBottomSpacing
import com.huqp.read.ui.components.ModuleSpacing
import com.huqp.read.ui.components.PageTopPadding
import com.huqp.read.ui.components.SourceEmptyIllustration
import com.huqp.read.ui.components.groupCardSurface
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import io.legado.app.LegadoEngine
import io.legado.app.constant.BookSourceType
import io.legado.app.data.entities.BookSourceSummary
import io.legado.app.data.entities.ShelfBookRef
import io.legado.app.model.SourceCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import java.text.NumberFormat

/** 导入方式：底部菜单选择后进入对应对话框 */
private enum class ImportMode(val title: String, val hint: String) {
    Url("网络导入", "输入以 http 开头的书源链接，批量导入 legado 书源。"),
    Json("JSON 导入", "粘贴 legado 书源 JSON（需含 bookSourceUrl），或从本地文件选择。"),
}

/** 书源内容分栏：小说源 / 漫画源 / 其他（仅导入音频或文件源时出现） */
private enum class SourceGroup(
    val label: String,
    val title: String,
    val sourceType: Int?,
) {
    Novel("小说源", "小说书源", BookSourceType.default),
    Comic("漫画源", "漫画书源", BookSourceType.image),
    Other("其他", "其他书源", null),
}

private data class GroupCheckSession(
    val targets: Set<String> = emptySet(),
    val startedAt: Long = 0L,
    val running: Boolean = false,
    val stopped: Boolean = false,
    val resultDismissed: Boolean = false,
    val job: Job? = null,
)

/** 按频道管理书源。是否在用只取决于当前书架关联，独立于启用状态和校验结果。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceScreen(
    channel: ContentChannel = ContentChannel.Novel,
    onSelectChannel: (ContentChannel) -> Unit = {},
    onOpenMarket: (ContentChannel) -> Unit = {},
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sources by remember { mutableStateOf(emptyList<BookSourceSummary>()) }
    var booksBySource by remember { mutableStateOf(emptyMap<String, List<ShelfBookRef>>()) }
    var openSourceUrl by remember { mutableStateOf<String?>(null) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<List<BookSourceSummary>?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var selectedUrls by remember { mutableStateOf(emptySet<String>()) }
    var showImportMenu by remember { mutableStateOf(false) }
    var importMode by remember { mutableStateOf<ImportMode?>(null) }
    var importing by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }

    // 书源类型分栏：默认随书架当前频道自动对齐（小说 ↔ 小说源，漫画 ↔ 漫画源）
    var selectedGroup by remember {
        mutableStateOf(if (channel == ContentChannel.Comic) SourceGroup.Comic else SourceGroup.Novel)
    }
    LaunchedEffect(channel) {
        val mapped = if (channel == ContentChannel.Comic) SourceGroup.Comic else SourceGroup.Novel
        if (selectedGroup != SourceGroup.Other && selectedGroup != mapped) {
            selectedGroup = mapped
        }
    }

    var onlyInUse by remember(selectedGroup) { mutableStateOf(false) }
    var filters by remember(selectedGroup) { mutableStateOf(SourceFilters()) }
    var order by remember { mutableStateOf(SourceOrder.Default) }
    var showFilters by remember { mutableStateOf(false) }
    var showSort by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val numberFormat = remember { NumberFormat.getIntegerInstance() }

    val novelSources = remember(sources) {
        sources.filter { it.bookSourceType == BookSourceType.default }
    }
    val comicSources = remember(sources) {
        sources.filter { it.bookSourceType == BookSourceType.image }
    }
    val otherSources = remember(sources) {
        sources.filter {
            it.bookSourceType != BookSourceType.default && it.bookSourceType != BookSourceType.image
        }
    }
    val availableGroups = remember(otherSources.size) {
        buildList {
            add(SourceGroup.Novel)
            add(SourceGroup.Comic)
            if (otherSources.isNotEmpty()) add(SourceGroup.Other)
        }
    }
    if (selectedGroup !in availableGroups) selectedGroup = SourceGroup.Novel

    val groupSources = when (selectedGroup) {
        SourceGroup.Novel -> novelSources
        SourceGroup.Comic -> comicSources
        SourceGroup.Other -> otherSources
    }
    val marketChannel = if (selectedGroup == SourceGroup.Comic) ContentChannel.Comic else ContentChannel.Novel

    fun applyFilters(next: SourceFilters, inUse: Boolean = onlyInUse) {
        filters = next
        onlyInUse = inUse
        listState.requestScrollToItem(0)
    }

    fun exitSelection() {
        selecting = false
        selectedUrls = emptySet()
    }

    fun selectGroup(group: SourceGroup) {
        if (group == selectedGroup) return
        selectedGroup = group
        exitSelection()
        listState.requestScrollToItem(0)
        when (group) {
            SourceGroup.Novel -> onSelectChannel(ContentChannel.Novel)
            SourceGroup.Comic -> onSelectChannel(ContentChannel.Comic)
            SourceGroup.Other -> Unit
        }
    }

    // ===== 书源可用性校验（搜索 → 详情 → 目录 → 正文，四步全过才算可用，按分类独立会话） =====
    val checkStates by LegadoEngine.sourceCheckStates.collectAsState()
    var showCheckDialog by remember { mutableStateOf(false) }
    var checkSessions by remember { mutableStateOf<Map<SourceGroup, GroupCheckSession>>(emptyMap()) }
    val currentSession = checkSessions[selectedGroup] ?: GroupCheckSession()
    val checkRunning = currentSession.running
    val checkTotal = currentSession.targets.size
    val checkedCount = currentSession.targets.count { url ->
        checkStates[url]?.let { !it.running && it.checkedAt >= currentSession.startedAt } == true
    }
    val okCount = currentSession.targets.count { url ->
        checkStates[url]?.let { it.ok == true && it.checkedAt >= currentSession.startedAt } == true
    }
    val groupUrlSet = remember(groupSources) { groupSources.map { it.bookSourceUrl }.toSet() }
    val batchResult = "可用 ${numberFormat.format(okCount)} · 失效 ${numberFormat.format(checkedCount - okCount)}"
    val batchProgress = "${numberFormat.format(checkedCount)} / ${numberFormat.format(checkTotal)}"
    val checkStatusText = when {
        checkTotal == 0 -> null
        currentSession.running -> "校验中 $batchProgress"
        currentSession.stopped -> "校验已停止 $batchProgress · $batchResult"
        checkedCount < checkTotal -> "校验中断 $batchProgress · $batchResult"
        else -> "校验完成 · $batchResult"
    }

    LaunchedEffect(loadAttempt) {
        loading = true
        loadFailed = false
        val shelf = LegadoEngine.observeShelfBookRefs()
            .map { books -> books.groupBy { it.sourceUrl } }
            .flowOn(Dispatchers.Default)
        combine(LegadoEngine.observeSourceSummaries(), shelf) { summaries, refs -> summaries to refs }
            .catch {
                loadFailed = true
                loading = false
            }
            .collect { (summaries, refs) ->
                sources = summaries
                booksBySource = refs
                loading = false
            }
    }

    BackHandler(enabled = selecting) { exitSelection() }

    fun setEnabled(urls: List<String>, enabled: Boolean) {
        if (urls.isEmpty()) return
        scope.launch {
            try {
                LegadoEngine.setSourcesEnabled(urls, enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "更新书源状态失败：${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 校验指定书源列表（当前分栏的启用源或批量勾选源，按分类独立运行） */
    fun startCheck(group: SourceGroup, targets: List<String>, keyword: String, sourceType: Int?) {
        if (checkSessions[group]?.running == true) {
            Toast.makeText(context, "${group.title}正在校验中", Toast.LENGTH_SHORT).show()
            return
        }
        if (targets.isEmpty()) {
            Toast.makeText(context, "当前分类没有可校验的已启用书源", Toast.LENGTH_SHORT).show()
            return
        }
        LegadoEngine.setSourceCheckKeywordFor(sourceType, keyword)
        showCheckDialog = false
        checkSessions[group]?.job?.cancel()
        val startedAt = System.currentTimeMillis()
        val job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    LegadoEngine.checkSources(
                        sourceUrls = targets,
                        keyword = keyword,
                        sourceType = sourceType,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Toast.makeText(context, "校验中断：${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            } finally {
                val cur = checkSessions[group]
                if (cur != null && cur.startedAt == startedAt) {
                    checkSessions = checkSessions + (group to cur.copy(running = false, job = null))
                }
            }
        }
        checkSessions = checkSessions + (
            group to GroupCheckSession(
                targets = targets.toSet(),
                startedAt = startedAt,
                running = true,
                stopped = false,
                resultDismissed = false,
                job = job,
            )
        )
    }

    /** 停止指定分类的校验 */
    fun stopCheck(group: SourceGroup) {
        val cur = checkSessions[group] ?: return
        val stopped = if (cur.running) true else cur.stopped
        checkSessions = checkSessions + (group to cur.copy(running = false, stopped = stopped, job = null))
        cur.job?.cancel()
    }

    /** 对话框路径的导入：失败留在弹窗内提示，成功关弹窗 + Toast + 刷新 */
    fun startImport(raw: String) {
        if (importing) return
        val text = raw.trim()
        if (text.isEmpty()) return
        scope.launch {
            importing = true
            importError = null
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    if (text.startsWith("http")) {
                        LegadoEngine.importSourcesFromUrl(text)
                    } else {
                        LegadoEngine.importSources(text)
                    }
                }
            }
            importing = false
            result.fold(
                onSuccess = { count ->
                    if (count > 0) {
                        importMode = null
                        Toast.makeText(context, "成功导入 $count 个书源", Toast.LENGTH_SHORT).show()
                    } else {
                        importError = "未解析到有效书源，请检查 JSON 格式（需含 bookSourceUrl）"
                    }
                },
                onFailure = { importError = "导入失败：${it.localizedMessage}" },
            )
        }
    }

    /** 剪贴板路径的导入：直接识别导入，结果用 Toast 反馈 */
    fun importFromClipboard() {
        if (importing) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            Toast.makeText(context, "剪贴板中没有可识别的书源内容", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            importing = true
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    if (text.startsWith("http")) {
                        LegadoEngine.importSourcesFromUrl(text)
                    } else {
                        LegadoEngine.importSources(text)
                    }
                }
            }
            importing = false
            result.fold(
                onSuccess = { count ->
                    if (count > 0) {
                        Toast.makeText(context, "成功导入 $count 个书源", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "未从剪贴板内容解析到有效书源", Toast.LENGTH_SHORT).show()
                    }
                },
                onFailure = {
                    Toast.makeText(context, "导入失败：${it.localizedMessage}", Toast.LENGTH_SHORT).show()
                },
            )
        }
    }

    val inUseSources = remember(groupSources, booksBySource) { groupSources.inUse(booksBySource) }
    val scopeSources = if (onlyInUse) inUseSources else groupSources
    val filterStates = if (filters.check != null) checkStates else emptyMap()
    val displayedSources = remember(scopeSources, filters, order, booksBySource, filterStates) {
        scopeSources.forDisplay(filters, order, booksBySource, filterStates)
    }
    val displayedBookCount = remember(onlyInUse, displayedSources, booksBySource) {
        if (onlyInUse) displayedSources.sumOf { booksBySource[it.bookSourceUrl].orEmpty().size } else 0
    }

    Box(Modifier.fillMaxSize().background(colors.background).statusBarsPadding()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = PageTopPadding)) {
            if (!loading && !loadFailed && sources.isNotEmpty()) {
                if (selecting) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("已选 ${selectedUrls.size}", style = AppType.moduleTitle, color = colors.primaryText,
                            modifier = Modifier.weight(1f))
                        TextButton(onClick = ::exitSelection) { Text("取消", color = colors.accent) }
                    }
                } else {
                    SourceHeader(
                        groups = availableGroups,
                        selected = selectedGroup,
                        onSelect = ::selectGroup,
                        onOpenMarket = { onOpenMarket(marketChannel) },
                        onCheck = { showCheckDialog = true },
                        onImport = { showImportMenu = true },
                        onBatchSelect = { selecting = true },
                    )
                }
                if (groupSources.isNotEmpty()) {
                    SourceListToolbar(
                        total = groupSources.size,
                        inUse = inUseSources.size,
                        onlyInUse = onlyInUse,
                        filters = filters,
                        visibleCount = displayedSources.size,
                        order = order,
                        onScope = { applyFilters(SourceFilters(), it) },
                        onFilter = { showFilters = true },
                        onSort = { showSort = true },
                        onRemoveFilter = { applyFilters(it) },
                    )
                    if (checkStatusText != null && !currentSession.resultDismissed && !selecting) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(checkStatusText, style = AppType.caption, color = colors.secondaryText,
                                modifier = Modifier.weight(1f))
                            if (checkRunning) {
                                TextButton(onClick = { stopCheck(selectedGroup) }) { Text("停止", color = colors.statusError) }
                            } else {
                                TextButton(onClick = { showFilters = true }) { Text("筛选", color = colors.accent) }
                                IconButton(onClick = {
                                    checkSessions = checkSessions + (selectedGroup to currentSession.copy(resultDismissed = true))
                                }) {
                                    Icon(Icons.Outlined.Close, "收起校验结果", Modifier.size(17.dp), tint = colors.secondaryText)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = if (selecting) 132.dp else ModuleSpacing),
            ) {
                when {
                    loading -> Unit
                    loadFailed -> {
                        item { Spacer(Modifier.height(HeaderBottomSpacing)) }
                        item { ErrorCard(onRetry = { loadAttempt++ }) }
                    }
                    sources.isEmpty() -> {
                        item {
                            EmptyState(
                                icon = Icons.AutoMirrored.Outlined.MenuBook,
                                illustration = { SourceEmptyIllustration() },
                                title = "还没有书源",
                                description = "从书源广场一键导入合集\n或手动粘贴规则链接",
                                modifier = Modifier.padding(top = 72.dp),
                                actions = listOf(
                                    EmptyStateAction("探索书源广场", { onOpenMarket(marketChannel) }, isPrimary = true),
                                    EmptyStateAction("手动导入", { showImportMenu = true }),
                                ),
                            )
                        }
                        item {
                            Spacer(Modifier.height(32.dp))
                            QuickMarketEntryCard(onClick = { onOpenMarket(marketChannel) })
                        }
                    }
                    groupSources.isEmpty() -> {
                        item {
                            EmptyState(
                                icon = Icons.AutoMirrored.Outlined.MenuBook,
                                title = "还没有${selectedGroup.title}",
                                description = if (selectedGroup == SourceGroup.Comic) {
                                    "去书源广场一键导入漫画合集\n或手动粘贴漫画源链接"
                                } else {
                                    "去书源广场一键导入小说合集\n或手动粘贴书源链接"
                                },
                                modifier = Modifier.padding(top = 56.dp),
                                actions = listOf(
                                    EmptyStateAction("去书源广场导入", { onOpenMarket(marketChannel) }, isPrimary = true),
                                    EmptyStateAction("手动导入", { showImportMenu = true }),
                                ),
                            )
                        }
                    }
                    displayedSources.isEmpty() -> item {
                        val noUsage = onlyInUse && inUseSources.isEmpty()
                        EmptyState(
                            icon = Icons.Outlined.Search,
                            title = if (noUsage) "暂无在用书源" else "没有匹配的书源",
                            description = if (noUsage) "书架上还没有使用这类书源的书" else "试试其他筛选条件",
                            modifier = Modifier.padding(top = 48.dp),
                            actions = listOf(
                                EmptyStateAction(if (noUsage) "查看全部书源" else "重置筛选", {
                                    applyFilters(SourceFilters(), inUse = onlyInUse && !noUsage)
                                }),
                            ),
                        )
                    }
                    else -> {
                        itemsIndexed(displayedSources, key = { _, source -> source.bookSourceUrl }) { index, source ->
                            val url = source.bookSourceUrl
                            val select = {
                                selectedUrls = if (url in selectedUrls) selectedUrls - url else selectedUrls + url
                            }
                            val isLast = index == displayedSources.lastIndex
                            val square = CornerSize(0.dp)
                            val top = if (index == 0) AppShapes.Large.topStart else square
                            val bottom = if (isLast) AppShapes.Large.bottomStart else square
                            val shape = RoundedCornerShape(
                                topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom,
                            )
                            Column(Modifier.fillMaxWidth().clip(shape).background(colors.groupBackground)) {
                                SourceRow(
                                    source = source,
                                    showTypeBadge = selectedGroup == SourceGroup.Other,
                                    selecting = selecting,
                                    selected = url in selectedUrls,
                                    checkState = checkStates[url],
                                    onToggle = { setEnabled(listOf(url), it) },
                                    bookCount = booksBySource[url].orEmpty().size,
                                    onSelect = select,
                                    onShowBooks = { openSourceUrl = url },
                                    onLongPress = {
                                        if (selecting) select() else {
                                            selecting = true
                                            selectedUrls = setOf(url)
                                        }
                                    },
                                )
                                if (!isLast) HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = colors.divider,
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                )
                            }
                        }
                        if (onlyInUse) item {
                            Box(Modifier.fillMaxWidth().padding(vertical = 15.dp), contentAlignment = Alignment.Center) {
                                Text("${displayedSources.size} 个书源，共关联 $displayedBookCount 本书",
                                    style = AppType.shelfBookAuthor, color = colors.secondaryText)
                            }
                        }
                    }
                }
            }
        }

        if (selecting) {
            SelectionBar(
                count = selectedUrls.size,
                allSelected = displayedSources.isNotEmpty() && displayedSources.all { it.bookSourceUrl in selectedUrls },
                onSelectAll = {
                    val visibleUrls = displayedSources.map { it.bookSourceUrl }.toSet()
                    selectedUrls = if (visibleUrls.isNotEmpty() && visibleUrls.all { it in selectedUrls }) {
                        selectedUrls - visibleUrls
                    } else {
                        selectedUrls + visibleUrls
                    }
                },
                onCheckSelected = {
                    val group = selectedGroup
                    val targets = selectedUrls.toList()
                    exitSelection()
                    startCheck(
                        group = group,
                        targets = targets,
                        keyword = LegadoEngine.sourceCheckKeywordFor(group.sourceType)
                            .ifBlank { SourceCheck.DEFAULT_KEYWORD },
                        sourceType = group.sourceType,
                    )
                },
                onEnable = { setEnabled(selectedUrls.toList(), true) },
                onDisable = { setEnabled(selectedUrls.toList(), false) },
                onDelete = {
                    val targets = sources.filter { it.bookSourceUrl in selectedUrls }
                    if (targets.isNotEmpty()) pendingDelete = targets
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (showFilters) {
        SourceFilterSheet(
            sources = scopeSources,
            states = checkStates,
            onlyInUse = onlyInUse,
            current = filters,
            onDismiss = { showFilters = false },
            onApply = {
                applyFilters(it)
                showFilters = false
            },
        )
    }
    if (showSort) {
        SourceSortSheet(order, onDismiss = { showSort = false }) {
            order = it
            showSort = false
            listState.requestScrollToItem(0)
        }
    }
    openSourceUrl?.let { url ->
        val source = sources.firstOrNull { it.bookSourceUrl == url }
        if (source != null) {
            SourceBooksSheet(
                sourceName = source.bookSourceName,
                books = booksBySource[url].orEmpty(),
                onDismiss = { openSourceUrl = null },
            )
        }
    }

    if (showImportMenu) {
        ImportMenuSheet(
            onDismiss = { showImportMenu = false },
            onUrl = {
                showImportMenu = false
                importMode = ImportMode.Url
            },
            onJson = {
                showImportMenu = false
                importMode = ImportMode.Json
            },
            onClipboard = {
                showImportMenu = false
                importFromClipboard()
            },
        )
    }

    importMode?.let { mode ->
        ImportDialog(
            mode = mode,
            importing = importing,
            error = importError,
            onDismiss = {
                if (!importing) {
                    importMode = null
                    importError = null
                }
            },
            onImport = { text -> startImport(text) },
        )
    }

    if (showCheckDialog) {
        val group = selectedGroup
        CheckSourceDialog(
            title = "校验${group.title}",
            initialKeyword = LegadoEngine.sourceCheckKeywordFor(group.sourceType),
            running = checkRunning,
            statusText = checkStatusText,
            hasRecords = groupUrlSet.any { checkStates[it]?.ok != null },
            onDismiss = { showCheckDialog = false },
            onStart = { keyword ->
                val targets = groupSources.filter { it.enabled }.map { it.bookSourceUrl }
                startCheck(group, targets, keyword, group.sourceType)
            },
            onStop = { stopCheck(group) },
            onClear = {
                LegadoEngine.clearSourceChecks(groupUrlSet)
                checkSessions = checkSessions - group
                if (filters.check != null) applyFilters(filters.copy(check = null))
                showCheckDialog = false
                Toast.makeText(context, "已清除${group.title}校验记录", Toast.LENGTH_SHORT).show()
            },
        )
    }

    pendingDelete?.let { targets ->
        AlertDialog(
            shape = AppShapes.Large,
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除书源") },
            text = {
                Text(
                    if (targets.size == 1) {
                        "确定删除书源「${targets[0].bookSourceName}」吗？"
                    } else {
                        "确定删除所选的 ${targets.size} 个书源吗？删除后可从书源广场重新导入。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val urls = targets.map { it.bookSourceUrl }.toTypedArray()
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { LegadoEngine.deleteSources(*urls) }
                            Toast.makeText(context, "已删除 ${targets.size} 个书源", Toast.LENGTH_SHORT).show()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Toast.makeText(context, "删除失败：${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                        }
                    }
                    exitSelection()
                    pendingDelete = null
                }) { Text("删除", color = AppTheme.colors.statusError) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
}

/** 书源空态底部的快捷合集推荐卡：减少跳转步骤并平衡首屏留白 */
@Composable
private fun QuickMarketEntryCard(onClick: () -> Unit) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .groupCardSurface()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "快速开始 · 热门书源合集",
                style = AppType.bodyEmphasis,
                color = colors.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "内置精选稳定规则，点击一键预览",
                style = AppType.caption,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.secondaryText,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SourceHeader(
    groups: List<SourceGroup>,
    selected: SourceGroup,
    onSelect: (SourceGroup) -> Unit,
    onOpenMarket: () -> Unit,
    onCheck: () -> Unit,
    onImport: () -> Unit,
    onBatchSelect: () -> Unit,
) {
    val colors = AppTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (groups.size > 2) 12.dp else 18.dp),
        ) {
            groups.forEach { group ->
                val active = group == selected
                Box(
                    Modifier.heightIn(min = 44.dp).selectable(active, role = Role.Tab) { onSelect(group) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = group.label,
                        style = if (active) AppType.largeTitle.copy(fontSize = 23.sp, fontWeight = FontWeight.Bold)
                            else AppType.tab.copy(fontSize = 16.sp),
                        color = if (active) colors.primaryText else colors.secondaryText,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.heightIn(min = 44.dp)
                .clip(AppShapes.Medium)
                .clickable(role = Role.Button, onClick = onOpenMarket)
                .padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Explore, "书源广场", Modifier.size(20.dp), tint = colors.accent)
            if (groups.size <= 2) {
                Spacer(Modifier.width(5.dp))
                Text("书源广场", style = AppType.body.copy(fontSize = 14.sp), color = colors.accent)
            }
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Outlined.MoreHoriz, "更多操作", Modifier.size(23.dp), tint = colors.primaryText)
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text("校验书源", style = AppType.body, color = colors.primaryText) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.FactCheck,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onCheck()
                    },
                )
                DropdownMenuItem(
                    text = { Text("导入书源", style = AppType.body, color = colors.primaryText) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onImport()
                    },
                )
                DropdownMenuItem(
                    text = { Text("批量管理", style = AppType.body, color = colors.primaryText) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Checklist,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onBatchSelect()
                    },
                )
            }
        }
    }
}

/** 加载失败卡 */
@Composable
private fun ErrorCard(onRetry: () -> Unit) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .groupCardSurface()
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = colors.statusWarning,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "书源加载失败",
                style = AppType.moduleTitle,
                color = colors.primaryText,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "读取书源数据时出现问题，可重试",
                style = AppType.caption,
                color = colors.secondaryText,
            )
        }
        TextButton(onClick = onRetry) { Text("重试", color = colors.accent) }
    }
}


/** 书源类型标签：文本源不标，其余给出可读名 */
private fun sourceTypeLabel(type: Int): String? = when (type) {
    BookSourceType.image -> "漫画"
    BookSourceType.audio -> "音频"
    BookSourceType.file -> "文件"
    else -> null
}

/** 提取干净域名用于列表展示（视觉降噪，避免长 URL 挤占徽标空间） */
private fun extractHost(url: String): String {
    val host = runCatching { Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotBlank() }
    return host ?: url
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SourceRow(
    source: BookSourceSummary,
    bookCount: Int,
    onShowBooks: () -> Unit,
    showTypeBadge: Boolean,
    selecting: Boolean,
    selected: Boolean,
    checkState: SourceCheck.State?,
    onToggle: (Boolean) -> Unit,
    onSelect: () -> Unit,
    onLongPress: () -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .combinedClickable(
                onClickLabel = if (selecting) "选择书源" else "查看在架书籍",
                onClick = if (selecting) onSelect else onShowBooks,
                onLongClick = onLongPress,
            )
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = source.bookSourceName.ifBlank { "未命名书源" },
                    style = AppType.bodyEmphasis,
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (showTypeBadge) {
                    sourceTypeLabel(source.bookSourceType)?.let { label ->
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(AppShapes.Small)
                                .background(colors.accent.copy(alpha = 0.12f))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text(label, style = AppType.badge, color = colors.accent)
                        }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = remember(source.bookSourceUrl) { extractHost(source.bookSourceUrl) },
                    style = AppType.shelfBookAuthor,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(" · ", style = AppType.shelfBookAuthor, color = colors.secondaryText)
                if (checkState != null) {
                    CheckBadge(checkState)
                } else {
                    Text("待校验", style = AppType.shelfBookAuthor, color = colors.secondaryText)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        val tint = if (bookCount > 0) colors.accent else colors.secondaryText
        Row(
            modifier = Modifier.widthIn(min = 62.dp).heightIn(min = 30.dp)
                .background(if (bookCount > 0) colors.accentSoft else Color.Transparent, AppShapes.Medium)
                .padding(horizontal = 7.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(16.dp), tint = tint)
            Spacer(Modifier.width(4.dp))
            Text("$bookCount 本", style = AppType.caption.copy(fontWeight = FontWeight.SemiBold), color = tint)
        }
        Spacer(Modifier.width(10.dp))
        if (selecting) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onSelect() },
                colors = CheckboxDefaults.colors(
                    checkedColor = colors.accent,
                    uncheckedColor = colors.secondaryText,
                ),
            )
        } else {
            AppSwitch(
                checked = source.enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.scale(0.84f).semantics {
                    contentDescription = "${source.bookSourceName}，${if (source.enabled) "已启用" else "已禁用"}"
                },
            )
        }
    }
}

/** 批量操作栏：全选 / 校验所选 / 禁用 / 启用 / 删除，吸底悬浮 */
@Composable
private fun SelectionBar(
    count: Int,
    allSelected: Boolean,
    onSelectAll: () -> Unit,
    onCheckSelected: () -> Unit,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val dimmed = colors.secondaryText.copy(alpha = 0.4f)
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.cardBackground,
        shadowElevation = 12.dp,
    ) {
        Column {
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onSelectAll) {
                    Text(
                        text = if (allSelected) "取消全选" else "全选",
                        style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                        color = colors.primaryText,
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onCheckSelected,
                    enabled = count > 0,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.accent, disabledContentColor = dimmed),
                ) { Text("校验", style = AppType.caption.copy(fontWeight = FontWeight.Medium)) }
                TextButton(
                    onClick = onDisable,
                    enabled = count > 0,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.primaryText, disabledContentColor = dimmed),
                ) { Text("禁用", style = AppType.caption.copy(fontWeight = FontWeight.Medium)) }
                TextButton(
                    onClick = onEnable,
                    enabled = count > 0,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.primaryText, disabledContentColor = dimmed),
                ) { Text("启用", style = AppType.caption.copy(fontWeight = FontWeight.Medium)) }
                TextButton(
                    onClick = onDelete,
                    enabled = count > 0,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.statusError, disabledContentColor = dimmed),
                ) { Text("删除", style = AppType.caption.copy(fontWeight = FontWeight.Medium)) }
            }
        }
    }
}

/** 5. 底部导入面板：网络 / JSON / 剪贴板三种入口 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportMenuSheet(
    onDismiss: () -> Unit,
    onUrl: () -> Unit,
    onJson: () -> Unit,
    onClipboard: () -> Unit,
) {
    val colors = AppTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = AppShapes.Sheet,
        containerColor = colors.cardBackground,
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            Text(
                text = "导入书源",
                style = AppType.moduleTitle,
                color = colors.primaryText,
                modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
            )
            ImportMenuItem(
                icon = Icons.Outlined.Link,
                title = "网络导入",
                subtitle = "通过书源链接批量导入",
                onClick = onUrl,
            )
            ImportMenuItem(
                icon = Icons.Outlined.Code,
                title = "JSON 导入",
                subtitle = "粘贴 JSON 内容或选择本地文件",
                onClick = onJson,
            )
            ImportMenuItem(
                icon = Icons.Outlined.ContentPaste,
                title = "剪贴板导入",
                subtitle = "读取并识别剪贴板中的书源内容",
                onClick = onClipboard,
            )
        }
    }
}

@Composable
private fun ImportMenuItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(AppShapes.Medium)
                .background(colors.accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppType.bodyEmphasis,
                color = colors.primaryText,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = AppType.caption,
                color = colors.secondaryText,
            )
        }
    }
}

/** 6. 导入对话框：按 [mode] 显示 URL 或 JSON 输入；JSON 支持本地文件选择；失败留在弹窗内提示 */
@Composable
private fun ImportDialog(
    mode: ImportMode,
    importing: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onImport: (String) -> Unit,
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val content = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (content != null) {
                text = content.trim()
            } else {
                Toast.makeText(context, "读取文件失败", Toast.LENGTH_SHORT).show()
            }
        }
    }
    AlertDialog(
        shape = AppShapes.Large,
        onDismissRequest = onDismiss,
        title = { Text(mode.title) },
        text = {
            Column {
                Text(
                    text = mode.hint,
                    style = AppType.caption,
                    color = colors.secondaryText,
                )
                Spacer(Modifier.height(12.dp))
                TextField(
                    value = text,
                    onValueChange = { text = it },
                    enabled = !importing,
                    minLines = if (mode == ImportMode.Json) 4 else 1,
                    maxLines = if (mode == ImportMode.Json) 8 else 2,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            if (mode == ImportMode.Json) {
                                "[{ \"bookSourceUrl\": ... }]"
                            } else {
                                "https://..."
                            },
                        )
                    },
                )
                if (mode == ImportMode.Json) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        enabled = !importing,
                        onClick = { filePicker.launch("*/*") },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) { Text("从本地文件选择…", color = colors.accent) }
                }
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = error,
                        style = AppType.caption,
                        color = colors.statusError,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !importing && text.isNotBlank(),
                onClick = { onImport(text) },
            ) { Text(if (importing) "导入中…" else "导入") }
        },
        dismissButton = {
            TextButton(enabled = !importing, onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 7. 校验结论徽标：可用 xx s / 超时 / 失效 / 校验中·阶段；点按看失败阶段与原因 */
@Composable
private fun CheckBadge(state: SourceCheck.State) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    val (text, color) = when {
        state.running -> "校验中·${state.stage?.label ?: "…"}" to colors.secondaryText
        state.ok == true -> formatElapsed(state.elapsedMs) to colors.statusOk
        state.timeout -> "超时" to colors.statusWarning
        state.ok == false -> "失效" to colors.statusError
        else -> "待校验" to colors.secondaryText
    }
    Box(
        modifier = Modifier
            .clip(AppShapes.Small)
            .clickable(enabled = !state.running && state.ok != null) {
                val detail = buildString {
                    if (state.ok == false) {
                        state.stage?.let { append("失败阶段：${it.label}") }
                    } else if (state.ok == true) {
                        state.detail.takeIf { it.isNotBlank() }?.let { append(it) }
                    }
                    if (state.message.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(state.message)
                    }
                    if (state.elapsedMs > 0) {
                        if (isNotEmpty()) append(" · ")
                        append(formatElapsed(state.elapsedMs))
                    }
                }
                Toast.makeText(context, detail.ifBlank { text }, Toast.LENGTH_SHORT).show()
            }
            .padding(vertical = 1.dp),
    ) {
        Text(
            text = text,
            style = AppType.shelfBookAuthor,
            color = color,
            maxLines = 1,
        )
    }
}

/** 短响应显示毫秒，长耗时保留到秒。 */
private fun formatElapsed(ms: Long): String = when {
    ms < 1_000 -> "$ms ms"
    ms < 10_000 -> "%.1f s".format(ms / 1000.0)
    else -> "${ms / 1000} s"
}

/**
 * 8. 校验对话框：关键词 + 说明 + 开始/停止
 */
@Composable
private fun CheckSourceDialog(
    title: String,
    initialKeyword: String,
    running: Boolean,
    statusText: String?,
    hasRecords: Boolean,
    onDismiss: () -> Unit,
    onStart: (String) -> Unit,
    onStop: () -> Unit,
    onClear: () -> Unit,
) {
    val colors = AppTheme.colors
    var keyword by remember(initialKeyword) {
        mutableStateOf(initialKeyword.ifBlank { SourceCheck.DEFAULT_KEYWORD })
    }
    AlertDialog(
        shape = AppShapes.Large,
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    text = "逐个验证当前分类下全部已启用书源：搜索 → 详情 → 目录 → 正文，" +
                        "四步全通过才算可用。单源最多等 ${SourceCheck.DEFAULT_TIMEOUT_MS / 1000} 秒，" +
                        "失败会标出坏在哪一步。",
                    style = AppType.caption,
                    color = colors.secondaryText,
                )
                Spacer(Modifier.height(12.dp))
                TextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    enabled = !running,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(SourceCheck.DEFAULT_KEYWORD) },
                )
                Text(
                    text = "校验关键词用于搜索阶段（换书源换关键词命中率都不一样）",
                    style = AppType.badge,
                    color = colors.secondaryText,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (running) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = statusText ?: "校验中…",
                        style = AppType.caption,
                        color = colors.accent,
                    )
                }
            }
        },
        confirmButton = {
            if (running) {
                TextButton(onClick = onStop) { Text("停止", color = colors.statusError) }
            } else {
                TextButton(
                    enabled = keyword.isNotBlank(),
                    onClick = { onStart(keyword.trim()) },
                ) { Text("开始校验", color = colors.accent) }
            }
        },
        dismissButton = {
            Row {
                if (hasRecords && !running) {
                    TextButton(onClick = onClear) {
                        Text("清除记录", color = colors.secondaryText)
                    }
                }
                TextButton(onClick = onDismiss) { Text("关闭", color = colors.primaryText) }
            }
        },
    )
}
