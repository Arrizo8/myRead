package com.huqp.read.source

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storefront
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.huqp.read.reader.model.ContentChannel
import com.huqp.read.ui.components.AppFilterChip
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.AppSwitch
import com.huqp.read.ui.components.EmptyState
import com.huqp.read.ui.components.EmptyStateAction
import com.huqp.read.ui.components.HeaderBottomSpacing
import com.huqp.read.ui.components.ModuleSpacing
import com.huqp.read.ui.components.PagePadding
import com.huqp.read.ui.components.PageTopPadding
import com.huqp.read.ui.components.SourceEmptyIllustration
import com.huqp.read.ui.components.groupCardSurface
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import io.legado.app.LegadoEngine
import io.legado.app.constant.BookSourceType
import io.legado.app.data.entities.BookSourceSummary
import io.legado.app.model.SourceCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.catch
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

/** 书源状态筛选维度 */
private enum class SourceFilter(val label: String) {
    All("全部"),
    Enabled("已启用"),
    Disabled("已禁用"),
    Valid("可用"),
    Invalid("失效"),
    Pending("待校验"),
}

private val sourceListFilters = listOf(SourceFilter.All, SourceFilter.Enabled, SourceFilter.Disabled)

private data class SourceCounts(
    val total: Int,
    val enabled: Int,
    val valid: Int,
    val invalid: Int,
) {
    operator fun get(filter: SourceFilter): Int = when (filter) {
        SourceFilter.All -> total
        SourceFilter.Enabled -> enabled
        SourceFilter.Disabled -> total - enabled
        SourceFilter.Valid -> valid
        SourceFilter.Invalid -> invalid
        SourceFilter.Pending -> total - valid - invalid
    }
}

