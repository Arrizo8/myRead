package com.huqp.read.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import com.huqp.read.reader.prefs.AppThemeMode
import com.huqp.read.reader.prefs.BackgroundTheme
import com.huqp.read.reader.prefs.BackgroundTone
import com.huqp.read.reader.prefs.PageTurnMode
import com.huqp.read.reader.prefs.PaperTexture
import com.huqp.read.reader.prefs.ReaderPreferences
import com.huqp.read.reader.prefs.ReaderSettings
import com.huqp.read.reader.ui.paletteFor
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.AppSwitch
import com.huqp.read.ui.components.ModuleSpacing
import com.huqp.read.ui.components.PagePadding
import com.huqp.read.ui.components.PageTopPadding
import com.huqp.read.ui.components.groupCardSurface
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType
import com.huqp.read.ui.theme.MYReadTheme
import io.legado.app.LegadoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs

/** 行距三档，与阅读器 Aa 面板保持一致 */
private val lineSpacingOptions = listOf("紧凑" to 1.3f, "适中" to 1.5f, "宽松" to 1.9f)

private val themeOptions = BackgroundTheme.displayOrder.map { it to it.fullLabel }

private val toneOptions = BackgroundTone.entries

private val paperTextureOptions = PaperTexture.entries

private val pageTurnOptions = listOf(
    PageTurnMode.Curl to "仿真卷页",
    PageTurnMode.Slide to "平移",
)

private val appThemeOptions = listOf(
    AppThemeMode.System to "跟随系统",
    AppThemeMode.Light to "浅色模式",
    AppThemeMode.Dark to "深色模式",
)

/** 底部单选弹窗类型 */
private enum class SettingPickerType {
    AppTheme,
    LineSpacing,
    ReaderBackground,
    BackgroundTone,
    PaperTexture,
    PageTurn,
}

private data class SheetOption(
    val label: String,
    val swatchColor: Color? = null,
)

