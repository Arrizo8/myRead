package com.huqp.read.reader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.huqp.read.ui.components.AppShapes
import com.huqp.read.ui.components.AppSwitch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huqp.read.reader.prefs.BackgroundTheme
import com.huqp.read.reader.prefs.BackgroundTone
import com.huqp.read.reader.prefs.PageTurnMode
import com.huqp.read.reader.prefs.PaperTexture
import com.huqp.read.reader.prefs.ReaderPreferences
import com.huqp.read.reader.prefs.ReaderSettings
import com.huqp.read.ui.theme.AppType
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 顶部工具栏：返回 + 书名 + 右侧书架状态。
 *
 * [onShelf] 为 null 表示状态未知（不占位）；false 显示可点的「加入书架」，
 * true 显示灰字「已加书架」。
 */
@Composable
fun ReaderTopBar(
    title: String,
    palette: ReaderPalette,
    onBack: () -> Unit,
    onShelf: Boolean? = null,
    onAddToShelf: (() -> Unit)? = null,
    onSwitchSource: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(palette.chromeBackground.copy(alpha = 0.97f))
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = "返回",
            tint = palette.text,
            modifier = Modifier
                .size(48.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onBack,
                )
                .padding(12.dp),
        )
        Text(
            title,
            fontSize = 17.sp,
            color = palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp, end = 8.dp),
        )
        when (onShelf) {
            true -> Text(
                text = "已加书架",
                fontSize = 13.sp,
                color = palette.secondary,
                modifier = Modifier.padding(end = if (onSwitchSource == null) 16.dp else 4.dp),
            )
            false -> Text(
                text = "加入书架",
                fontSize = 13.sp,
                color = palette.text,
                modifier = Modifier
                    .padding(end = 12.dp)
                    .clip(RoundedCornerShape(50))
                    .background(palette.text.copy(alpha = 0.08f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onAddToShelf?.invoke() }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
            null -> Spacer(Modifier.width(4.dp))
        }
        if (onSwitchSource != null) {
            TextButton(onClick = onSwitchSource) {
                Text("换源", style = AppType.readerChrome, color = palette.text)
            }
        }
    }
}

/**
 * 底部工具栏：目录 / Aa 设置 / 主题三个入口。
 *
 * 不设章节进度条——翻页与跳章走目录抽屉，底部只保留功能入口。
 */
@Composable
fun ReaderBottomBar(
    palette: ReaderPalette,
    onShowToc: () -> Unit,
    onShowSettings: () -> Unit,
    themeLabel: String,
    onCycleTheme: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.chromeBackground.copy(alpha = 0.97f))
            .padding(bottom = 8.dp),
    ) {
        // 三个入口
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BottomBarItem(
                icon = Icons.AutoMirrored.Outlined.FormatListBulleted,
                label = "目录",
                palette = palette,
                onClick = onShowToc,
            )
            BottomBarItem(
                icon = Icons.Outlined.TextFields,
                label = "Aa 设置",
                palette = palette,
                onClick = onShowSettings,
            )
            BottomBarItem(
                icon = Icons.Outlined.Brightness6,
                label = themeLabel,
                palette = palette,
                onClick = onCycleTheme,
            )
        }
    }
}

@Composable
private fun BottomBarItem(
    icon: ImageVector,
    label: String,
    palette: ReaderPalette,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 24.dp, vertical = 6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = palette.text, modifier = Modifier.size(24.dp))
        Text(label, style = AppType.readerTabLabel, color = palette.secondary)
    }
}

/**
 * Aa 阅读设置面板（底部滑出）：字号加减 / 行距 / 五档背景 / 翻页方式 / 跟随系统夜间。
 * 全部写回 DataStore，阅读页实时重排。
 */