/**
 * 书源管理页（极简白灰蓝精修版）：
 * - 空态：居中展示统一 EmptyState（「探索书源广场」+「手动导入」），不设顶栏
 * - 列表态：首行即概览条（启用统计 + 校验进度 + 书源广场 + 「更多」菜单：校验/导入/批量），下方状态筛选 + 按响应时间排序 + 轻量 AppSwitch
 * - 批量模式：勾选、全选、批量启用/禁用/校验所选/删除，带底部吸底操作栏
 */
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

    // 列表本地筛选与排序
    var selectedFilter by remember { mutableStateOf(SourceFilter.All) }
    var sortByRespondTime by remember { mutableStateOf(false) }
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

    fun selectFilter(filter: SourceFilter) {
        if (filter == selectedFilter) return
        selectedFilter = filter
        listState.requestScrollToItem(0)
    }

    fun exitSelection() {
        selecting = false
        selectedUrls = emptySet()
    }

    fun selectGroup(group: SourceGroup) {
        if (group == selectedGroup) return
        selectedGroup = group
        selectedFilter = SourceFilter.All
        exitSelection()
        listState.requestScrollToItem(0)
        when (group) {
            SourceGroup.Novel -> onSelectChannel(ContentChannel.Novel)
            SourceGroup.Comic -> onSelectChannel(ContentChannel.Comic)
            SourceGroup.Other -> Unit
        }
    }

    // ===== 书源可用性校验（搜索 → 详情 → 目录 → 正文，四步全过才算可用） =====
    val checkStates by LegadoEngine.sourceCheckStates.collectAsState()
    var showCheckDialog by remember { mutableStateOf(false) }
    var checkTargets by remember { mutableStateOf(emptySet<String>()) }
    var checkStartedAt by remember { mutableStateOf(0L) }
    var checkRunning by remember { mutableStateOf(false) }
    var checkStopped by remember { mutableStateOf(false) }
    var checkJob by remember { mutableStateOf<Job?>(null) }
    val checkTotal = checkTargets.size
    val checkedCount = checkTargets.count { url ->
        checkStates[url]?.let { !it.running && it.checkedAt >= checkStartedAt } == true
    }
    val okCount = checkTargets.count { url ->
        checkStates[url]?.let { it.ok == true && it.checkedAt >= checkStartedAt } == true
    }
    val groupUrlSet = remember(groupSources) { groupSources.map { it.bookSourceUrl }.toSet() }
    val counts = remember(groupSources, checkStates) {
        var enabled = 0
        var valid = 0
        var invalid = 0
        groupSources.forEach { source ->
            if (source.enabled) enabled++
            when (checkStates[source.bookSourceUrl]?.ok) {
                true -> valid++
                false -> invalid++
                null -> Unit
            }
        }
        SourceCounts(groupSources.size, enabled, valid, invalid)
    }
    val checkRelevantToGroup = checkRunning || checkTargets.any { it in groupUrlSet }
    val batchResult = "可用 ${numberFormat.format(okCount)} · 失效 ${numberFormat.format(checkedCount - okCount)}"
    val batchProgress = "${numberFormat.format(checkedCount)} / ${numberFormat.format(checkTotal)}"
    val checkStatusText = when {
        checkTotal == 0 || !checkRelevantToGroup -> null
        checkRunning -> "校验中 $batchProgress"
        checkStopped -> "校验已停止 $batchProgress · $batchResult"
        checkedCount < checkTotal -> "校验中断 $batchProgress · $batchResult"
        okCount == counts.valid && checkedCount - okCount == counts.invalid -> "校验完成"
        else -> "本次校验完成 · $batchResult"
    }

    LaunchedEffect(loadAttempt) {
        loading = true
        loadFailed = false
        LegadoEngine.observeSourceSummaries().catch {
            loadFailed = true
            loading = false
        }.collect {
            sources = it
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

    /** 校验指定书源列表（当前分栏的启用源或批量勾选源） */
    fun startCheck(targets: List<String>, keyword: String, sourceType: Int?) {
        if (checkRunning) return
        if (targets.isEmpty()) {
            Toast.makeText(context, "当前分类没有可校验的已启用书源", Toast.LENGTH_SHORT).show()
            return
        }
        LegadoEngine.setSourceCheckKeywordFor(sourceType, keyword)
        showCheckDialog = false
        checkTargets = targets.toSet()
        checkStartedAt = System.currentTimeMillis()
        checkRunning = true
        checkStopped = false
        checkJob = scope.launch {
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
                checkRunning = false
            }
        }
    }

    /** 停止校验 */
    fun stopCheck() {
        if (checkRunning) checkStopped = true
        checkJob?.cancel()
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

    // 过滤与排序计算（仅作用于当前分栏）
    val availableFilters = if (selecting) SourceFilter.entries else sourceListFilters
    val sortedSources = remember(groupSources, sortByRespondTime) {
        if (sortByRespondTime) groupSources.sortedBy { it.respondTime } else groupSources
    }
    val displayedSources = remember(sortedSources, selectedFilter, checkStates) {
        when (selectedFilter) {
            SourceFilter.All -> sortedSources
            SourceFilter.Enabled -> sortedSources.filter { it.enabled }
            SourceFilter.Disabled -> sortedSources.filter { !it.enabled }
            SourceFilter.Valid -> sortedSources.filter { checkStates[it.bookSourceUrl]?.ok == true }
            SourceFilter.Invalid -> sortedSources.filter { checkStates[it.bookSourceUrl]?.ok == false }
            SourceFilter.Pending -> sortedSources.filter { checkStates[it.bookSourceUrl]?.ok == null }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background)
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                start = PagePadding,
                end = PagePadding,
                top = PageTopPadding,
                // 批量模式底部有吸底操作栏，预留空间避免最后一行被遮挡
                bottom = if (selecting) 132.dp else ModuleSpacing,
            ),
        ) {
            if (selecting) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "已选 ${selectedUrls.size}",
                            style = AppType.largeTitle,
                            color = colors.primaryText,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { exitSelection() }) {
                            Text("取消", style = AppType.body, color = colors.accent)
                        }
                    }
                }
            }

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
                else -> {
                    // 顶部一级类型分栏：小说源 / 漫画源（如有音频或文件源再显示「其他」）
                    if (!selecting) {
                        item {
                            SourceGroupSegmentedBar(
                                groups = availableGroups,
                                selected = selectedGroup,
                                countFor = { group ->
                                    when (group) {
                                        SourceGroup.Novel -> novelSources.size
                                        SourceGroup.Comic -> comicSources.size
                                        SourceGroup.Other -> otherSources.size
                                    }
                                },
                                numberFormat = numberFormat,
                                onSelect = ::selectGroup,
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                    if (groupSources.isEmpty()) {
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
                    } else {
                        // 概览条：当前分栏的状态统计 + 书源广场 + 「更多」（校验/导入/批量）
                        if (!selecting) {
                            item {
                                SourceOverviewBar(
                                    title = selectedGroup.title,
                                    counts = counts,
                                    numberFormat = numberFormat,
                                    checkStatus = checkStatusText,
                                    selectedFilter = selectedFilter,
                                    onCheckFilterClick = { filter ->
                                        selectFilter(if (selectedFilter == filter) SourceFilter.All else filter)
                                    },
                                    onOpenMarket = { onOpenMarket(marketChannel) },
                                    onCheck = { showCheckDialog = true },
                                    onImport = { showImportMenu = true },
                                    onBatchSelect = { selecting = true },
                                )
                            }
                        }
                        // 状态筛选胶囊 + 响应排序开关
                        item {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                availableFilters.forEach { filter ->
                                    AppFilterChip(
                                        label = "${filter.label} ${numberFormat.format(counts[filter])}",
                                        selected = selectedFilter == filter,
                                        onClick = { selectFilter(filter) },
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (sortByRespondTime) colors.accentSoft else colors.groupBackground)
                                        .border(
                                            0.5.dp,
                                            if (sortByRespondTime) colors.accent else colors.cardBorder,
                                            CircleShape,
                                        )
                                        .clickable { sortByRespondTime = !sortByRespondTime }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Sort,
                                        contentDescription = null,
                                        tint = if (sortByRespondTime) colors.accent else colors.secondaryText,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (sortByRespondTime) "响应优先" else "默认序",
                                        style = AppType.caption,
                                        color = if (sortByRespondTime) colors.accent else colors.secondaryText,
                                    )
                                }
                            }
                        }
                        item { Spacer(Modifier.height(12.dp)) }
                        if (displayedSources.isEmpty()) {
                            item {
                                EmptyState(
                                    icon = Icons.Outlined.Search,
                                    title = "没有匹配的书源",
                                    description = "当前筛选条件下没有书源，切换筛选条件试试",
                                    modifier = Modifier.padding(top = 48.dp),
                                    actions = listOf(
                                        EmptyStateAction("重置筛选", {
                                            selectFilter(SourceFilter.All)
                                        }),
                                    ),
                                )
                            }
                        } else {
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
                                        onSelect = select,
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
                                        modifier = Modifier.padding(start = 16.dp),
                                    )
                                }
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
                    val targets = selectedUrls.toList()
                    exitSelection()
                    startCheck(
                        targets = targets,
                        keyword = LegadoEngine.sourceCheckKeywordFor(selectedGroup.sourceType)
                            .ifBlank { SourceCheck.DEFAULT_KEYWORD },
                        sourceType = selectedGroup.sourceType,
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
        CheckSourceDialog(
            title = "校验${selectedGroup.title}",
            initialKeyword = LegadoEngine.sourceCheckKeywordFor(selectedGroup.sourceType),
            running = checkRunning,
            statusText = checkStatusText,
            hasRecords = checkStates.any { it.value.ok != null },
            onDismiss = { showCheckDialog = false },
            onStart = { keyword ->
                val targets = groupSources.filter { it.enabled }.map { it.bookSourceUrl }
                startCheck(targets, keyword, selectedGroup.sourceType)
            },
            onStop = { stopCheck() },
            onClear = {
                LegadoEngine.clearSourceChecks()
                checkTargets = emptySet()
                checkStopped = false
                if (selectedFilter == SourceFilter.Valid || selectedFilter == SourceFilter.Invalid) {
                    selectFilter(SourceFilter.All)
                }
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

/** 书源顶部类型分栏胶囊：小说源 / 漫画源（如有其他类型动态追加） */
@Composable
private fun SourceGroupSegmentedBar(
    groups: List<SourceGroup>,
    selected: SourceGroup,
    countFor: (SourceGroup) -> Int,
    numberFormat: NumberFormat,
    onSelect: (SourceGroup) -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(colors.secondaryBackground)
            .padding(3.dp),
    ) {
        groups.forEach { group ->
            val active = group == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (active) colors.cardBackground else Color.Transparent)
                    .clickable { onSelect(group) }
                    .padding(vertical = 8.dp, horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${group.label} (${numberFormat.format(countFor(group))})",
                    style = AppType.caption.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (active) colors.accent else colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 书脊总览与可点击的校验结果。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceOverviewBar(
    title: String,
    counts: SourceCounts,
    numberFormat: NumberFormat,
    checkStatus: String?,
    selectedFilter: SourceFilter,
    onCheckFilterClick: (SourceFilter) -> Unit,
    onOpenMarket: () -> Unit,
    onCheck: () -> Unit,
    onImport: () -> Unit,
    onBatchSelect: () -> Unit,
) {
    val colors = AppTheme.colors
    val statuses = listOf(
        SourceFilter.Valid to colors.statusOk,
        SourceFilter.Invalid to colors.statusError,
        SourceFilter.Pending to colors.secondaryText.copy(alpha = 0.65f),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .groupCardSurface(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, style = AppType.bodyEmphasis, color = colors.primaryText)
                    SourceSpines(counts.total, statuses.map { (filter, color) -> counts[filter] to color })
                }
                Text(
                    text = "已启用 ${numberFormat.format(counts.enabled)} / ${numberFormat.format(counts.total)}",
                    style = AppType.caption,
                    color = colors.secondaryText,
                )
            }
            Spacer(Modifier.width(4.dp))
            SourceOverviewActions(onOpenMarket, onCheck, onImport, onBatchSelect)
        }
        if (checkStatus != null) {
            Text(
                text = checkStatus,
                style = AppType.caption,
                color = colors.secondaryText,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
            )
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = colors.divider,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 1.dp),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            statuses.forEach { (filter, color) ->
                val label = buildAnnotatedString {
                    append(filter.label)
                    append(" ")
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(numberFormat.format(counts[filter]))
                    }
                }
                val selected = selectedFilter == filter
                Row(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .widthIn(min = 48.dp)
                        .clip(AppShapes.Small)
                        .background(if (selected) colors.accent.copy(alpha = 0.10f) else Color.Transparent)
                        .selectable(selected = selected, role = Role.Button, onClick = { onCheckFilterClick(filter) })
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                ) {
                    Box(
                        Modifier
                            .size(width = 4.dp, height = 9.dp)
                            .background(color, RoundedCornerShape(1.dp)),
                    )
                    Text(
                        text = label,
                        style = AppType.caption,
                        color = if (selected) colors.accent else colors.primaryText,
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceSpines(total: Int, segments: List<Pair<Int, Color>>) {
    Canvas(Modifier.size(width = 62.dp, height = 12.dp)) {
        if (total == 0 || size.width <= 0f) return@Canvas
        if (total <= 20) {
            val gap = minOf(0.8.dp.toPx(), size.width / (total * 2))
            val spineWidth = (size.width - (total - 1) * gap) / total
            var index = 0
            for ((count, color) in segments) {
                repeat(count) {
                    val height = size.height - (index % 4).dp.toPx()
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(index * (spineWidth + gap), size.height - height),
                        size = Size(spineWidth, height),
                        cornerRadius = CornerRadius(0.8.dp.toPx()),
                    )
                    index++
                }
            }
        } else {
            val visibleSegments = segments.filter { (count, _) -> count > 0 }
            // 给少量结果留出可见宽度，其余空间按占比分配。
            val minimumWidth = minOf(2.dp.toPx(), size.width / visibleSegments.size)
            val proportionalWidth = size.width - visibleSegments.size * minimumWidth
            val height = 7.dp.toPx()
            var left = 0f
            for ((count, color) in visibleSegments) {
                val width = minimumWidth + proportionalWidth * count / total
                drawRect(
                    color = color,
                    topLeft = Offset(left, (size.height - height) / 2f),
                    size = Size(width, height),
                )
                left += width
            }
        }
    }
}

@Composable
private fun SourceOverviewActions(
    onOpenMarket: () -> Unit,
    onCheck: () -> Unit,
    onImport: () -> Unit,
    onBatchSelect: () -> Unit,
) {
    val colors = AppTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .widthIn(max = 128.dp)
                .heightIn(min = 44.dp)
                .clip(CircleShape)
                .background(colors.accent.copy(alpha = 0.10f))
                .clickable(role = Role.Button, onClick = onOpenMarket)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Storefront,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = "书源广场",
                style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                color = colors.accent,
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = "更多操作",
                    tint = colors.secondaryText,
                    modifier = Modifier.size(20.dp),
                )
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
            .combinedClickable(
                onClick = { if (selecting) onSelect() },
                onLongClick = onLongPress,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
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
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (source.enabled) colors.statusOk else colors.divider),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = extractHost(source.bookSourceUrl),
                    style = AppType.caption,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!selecting) {
                    checkState?.let { state ->
                        Spacer(Modifier.width(8.dp))
                        CheckBadge(state)
                    }
                }
            }
        }
        Spacer(Modifier.width(12.dp))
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
        state.ok == true -> "可用 ${formatElapsed(state.elapsedMs)}" to colors.statusOk
        state.timeout -> "超时" to colors.statusWarning
        state.ok == false -> "失效" to colors.statusError
        else -> return
    }
    Box(
        modifier = Modifier
            .clip(AppShapes.Small)
            .background(color.copy(alpha = 0.12f))
            .clickable(enabled = !state.running) {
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
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = AppType.badge,
            color = color,
            maxLines = 1,
        )
    }
}

/** 耗时显示：10 秒内留一位小数（慢源差异看得见），之后取整秒 */
private fun formatElapsed(ms: Long): String =
    if (ms < 10_000) "%.1fs".format(ms / 1000.0) else "${ms / 1000}s"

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