/**
 * 设置页（极简白灰蓝精修版）：
 * - 统一顶栏节奏与分组间距，全部常用设置一屏内完整呈现，不再被底栏截断
 * - 新增「应用外观（跟随系统 / 浅色 / 深色）」
 * - 以底部圆角单选面板（带背景色卡预览）替代生硬的 DropdownMenu，开关采用轻量 AppSwitch
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onCheckForUpdates: () -> Unit = {},
    autoUpdateCheck: Boolean? = null,
    onAutoUpdateCheck: (Boolean) -> Unit = {},
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    val prefs = remember { ReaderPreferences(context.applicationContext) }
    val settings by prefs.settings.collectAsState(initial = ReaderSettings())
    val scope = rememberCoroutineScope()
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "—"
    }

    // 缓存统计与清理（coil 图片磁盘缓存 + 引擎在线书章节缓存）
    val imageLoader = remember { SingletonImageLoader.get(context.applicationContext) }
    var cacheSize by remember { mutableStateOf<Long?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showCreditsDialog by remember { mutableStateOf(false) }
    var activePicker by remember { mutableStateOf<SettingPickerType?>(null) }

    suspend fun computeCacheSize(): Long = withContext(Dispatchers.IO) {
        val engine = runCatching { LegadoEngine.chapterCacheSize() }.getOrDefault(0L)
        val coil = runCatching {
            val dir = imageLoader.diskCache?.directory?.toFile()
                ?: File(context.applicationContext.cacheDir, "image_cache")
            dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L)
        engine + coil
    }
    LaunchedEffect(Unit) { cacheSize = computeCacheSize() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = PagePadding,
            end = PagePadding,
            top = 14.dp,
            bottom = ModuleSpacing,
        ),
    ) {
        item {
            SettingGroup("阅读与外观") {
                SettingRow(
                    label = "应用外观",
                    onClick = { activePicker = SettingPickerType.AppTheme },
                ) {
                    val currentLabel = appThemeOptions
                        .firstOrNull { it.first == settings.appThemeMode }?.second ?: "跟随系统"
                    TrailingValueArrow(currentLabel)
                }
                GroupDivider()
                SettingRow("字号") {
                    FontStepper(
                        value = settings.fontSize.toInt(),
                        canDec = settings.fontSize > ReaderSettings.MIN_FONT_SIZE,
                        canInc = settings.fontSize < ReaderSettings.MAX_FONT_SIZE,
                        onStep = { delta ->
                            scope.launch { prefs.setFontSize(settings.fontSize + delta) }
                        },
                    )
                }
                GroupDivider()
                SettingRow(
                    label = "行距",
                    onClick = { activePicker = SettingPickerType.LineSpacing },
                ) {
                    val label = lineSpacingOptions
                        .firstOrNull { abs(it.second - settings.lineSpacing) < 0.05f }?.first ?: "自定义"
                    TrailingValueArrow(label)
                }
                GroupDivider()
                SettingRow(
                    label = "阅读背景",
                    onClick = { activePicker = SettingPickerType.ReaderBackground },
                ) {
                    val swatch = paletteFor(settings.backgroundTheme, settings.backgroundTone)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .border(1.5.dp, colors.accent.copy(alpha = 0.35f), CircleShape)
                                .padding(2.5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .background(swatch.background)
                                    .border(0.5.dp, colors.divider, CircleShape),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        TrailingValueArrow(settings.backgroundTheme.fullLabel)
                    }
                }
                GroupDivider()
                SettingRow(
                    label = "背景色调",
                    onClick = { activePicker = SettingPickerType.BackgroundTone },
                ) {
                    val toneSwatch = paletteFor(settings.backgroundTheme, settings.backgroundTone)
                    val dotColor = if (settings.backgroundTheme == BackgroundTheme.PureBlack) {
                        toneSwatch.text
                    } else {
                        toneSwatch.background
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                                .border(0.6.dp, colors.divider, CircleShape),
                        )
                        Spacer(Modifier.width(8.dp))
                        TrailingValueArrow(settings.backgroundTheme.toneLabel(settings.backgroundTone))
                    }
                }
                GroupDivider()
                SettingRow(
                    label = "纸张纹理",
                    onClick = { activePicker = SettingPickerType.PaperTexture },
                ) {
                    TrailingValueArrow(settings.paperTexture.fullLabel)
                }
                GroupDivider()
                SettingRow(
                    label = "书页边晕",
                    subtitle = "浅色背景叠加轻柔书页边缘光影",
                ) {
                    AppSwitch(
                        checked = settings.pageVignette,
                        onCheckedChange = { scope.launch { prefs.setPageVignette(it) } },
                    )
                }
                GroupDivider()
                SettingRow(
                    label = "深色模式纯黑背景",
                    subtitle = "开启后自动覆盖当前阅读底色",
                ) {
                    AppSwitch(
                        checked = settings.autoNightBySystem,
                        onCheckedChange = { scope.launch { prefs.setAutoNightBySystem(it) } },
                    )
                }
                GroupDivider()
                SettingRow(
                    label = "翻页方式",
                    onClick = { activePicker = SettingPickerType.PageTurn },
                ) {
                    val label = pageTurnOptions
                        .firstOrNull { it.first == settings.pageTurnMode }?.second ?: "仿真卷页"
                    TrailingValueArrow(label)
                }
            }
        }

        item { Spacer(Modifier.height(18.dp)) }
        item {
            SettingGroup("通用与关于") {
                SettingRow("清除缓存", onClick = { if (!clearing) showClearDialog = true }) {
                    Text(
                        text = when {
                            clearing -> "清理中…"
                            cacheSize == null -> "统计中…"
                            else -> formatBytes(cacheSize ?: 0L)
                        },
                        style = AppType.body,
                        color = colors.secondaryText,
                    )
                }
                GroupDivider()
                SettingRow("检查更新", onClick = onCheckForUpdates) {
                    TrailingValueArrow("v$versionName")
                }
                GroupDivider()
                if (autoUpdateCheck != null) {
                    SettingRow("自动检查更新", subtitle = "每天最多检查一次，有新版本时提醒") {
                        AppSwitch(checked = autoUpdateCheck, onCheckedChange = onAutoUpdateCheck)
                    }
                    GroupDivider()
                }
                SettingRow("开源致谢", onClick = { showCreditsDialog = true }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = colors.secondaryText,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(16.dp))
            Text(
                text = "MyRead · 黄金屋 $versionName",
                style = AppType.caption,
                color = colors.secondaryText,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // 统一底部单选面板（替代 Material DropdownMenu）
    activePicker?.let { picker ->
        val (title, options, selectedIndex) = when (picker) {
            SettingPickerType.AppTheme -> Triple(
                "应用外观",
                appThemeOptions.map { SheetOption(it.second) },
                appThemeOptions.indexOfFirst { it.first == settings.appThemeMode },
            )
            SettingPickerType.LineSpacing -> Triple(
                "阅读行距",
                lineSpacingOptions.map { SheetOption(it.first) },
                lineSpacingOptions.indexOfFirst { abs(it.second - settings.lineSpacing) < 0.05f },
            )
            SettingPickerType.ReaderBackground -> Triple(
                "阅读背景",
                themeOptions.map { (theme, name) ->
                    SheetOption(name, swatchColor = paletteFor(theme, settings.backgroundTone).background)
                },
                themeOptions.indexOfFirst { it.first == settings.backgroundTheme },
            )
            SettingPickerType.BackgroundTone -> Triple(
                "背景色调（${settings.backgroundTheme.shortLabel}）",
                toneOptions.map { tone ->
                    val tonePalette = paletteFor(settings.backgroundTheme, tone)
                    val dotColor = if (settings.backgroundTheme == BackgroundTheme.PureBlack) {
                        tonePalette.text
                    } else {
                        tonePalette.background
                    }
                    SheetOption(settings.backgroundTheme.toneLabel(tone), swatchColor = dotColor)
                },
                toneOptions.indexOf(settings.backgroundTone),
            )
            SettingPickerType.PaperTexture -> Triple(
                "纸张纹理",
                paperTextureOptions.map { SheetOption(it.fullLabel) },
                paperTextureOptions.indexOf(settings.paperTexture),
            )
            SettingPickerType.PageTurn -> Triple(
                "翻页方式",
                pageTurnOptions.map { SheetOption(it.second) },
                pageTurnOptions.indexOfFirst { it.first == settings.pageTurnMode },
            )
        }
        OptionPickerSheet(
            title = title,
            options = options,
            selectedIndex = selectedIndex,
            onSelect = { idx ->
                activePicker = null
                scope.launch {
                    when (picker) {
                        SettingPickerType.AppTheme ->
                            prefs.setAppThemeMode(appThemeOptions[idx].first)
                        SettingPickerType.LineSpacing ->
                            prefs.setLineSpacing(lineSpacingOptions[idx].second)
                        SettingPickerType.ReaderBackground ->
                            prefs.setBackgroundTheme(themeOptions[idx].first)
                        SettingPickerType.BackgroundTone ->
                            prefs.setBackgroundTone(toneOptions[idx])
                        SettingPickerType.PaperTexture ->
                            prefs.setPaperTexture(paperTextureOptions[idx])
                        SettingPickerType.PageTurn ->
                            prefs.setPageTurnMode(pageTurnOptions[idx].first)
                    }
                }
            },
            onDismiss = { activePicker = null },
        )
    }

    if (showClearDialog) {
        AlertDialog(
            shape = AppShapes.Large,
            onDismissRequest = { if (!clearing) showClearDialog = false },
            title = { Text("清除缓存") },
            text = {
                Text(
                    text = "将删除在线书正文缓存与图片缓存（共 ${formatBytes(cacheSize ?: 0L)}）。" +
                        "\n书架、书源与阅读进度不受影响。",
                    style = AppType.body,
                    color = colors.primaryText,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !clearing,
                    onClick = {
                        clearing = true
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { LegadoEngine.clearChapterCache() }
                                runCatching {
                                    imageLoader.diskCache?.directory?.toFile()
                                        ?.takeIf { it.exists() }
                                        ?.listFiles()
                                        ?.forEach { it.deleteRecursively() }
                                }
                            }
                            cacheSize = computeCacheSize()
                            clearing = false
                            showClearDialog = false
                        }
                    },
                ) { Text("清除", color = colors.statusError) }
            },
            dismissButton = {
                TextButton(enabled = !clearing, onClick = { showClearDialog = false }) {
                    Text("取消")
                }
            },
        )
    }

    if (showCreditsDialog) {
        AlertDialog(
            shape = AppShapes.Large,
            onDismissRequest = { showCreditsDialog = false },
            title = { Text("开源致谢") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    listOf(
                        "legado" to "阅读 3.0 —— 书源引擎与分章规则的开源参考实现（GPL-3.0）",
                        "legadoT" to "legado 社区重构版 —— Rhino 模块与经典结构对照来源",
                        "htmlunit-core-js" to "HtmlUnit 维护的 Rhino fork —— 书源 JavaScript 引擎",
                        "icu4j (CharsetDetector)" to "ICU 字符集检测 —— TXT 编码识别",
                    ).forEachIndexed { index, (name, desc) ->
                        if (index > 0) Spacer(Modifier.height(12.dp))
                        Text(name, style = AppType.bodyEmphasis, color = colors.primaryText)
                        Spacer(Modifier.height(2.dp))
                        Text(desc, style = AppType.caption, color = colors.secondaryText)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCreditsDialog = false }) { Text("好") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionPickerSheet(
    title: String,
    options: List<SheetOption>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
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
                .padding(start = 12.dp, end = 12.dp, bottom = 20.dp),
        ) {
            Text(
                text = title,
                style = AppType.moduleTitle,
                color = colors.primaryText,
                modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
            )
            options.forEachIndexed { index, option ->
                val selected = index == selectedIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Medium)
                        .clickable { onSelect(index) }
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (option.swatchColor != null) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(option.swatchColor)
                                .border(0.8.dp, colors.divider, CircleShape),
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(
                        text = option.label,
                        style = if (selected) AppType.bodyEmphasis else AppType.body,
                        color = if (selected) colors.accent else colors.primaryText,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrailingValueArrow(text: String) {
    val colors = AppTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            style = AppType.body,
            color = colors.secondaryText,
        )
        Spacer(Modifier.width(2.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.secondaryText,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 字节数转可读文本（B / KB / MB / GB，1 位小数） */