@Composable
fun BoxScope.ReaderSettingsPanel(
    visible: Boolean,
    settings: ReaderSettings,
    palette: ReaderPalette,
    prefs: ReaderPreferences,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()

    // 遮罩
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.32f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.chromeBackground, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            // 字号：左右加减按钮调节
            var fontSize by remember(settings.fontSize) {
                mutableFloatStateOf(settings.fontSize)
            }
            fun stepFont(delta: Int) {
                val next = (fontSize.roundToInt() + delta).toFloat().coerceIn(
                    ReaderSettings.MIN_FONT_SIZE, ReaderSettings.MAX_FONT_SIZE,
                )
                if (next != fontSize) {
                    fontSize = next
                    scope.launch { prefs.setFontSize(next) }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("字号", style = AppType.readerChrome, color = palette.secondary)
                Spacer(Modifier.weight(1f))
                FontStepButton(
                    symbol = "−",
                    enabled = fontSize > ReaderSettings.MIN_FONT_SIZE,
                    palette = palette,
                    onClick = { stepFont(-1) },
                )
                Box(
                    modifier = Modifier.width(56.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${fontSize.roundToInt()}",
                        fontSize = 15.sp,
                        color = palette.text,
                    )
                }
                FontStepButton(
                    symbol = "+",
                    enabled = fontSize < ReaderSettings.MAX_FONT_SIZE,
                    palette = palette,
                    onClick = { stepFont(1) },
                )
            }

            // 行距
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Text("行距", style = AppType.readerChrome, color = palette.secondary)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 16.dp),
                ) {
                    listOf("紧凑" to 1.3f, "适中" to 1.5f, "宽松" to 1.9f).forEach { (name, value) ->
                        PanelChip(
                            label = name,
                            selected = kotlin.math.abs(settings.lineSpacing - value) < 0.05f,
                            palette = palette,
                            onClick = { scope.launch { prefs.setLineSpacing(value) } },
                        )
                    }
                }
            }

            // 背景主题（六档：净白 / 纸质 / 舒缓黄 / 护眼 / 暖炭 / 纯黑）
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 12.dp),
            ) {
                Text("背景", style = AppType.readerChrome, color = palette.secondary)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .padding(start = 16.dp)
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                ) {
                    BackgroundTheme.displayOrder.forEach { theme ->
                        ThemeSwatch(
                            name = theme.shortLabel,
                            theme = theme,
                            tone = settings.backgroundTone,
                            selected = settings.backgroundTheme == theme,
                            palette = palette,
                            onClick = { scope.launch { prefs.setBackgroundTheme(theme) } },
                        )
                    }
                }
            }

            // 色调微调（随当前背景切换专属三档）
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 10.dp),
            ) {
                Text("色调", style = AppType.readerChrome, color = palette.secondary)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .padding(start = 16.dp)
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                ) {
                    BackgroundTone.entries.forEach { tone ->
                        ToneChip(
                            theme = settings.backgroundTheme,
                            tone = tone,
                            selected = settings.backgroundTone == tone,
                            palette = palette,
                            onClick = { scope.launch { prefs.setBackgroundTone(tone) } },
                        )
                    }
                }
            }

            // 纸感纹理 + 书页边晕（浅色背景生效，深色下仍可自由预设）
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 10.dp),
            ) {
                Text("纸感", style = AppType.readerChrome, color = palette.secondary)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .padding(start = 16.dp)
                        .weight(1f)
                        .horizontalScroll(rememberScrollState())
                        .alpha(if (palette.isDark) 0.58f else 1f),
                ) {
                    PaperTexture.entries.forEach { texture ->
                        PanelChip(
                            label = texture.shortLabel,
                            selected = settings.paperTexture == texture,
                            palette = palette,
                            compact = true,
                            onClick = { scope.launch { prefs.setPaperTexture(texture) } },
                        )
                    }
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .width(1.dp)
                            .height(16.dp)
                            .background(palette.secondary.copy(alpha = 0.25f)),
                    )
                    PanelChip(
                        label = if (settings.pageVignette) "边晕 开" else "边晕 关",
                        selected = settings.pageVignette,
                        palette = palette,
                        compact = true,
                        onClick = { scope.launch { prefs.setPageVignette(!settings.pageVignette) } },
                    )
                }
            }

            // 翻页方式（U9）：卷页 / 平移
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 12.dp),
            ) {
                Text("翻页", style = AppType.readerChrome, color = palette.secondary)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 16.dp),
                ) {
                    listOf(PageTurnMode.Curl to "卷页", PageTurnMode.Slide to "平移")
                        .forEach { (mode, name) ->
                            PanelChip(
                                label = name,
                                selected = settings.pageTurnMode == mode,
                                palette = palette,
                                onClick = { scope.launch { prefs.setPageTurnMode(mode) } },
                            )
                        }
                }
            }

            // 深色模式时自动切纯黑阅读背景（判定跟随应用外观，与应用设置一致）
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            ) {
                Text("深色模式时背景切纯黑", style = AppType.readerChrome, color = palette.text)
                AppSwitch(
                    checked = settings.autoNightBySystem,
                    onCheckedChange = { scope.launch { prefs.setAutoNightBySystem(it) } },
                )
            }
        }
    }
}

