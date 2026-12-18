package com.huqp.read.source

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.PagePadding
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import io.legado.app.data.entities.BookSourceSummary
import io.legado.app.model.SourceCheck

@Composable
internal fun SourceListToolbar(
    total: Int,
    inUse: Int,
    onlyInUse: Boolean,
    filters: SourceFilters,
    visibleCount: Int,
    order: SourceOrder,
    onScope: (Boolean) -> Unit,
    onFilter: () -> Unit,
    onSort: () -> Unit,
    onRemoveFilter: (SourceFilters) -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            ScopeTab("全部 $total", !onlyInUse) { onScope(false) }
            ScopeTab("在用 $inUse", onlyInUse) { onScope(true) }
        }
        ToolbarAction(Icons.Outlined.FilterAlt, "筛选", filters.active, onFilter)
        Spacer(Modifier.width(16.dp))
        ToolbarAction(Icons.AutoMirrored.Outlined.Sort, "排序", order != SourceOrder.Default, onSort)
    }
    if (filters.active) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filters.enabled?.let {
                    ActiveFilter(if (it) "已启用" else "已禁用") { onRemoveFilter(filters.copy(enabled = null)) }
                }
                filters.check?.let {
                    ActiveFilter(it.label) { onRemoveFilter(filters.copy(check = null)) }
                }
            }
            Text("$visibleCount 个书源", style = AppType.shelfBookAuthor, color = colors.secondaryText)
        }
    }
}

@Composable
private fun ScopeTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    Box(
        Modifier.heightIn(min = 46.dp).selectable(selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = AppType.body.copy(fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
            color = if (selected) colors.accent else colors.secondaryText,
            modifier = Modifier.padding(vertical = 10.dp),
        )
        if (selected) {
            Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp)
                .size(19.dp, 3.dp).background(colors.accent, CircleShape))
        }
    }
}

@Composable
private fun ToolbarAction(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val tint = if (active) AppTheme.colors.accent else AppTheme.colors.secondaryText
    Row(
        Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, style = AppType.caption, color = tint)
    }
}

@Composable
private fun ActiveFilter(label: String, onRemove: () -> Unit) {
    val colors = AppTheme.colors
    Row(
        Modifier.clip(AppShapes.Medium).background(colors.cardBackground)
            .clickable(role = Role.Button, onClick = onRemove).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = AppType.caption, color = colors.accent)
        Icon(Icons.Outlined.Close, "移除$label", Modifier.size(14.dp), tint = colors.accent)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourcePickerSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = AppTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = AppShapes.Sheet,
        containerColor = colors.cardBackground,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = PagePadding, end = PagePadding, bottom = 18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = AppType.moduleTitle, color = colors.primaryText, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, "关闭", Modifier.size(30.dp)
                        .background(colors.secondaryBackground, CircleShape).padding(6.dp), tint = colors.secondaryText)
                }
            }
            content()
        }
    }
}

@Composable
internal fun SourceSortSheet(current: SourceOrder, onDismiss: () -> Unit, onSelect: (SourceOrder) -> Unit) {
    val colors = AppTheme.colors
    SourcePickerSheet("排序方式", onDismiss) {
        SourceOrder.entries.forEach { item ->
            val selected = current == item
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .selectable(selected, role = Role.RadioButton) { onSelect(item) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(item.label, Modifier.weight(1f), style = AppType.body,
                    color = if (selected) colors.accent else colors.primaryText)
                if (selected) Icon(Icons.Outlined.Check, null, tint = colors.accent)
            }
        }
    }
}

@Composable
internal fun SourceFilterSheet(
    sources: List<BookSourceSummary>,
    states: Map<String, SourceCheck.State>,
    onlyInUse: Boolean,
    current: SourceFilters,
    onDismiss: () -> Unit,
    onApply: (SourceFilters) -> Unit,
) {
    val colors = AppTheme.colors
    var draft by remember(current) { mutableStateOf(current) }
    val counts = remember(sources, states, draft) { SourceFilterCounts(sources, states, draft) }
    SourcePickerSheet("筛选书源", onDismiss) {
        if (onlyInUse) Text("仅筛选书架在用的书源", style = AppType.caption, color = colors.secondaryText)
        FilterGroup("启用状态") {
            FilterOption("全部", counts.all, draft.enabled == null) { draft = draft.copy(enabled = null) }
            FilterOption("已启用", counts.enabled, draft.enabled == true) { draft = draft.copy(enabled = true) }
            FilterOption("已禁用", counts.disabled, draft.enabled == false) { draft = draft.copy(enabled = false) }
        }
        FilterGroup("校验结果") {
            CheckFilter.entries.forEach { check ->
                val dot = when (check) {
                    CheckFilter.Valid -> colors.statusOk
                    CheckFilter.Invalid -> colors.statusError
                    CheckFilter.Pending -> colors.secondaryText
                }
                FilterOption(check.label, counts[check], draft.check == check, dot) {
                    draft = draft.copy(check = if (draft.check == check) null else check)
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(
                onClick = { draft = SourceFilters() },
                modifier = Modifier.weight(1f).heightIn(min = 46.dp).background(colors.secondaryBackground, AppShapes.Medium),
                shape = AppShapes.Medium,
            ) { Text("重置", color = colors.primaryText) }
            Button(
                onClick = { onApply(draft) },
                enabled = counts.matching > 0,
                modifier = Modifier.weight(2.3f).heightIn(min = 46.dp),
                shape = AppShapes.Medium,
            ) { Text(if (counts.matching == 0) "没有匹配的书源" else "查看 ${counts.matching} 个书源") }
        }
    }
}

@Composable
private fun FilterGroup(label: String, options: @Composable RowScope.() -> Unit) {
    Text(label, style = AppType.shelfBookTitle, color = AppTheme.colors.primaryText,
        modifier = Modifier.padding(top = 18.dp, bottom = 10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = options)
}

@Composable
private fun RowScope.FilterOption(
    label: String,
    count: Int,
    selected: Boolean,
    dot: Color? = null,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        Modifier.weight(1f).heightIn(min = 44.dp).clip(AppShapes.Medium)
            .background(if (selected) colors.accentSoft else colors.secondaryBackground.copy(alpha = 0.55f))
            .then(if (selected) Modifier.border(1.dp, colors.accent, AppShapes.Medium) else Modifier)
            .selectable(selected, role = Role.Button, onClick = onClick).padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Spacer(Modifier.size(6.dp).background(dot, CircleShape))
            Spacer(Modifier.width(4.dp))
        }
        Text(
            "$label $count",
            style = AppType.caption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) colors.accent else colors.primaryText,
        )
    }
}