private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.ROOT, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.ROOT, "%.1f MB", mb)
    return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0)
}

/** iOS 分组列表：组标题 13 次要色，组体为 Large 圆角卡带微边 */
@Composable
private fun SettingGroup(title: String, content: @Composable () -> Unit) {
    val colors = AppTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = AppType.caption,
            color = colors.secondaryText,
            modifier = Modifier.padding(start = 4.dp),
        )
        Spacer(Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .groupCardSurface(),
        ) { content() }
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = AppTheme.colors.divider,
        modifier = Modifier.padding(start = 16.dp),
    )
}

/** 设置行：左标签（支持可选副标题）+ 右侧任意控件，最小高度 48dp */
@Composable
private fun SettingRow(
    label: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(
                horizontal = 16.dp,
                vertical = if (subtitle != null) 10.dp else 0.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (subtitle != null) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
            ) {
                Text(label, style = AppType.body, color = colors.primaryText)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = AppType.caption.copy(fontSize = 12.sp),
                    color = colors.secondaryText,
                )
            }
        } else {
            Text(
                text = label,
                style = AppType.body,
                color = colors.primaryText,
                modifier = Modifier.weight(1f),
            )
        }
        trailing()
    }
}

/** 字号胶囊步进器：一体化浅雾底胶囊，− 值 +，到上下限置灰 */
@Composable
private fun FontStepper(
    value: Int,
    canDec: Boolean,
    canInc: Boolean,
    onStep: (Int) -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.secondaryBackground)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton("−", canDec) { onStep(-1) }
        Text(
            text = "$value",
            style = AppType.bodyEmphasis,
            color = colors.primaryText,
            modifier = Modifier.width(34.dp),
            textAlign = TextAlign.Center,
        )
        StepButton("+", canInc) { onStep(1) }
    }
}

@Composable
private fun StepButton(symbol: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val tint = if (enabled) colors.primaryText else colors.secondaryText.copy(alpha = 0.38f)
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = symbol,
            style = AppType.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
            color = tint,
        )
    }
}

@Preview(name = "浅色", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun SettingsScreenLightPreview() {
    MYReadTheme(darkTheme = false) {
        SettingsScreen()
    }
}

@Preview(name = "深色", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun SettingsScreenDarkPreview() {
    MYReadTheme(darkTheme = true) {
        SettingsScreen()
    }
}