/** 字号加减按钮：圆形描边，到达上下限时置灰不可点 */
@Composable
private fun FontStepButton(
    symbol: String,
    enabled: Boolean,
    palette: ReaderPalette,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .border(
                width = 1.dp,
                color = if (enabled) {
                    palette.secondary.copy(alpha = 0.6f)
                } else {
                    palette.secondary.copy(alpha = 0.18f)
                },
                shape = CircleShape,
            )
            .then(
                if (enabled) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            symbol,
            fontSize = 20.sp,
            color = if (enabled) palette.text else palette.secondary.copy(alpha = 0.35f),
        )
    }
}

@Composable
private fun PanelChip(
    label: String,
    selected: Boolean,
    palette: ReaderPalette,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .background(
                color = if (selected) palette.text.copy(alpha = 0.12f) else Color.Transparent,
                shape = RoundedCornerShape(50),
            )
            .border(
                width = 1.dp,
                color = if (selected) palette.text else palette.secondary.copy(alpha = 0.4f),
                shape = RoundedCornerShape(50),
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = 6.dp),
    ) {
        Text(label, style = AppType.readerChrome, color = palette.text)
    }
}

@Composable
private fun ToneChip(
    theme: BackgroundTheme,
    tone: BackgroundTone,
    selected: Boolean,
    palette: ReaderPalette,
    onClick: () -> Unit,
) {
    val preview = paletteFor(theme, tone)
    val dotColor = if (theme == BackgroundTheme.PureBlack) preview.text else preview.background
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .background(
                color = if (selected) palette.text.copy(alpha = 0.12f) else Color.Transparent,
                shape = RoundedCornerShape(50),
            )
            .border(
                width = 1.dp,
                color = if (selected) palette.text else palette.secondary.copy(alpha = 0.4f),
                shape = RoundedCornerShape(50),
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(11.dp)
                .clip(CircleShape)
                .background(dotColor)
                .border(0.7.dp, palette.secondary.copy(alpha = 0.45f), CircleShape),
        )
        Text(theme.toneLabel(tone), style = AppType.readerChrome, color = palette.text)
    }
}

@Composable
private fun ThemeSwatch(
    name: String,
    theme: BackgroundTheme,
    tone: BackgroundTone,
    selected: Boolean,
    palette: ReaderPalette,
    onClick: () -> Unit,
) {
    val swatch = paletteFor(theme, tone)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        ),
    ) {
        Box(
            modifier = Modifier
                .size(width = 50.dp, height = 34.dp)
                .background(swatch.background, AppShapes.Medium)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) palette.text else palette.secondary.copy(alpha = 0.4f),
                    shape = AppShapes.Medium,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text("Aa", style = AppType.readerChrome, color = swatch.text)
        }
        Text(
            name,
            fontSize = 11.sp,
            color = if (selected) palette.text else palette.secondary,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
