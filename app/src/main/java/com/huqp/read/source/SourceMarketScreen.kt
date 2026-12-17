package com.huqp.read.source

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huqp.read.reader.model.ContentChannel
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.ModuleSpacing
import com.huqp.read.ui.components.PagePadding
import com.huqp.read.ui.components.SubPageTopBar
import com.huqp.read.ui.components.groupCardSurface
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import io.legado.app.LegadoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 合集条目的导入状态：空闲可点 / 导入中 / 已导入（带数量） */
private sealed interface MarketImportState {
    data object Idle : MarketImportState
    data object Importing : MarketImportState
    data class Done(val count: Int) : MarketImportState
}

/**
 * 书源广场（内置 yuedu.miaogongzi.net/gx.html 全部合集）：
 * 按「小说合集 / 漫画合集」分区展示，从漫画入口进入时自动定位到漫画合集；
 * 每条目「一键导入」直连 JSON 导入引擎书库，底部以极简脚注承接，点击「免责声明」拉起底部抽屉查看详情。
 */
@Composable
fun SourceMarketScreen(
    initialChannel: ContentChannel = ContentChannel.Novel,
    onBack: () -> Unit,
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedChannel by rememberSaveable { mutableStateOf(initialChannel) }
    var showDisclaimerSheet by rememberSaveable { mutableStateOf(false) }
    // key = 条目 url（目录内唯一）
    val importStates = remember { mutableStateMapOf<String, MarketImportState>() }

    val novelEntries = remember { SourceMarketCatalog.entries.filter { it.channel == ContentChannel.Novel } }
    val comicEntries = remember { SourceMarketCatalog.entries.filter { it.channel == ContentChannel.Comic } }
    val visibleEntries = if (selectedChannel == ContentChannel.Comic) comicEntries else novelEntries

    fun import(entry: SourceMarketEntry) {
        if (importStates[entry.url] is MarketImportState.Importing) return
        importStates[entry.url] = MarketImportState.Importing
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { LegadoEngine.importSourcesFromUrl(entry.url) }
            }
            result.fold(
                onSuccess = { count ->
                    importStates[entry.url] = MarketImportState.Done(count)
                    Toast.makeText(context, "「${entry.name}」导入 $count 个书源", Toast.LENGTH_SHORT).show()
                },
                onFailure = { e ->
                    // 允许重试：状态回空闲
                    importStates[entry.url] = MarketImportState.Idle
                    Toast.makeText(context, "「${entry.name}」导入失败：${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                },
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        SubPageTopBar(title = "书源广场", onBack = onBack)

        MarketChannelBar(
            selected = selectedChannel,
            novelCount = novelEntries.size,
            comicCount = comicEntries.size,
            onSelect = { selectedChannel = it },
            modifier = Modifier.padding(horizontal = PagePadding, vertical = 6.dp),
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = PagePadding,
                end = PagePadding,
                top = 8.dp,
                bottom = ModuleSpacing,
            ),
        ) {
            item { EntryListCard(visibleEntries, importStates, onClick = ::import) }
            item { MarketDisclaimerFooter(onOpenDisclaimer = { showDisclaimerSheet = true }) }
        }
    }

    if (showDisclaimerSheet) {
        DisclaimerBottomSheet(onDismiss = { showDisclaimerSheet = false })
    }
}

/** 广场分区胶囊：小说合集 / 漫画合集 */
@Composable
private fun MarketChannelBar(
    selected: ContentChannel,
    novelCount: Int,
    comicCount: Int,
    onSelect: (ContentChannel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(colors.secondaryBackground)
            .padding(3.dp),
    ) {
        val items = listOf(
            ContentChannel.Novel to "小说合集 ($novelCount)",
            ContentChannel.Comic to "漫画合集 ($comicCount)",
        )
        items.forEach { (channel, label) ->
            val active = channel == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (active) colors.cardBackground else Color.Transparent)
                    .clickable { onSelect(channel) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = AppType.caption.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (active) colors.accent else colors.secondaryText,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 底部极简来源脚注 + 可点击的「免责声明」入口 */
@Composable
private fun MarketDisclaimerFooter(onOpenDisclaimer: () -> Unit) {
    val colors = AppTheme.colors
    val footerStyle = AppType.caption.copy(fontSize = 12.sp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${SourceMarketCatalog.FOOTER_HINT} · ",
            style = footerStyle,
            color = colors.secondaryText.copy(alpha = 0.72f),
        )
        Text(
            text = "免责声明",
            style = footerStyle.copy(fontWeight = FontWeight.Medium),
            color = colors.accent,
            modifier = Modifier
                .clip(AppShapes.Small)
                .clickable(onClick = onOpenDisclaimer)
                .padding(horizontal = 4.dp, vertical = 4.dp),
        )
    }
}

/** 免责声明圆角底部抽屉（视觉对齐设置页 OptionPickerSheet） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DisclaimerBottomSheet(onDismiss: () -> Unit) {
    val colors = AppTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = AppShapes.Sheet,
        containerColor = colors.cardBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = PagePadding, end = PagePadding, bottom = 20.dp),
        ) {
            Text(
                text = "免责声明",
                style = AppType.moduleTitle,
                color = colors.primaryText,
            )
            Spacer(Modifier.height(14.dp))
            SourceMarketCatalog.disclaimerSections.forEachIndexed { index, section ->
                if (index > 0) Spacer(Modifier.height(12.dp))
                Text(
                    text = section.title,
                    style = AppType.bodyEmphasis,
                    color = colors.primaryText,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = section.body,
                    style = AppType.caption.copy(lineHeight = 20.sp),
                    color = colors.secondaryText,
                )
            }
            Spacer(Modifier.height(20.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Medium)
                    .background(colors.secondaryBackground)
                    .clickable(onClick = onDismiss)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "我知道了",
                    style = AppType.bodyEmphasis,
                    color = colors.primaryText,
                )
            }
        }
    }
}

/** 合集列表：整卡承载，行间 0.5dp 分隔线（对齐 SourceScreen 书源列表样式） */
@Composable
private fun EntryListCard(
    entries: List<SourceMarketEntry>,
    importStates: Map<String, MarketImportState>,
    onClick: (SourceMarketEntry) -> Unit,
) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .groupCardSurface(),
    ) {
        entries.forEachIndexed { index, entry ->
            EntryRow(entry, importStates[entry.url] ?: MarketImportState.Idle, onClick)
            if (index < entries.lastIndex) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = colors.divider,
                    modifier = Modifier.padding(start = 20.dp),
                )
            }
        }
    }
}

/** 合集行：左侧标题 + 标签/更新信息，右侧「一键导入」胶囊按钮 */
@Composable
private fun EntryRow(
    entry: SourceMarketEntry,
    state: MarketImportState,
    onClick: (SourceMarketEntry) -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.name,
                    style = AppType.bodyEmphasis,
                    color = colors.primaryText,
                    modifier = Modifier.weight(1f, fill = false),
                )
                entry.tags.forEach { tag ->
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = tag,
                        style = AppType.caption,
                        color = colors.secondaryText,
                        modifier = Modifier
                            .clip(AppShapes.Small)
                            .background(colors.divider.copy(alpha = 0.35f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            val caption = listOf(entry.updated, entry.countLabel)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (caption.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = caption,
                    style = AppType.caption,
                    color = colors.secondaryText,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        ImportPill(state, enabled = state !is MarketImportState.Importing) { onClick(entry) }
    }
}

/** 「一键导入」胶囊按钮：导入中变灰禁用，成功后显示已导入数量 */
@Composable
private fun ImportPill(
    state: MarketImportState,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val (text, bg, fg) = when (state) {
        MarketImportState.Idle -> Triple("一键导入", colors.accent, colors.onAccent)
        MarketImportState.Importing -> Triple("导入中…", colors.divider, colors.secondaryText)
        is MarketImportState.Done ->
            Triple("已导入 ${state.count}", colors.divider.copy(alpha = 0.35f), colors.statusOk)
    }
    Text(
        text = text,
        style = AppType.caption,
        color = fg,
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}
