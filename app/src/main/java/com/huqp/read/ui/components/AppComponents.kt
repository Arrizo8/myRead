package com.huqp.read.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.huqp.read.reader.model.ReaderBook
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.AppType

/** 左右安全边距 20，顶部安全内距 8，标题下间距 16，模块纵向间距 22 —— 所有主页面统一基准 */
val PagePadding = 20.dp
val PageTopPadding = 8.dp
val HeaderBottomSpacing = 16.dp
val ModuleSpacing = 22.dp

/**
 * 圆角令牌（全项目统一，新代码不要再写裸数字）：
 * - [Small] 6dp：书封、角标、小标签
 * - [Medium] 10dp：可点击区域波纹、色块、列表行
 * - [Large] 18dp：分组卡片、面板、抽屉
 * - [Sheet] 22dp：底部弹窗顶部圆角
 */
object AppShapes {
    val Small = RoundedCornerShape(6.dp)
    val Medium = RoundedCornerShape(10.dp)
    val Large = RoundedCornerShape(18.dp)
    val Sheet = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
}

/**
 * 分组卡片统一表面修饰：圆角 Large + groupBackground + 极细 cardBorder。
 */
@Composable
fun Modifier.groupCardSurface(): Modifier {
    val colors = AppTheme.colors
    return this
        .clip(AppShapes.Large)
        .background(colors.groupBackground)
        .border(0.5.dp, colors.cardBorder, AppShapes.Large)
}

/**
 * 二级页统一顶栏：返回按钮（40dp 热区）+ 标题 + 可选右侧操作按钮。
 * 供书籍详情、本地导入、书源广场等全屏子页复用。
 */
@Composable
fun SubPageTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
                tint = colors.primaryText,
                modifier = Modifier.size(22.dp),
            )
        }
        if (title.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            Text(
                text = title,
                style = AppType.moduleTitle,
                color = colors.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        actions()
    }
}

/**
 * 极简胶囊开关（44dp × 26dp）：替代偏笨重的 M3 默认 Switch，贴合 iOS 极简阅读器质感。
 */
@Composable
fun AppSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = AppTheme.colors
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.accent else colors.divider,
        label = "switchTrack",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 2.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "switchThumb",
    )
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(width = 44.dp, height = 26.dp)
            .clip(CircleShape)
            .background(if (enabled) trackColor else trackColor.copy(alpha = 0.5f))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
            ) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .shadow(elevation = 1.5.dp, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/**
 * 轻量状态筛选胶囊：用于书架分类筛选与书源状态筛选。
 */
@Composable
fun AppFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (selected) colors.accent else colors.groupBackground)
            .border(
                width = 0.5.dp,
                color = if (selected) colors.accent else colors.cardBorder,
                shape = CircleShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = AppType.caption.copy(
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            ),
            color = if (selected) colors.onAccent else colors.secondaryText,
            maxLines = 1,
        )
    }
}

private data class MainTabItem(
    val label: String,
    val outlinedIcon: ImageVector,
    val filledIcon: ImageVector,
)

private val mainTabs = listOf(
    MainTabItem("书架", Icons.Outlined.AutoStories, Icons.Filled.AutoStories),
    MainTabItem("书源", Icons.Outlined.Explore, Icons.Filled.Explore),
    MainTabItem("设置", Icons.Outlined.Settings, Icons.Filled.Settings),
)

/** 底部 Tab Bar：纯白/深雾底 + 选中态柔和胶囊底托 + 强调色，顶部 0.5dp 极淡分隔线 */
@Composable
fun AppTabBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.cardBackground)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            mainTabs.forEachIndexed { index, item ->
                val isSelected = index == selectedIndex
                val tint = if (isSelected) colors.accent else colors.secondaryText
                val interactionSource = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(AppShapes.Medium)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                        ) { onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (isSelected) colors.accentSoft else Color.Transparent)
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isSelected) item.filledIcon else item.outlinedIcon,
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        style = AppType.tabBarLabel.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = tint,
                    )
                }
            }
        }
    }
}

/**
 * 书封：3:4 比例、6dp 圆角。
 * 书封是画面中唯一允许柔和投影的元素，withShadow 仅在焦点位（编辑推荐大卡）开启。
 */
@Composable
fun BookCover(
    @DrawableRes cover: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    withShadow: Boolean = false,
) {
    val coverBorderColor = AppTheme.colors.primaryText.copy(alpha = 0.10f)
    Image(
        painter = painterResource(cover),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .then(
                if (withShadow) {
                    Modifier.shadow(elevation = 6.dp, shape = AppShapes.Small, clip = false)
                } else {
                    Modifier
                },
            )
            .clip(AppShapes.Small)
            .border(0.5.dp, coverBorderColor, AppShapes.Small),
    )
}

/**
 * 书封兜底：
 * 1. 有网络封面 → coil 加载；加载中显示 groupBackground 占位色块，失败回退文字封面
 * 2. 有内置封面资源（cover != 0）→ 用图
 * 3. 其余（本地导入 / 无封面的在线书）→ 文字封面：
 *    按书名散列选一个沉稳底色，衬线书名居中，底部小字作者。
 */
@Composable
fun BookCoverAuto(
    book: ReaderBook,
    modifier: Modifier = Modifier,
    withShadow: Boolean = false,
) {
    BookCoverAuto(
        title = book.title,
        author = book.author,
        coverUrl = book.coverUrl,
        cover = book.cover,
        modifier = modifier,
        withShadow = withShadow,
    )
}

@Composable
fun BookCoverAuto(
    title: String,
    author: String,
    coverUrl: String?,
    modifier: Modifier = Modifier,
    @DrawableRes cover: Int = 0,
    withShadow: Boolean = false,
) {
    val url = coverUrl?.takeIf { it.isNotBlank() }
    var failed by remember(url) { mutableStateOf(false) }
    val coverBorderColor = AppTheme.colors.primaryText.copy(alpha = 0.10f)
    if (url != null && !failed) {
        Box(
            modifier = modifier
                .then(
                    if (withShadow) {
                        Modifier.shadow(elevation = 6.dp, shape = AppShapes.Small, clip = false)
                    } else {
                        Modifier
                    },
                )
                .clip(AppShapes.Small)
                .background(AppTheme.colors.secondaryBackground),
        ) {
            AsyncImage(
                model = url,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(0.5.dp, coverBorderColor, AppShapes.Small),
            )
        }
    } else if (cover != 0) {
        // 注意：不能用 !isImported 判断 —— 无封面的在线书 isImported=false 但 cover=0，
        // 会走到 painterResource(0) 崩溃
        BookCover(
            cover = cover,
            contentDescription = title,
            modifier = modifier,
            withShadow = withShadow,
        )
    } else {
        TextBookCover(
            title = title,
            author = author,
            modifier = modifier,
            withShadow = withShadow,
        )
    }
}

/**
 * 文字封面（无封面图时的兜底），做得「像一本书」而不是纯色块：
 * - 按书名散列选沉稳底色，自上而下轻微压暗的渐变增加纸面厚度感
 * - 左侧 6dp 书脊：深色渐隐阴影 + 一道高光细线
 * - 书名上下各一道短细线作装饰，衬线书名居中，底部小字作者
 */
@Composable
fun TextBookCover(
    title: String,
    author: String,
    modifier: Modifier = Modifier,
    withShadow: Boolean = false,
) {
    val palette = listOf(
        Color(0xFF5B7B9A), Color(0xFF7A6A8A), Color(0xFF8A7A5B),
        Color(0xFF5B8A76), Color(0xFF9A6A5B), Color(0xFF6A7A9A),
    )
    val bg = palette[(title.hashCode() and Int.MAX_VALUE) % palette.size]
    val coverBorderColor = AppTheme.colors.primaryText.copy(alpha = 0.10f)
    Box(
        modifier = modifier
            .then(
                if (withShadow) {
                    Modifier.shadow(elevation = 6.dp, shape = AppShapes.Small, clip = false)
                } else {
                    Modifier
                },
            )
            .clip(AppShapes.Small)
            .background(
                Brush.verticalGradient(
                    listOf(bg, lerp(bg, Color.Black, 0.18f)),
                ),
            )
            .border(0.5.dp, coverBorderColor, AppShapes.Small),
    ) {
        // 书脊：深色渐隐阴影
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(6.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent),
                    ),
                ),
        )
        // 书脊与封面的折痕高光
        Box(
            modifier = Modifier
                .padding(start = 6.dp)
                .fillMaxHeight()
                .width(1.dp)
                .background(Color.White.copy(alpha = 0.12f)),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            CoverRule()
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                style = AppType.bookTitle,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            CoverRule()
            Spacer(Modifier.weight(1f))
            Text(
                text = author,
                style = AppType.bookAuthor,
                color = Color.White.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 文字封面装饰短线 */
@Composable
private fun CoverRule() {
    Box(
        modifier = Modifier
            .width(20.dp)
            .height(1.dp)
            .background(Color.White.copy(alpha = 0.45f)),
    )
}

/** U13 · 空状态引导按钮：isPrimary 为 true 时用强调色实心按钮，否则描边按钮；enabled=false 作占位入口 */
data class EmptyStateAction(
    val label: String,
    val onClick: () -> Unit,
    val isPrimary: Boolean = false,
    val enabled: Boolean = true,
)

/**
 * U13 · 通用空状态：柔和圆形底托（支持自定义插画或图标）+ 标题 + 说明 + 瘦身层次化引导按钮 + 可选底部文字链。
 * 书架 / 书源 / 搜索无结果 / 本地导入空目录统一使用，自动适配浅色与深色主题。
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actions: List<EmptyStateAction> = emptyList(),
    footerLink: EmptyStateAction? = null,
    footerIcon: ImageVector? = null,
    illustration: (@Composable () -> Unit)? = null,
) {
    val colors = AppTheme.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (illustration != null) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                illustration()
            }
        } else {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = title,
            style = AppType.moduleTitle.copy(fontSize = 18.sp),
            color = colors.primaryText,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = description,
            style = AppType.caption.copy(lineHeight = 21.sp),
            color = colors.secondaryText,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 264.dp),
        )
        if (actions.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            if (actions.size <= 2) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 240.dp)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    actions.forEach { action ->
                        EmptyStateActionButton(
                            action = action,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                ) {
                    actions.forEach { action ->
                        EmptyStateActionButton(
                            action = action,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp),
                        )
                    }
                }
            }
        }
        if (footerLink != null) {
            Spacer(Modifier.height(14.dp))
            TextButton(
                onClick = footerLink.onClick,
                enabled = footerLink.enabled,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (footerIcon != null) {
                    Icon(
                        imageVector = footerIcon,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = footerLink.label,
                    style = AppType.caption.copy(fontWeight = FontWeight.Medium),
                    color = colors.accent,
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptyStateActionButton(
    action: EmptyStateAction,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    if (action.isPrimary) {
        Button(
            onClick = action.onClick,
            enabled = action.enabled,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
            modifier = modifier,
        ) {
            Text(
                text = action.label,
                style = AppType.bodyEmphasis.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        OutlinedButton(
            onClick = action.onClick,
            enabled = action.enabled,
            shape = CircleShape,
            border = BorderStroke(1.dp, colors.cardBorder),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = colors.cardBackground,
                contentColor = colors.primaryText,
                disabledContentColor = colors.secondaryText.copy(alpha = 0.5f),
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
            modifier = modifier,
        ) {
            Text(
                text = action.label,
                style = AppType.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 书架空态定制矢量插画：微倾后方书影 + 纯白书本 + 书脊线 + 亮雾蓝书签飘带。
 */
@Composable
fun BookshelfEmptyIllustration(modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    Canvas(modifier = modifier.size(56.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 2.dp.toPx()

        // 后方书本轮廓（轻微左倾）
        rotate(degrees = -8f, pivot = Offset(w * 0.45f, h * 0.48f)) {
            drawRoundRect(
                color = colors.accent.copy(alpha = 0.35f),
                topLeft = Offset(w * 0.26f, h * 0.20f),
                size = Size(w * 0.41f, h * 0.53f),
                cornerRadius = CornerRadius(4.dp.toPx()),
                style = Stroke(width = stroke),
            )
        }

        // 主书本卡片（纯白/深雾底 + 主色描边）
        val bookLeft = w * 0.30f
        val bookTop = h * 0.23f
        val bookW = w * 0.42f
        val bookH = h * 0.55f
        val corner = CornerRadius(4.5.dp.toPx())
        drawRoundRect(
            color = colors.cardBackground,
            topLeft = Offset(bookLeft, bookTop),
            size = Size(bookW, bookH),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = colors.accent,
            topLeft = Offset(bookLeft, bookTop),
            size = Size(bookW, bookH),
            cornerRadius = corner,
            style = Stroke(width = stroke),
        )

        // 书脊竖线
        val spineX = w * 0.40f
        drawLine(
            color = colors.accent.copy(alpha = 0.45f),
            start = Offset(spineX, bookTop + stroke * 0.5f),
            end = Offset(spineX, bookTop + bookH - stroke * 0.5f),
            strokeWidth = 1.6.dp.toPx(),
        )

        // 书签飘带（亮雾蓝点缀）
        val ribbon = Path().apply {
            moveTo(w * 0.55f, bookTop)
            lineTo(w * 0.55f, h * 0.44f)
            lineTo(w * 0.60f, h * 0.40f)
            lineTo(w * 0.65f, h * 0.44f)
            lineTo(w * 0.65f, bookTop)
            close()
        }
        drawPath(path = ribbon, color = colors.accentSecondary.copy(alpha = 0.92f))

        // 书页纹理短线
        val lineStroke = 1.6.dp.toPx()
        drawLine(
            color = colors.accent.copy(alpha = 0.55f),
            start = Offset(w * 0.47f, h * 0.55f),
            end = Offset(w * 0.63f, h * 0.55f),
            strokeWidth = lineStroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = colors.accent.copy(alpha = 0.55f),
            start = Offset(w * 0.47f, h * 0.63f),
            end = Offset(w * 0.58f, h * 0.63f),
            strokeWidth = lineStroke,
            cap = StrokeCap.Round,
        )
    }
}

/**
 * 书源空态定制矢量插画：探索罗盘外圆 + 虚线刻度内环 + 亮雾蓝菱形指针 + 书源节点。
 */
@Composable
fun SourceEmptyIllustration(modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    Canvas(modifier = modifier.size(56.dp)) {
        val w = size.width
        val h = size.height
        val center = Offset(w * 0.5f, h * 0.5f)
        val stroke = 2.dp.toPx()

        // 罗盘主圆
        drawCircle(
            color = colors.cardBackground,
            radius = w * 0.30f,
            center = center,
        )
        drawCircle(
            color = colors.accent,
            radius = w * 0.30f,
            center = center,
            style = Stroke(width = stroke),
        )

        // 虚线内环
        drawCircle(
            color = colors.accent.copy(alpha = 0.45f),
            radius = w * 0.20f,
            center = center,
            style = Stroke(
                width = 1.3.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.5.dp.toPx(), 3.5.dp.toPx())),
            ),
        )

        // 罗盘菱形指针
        val pointer = Path().apply {
            moveTo(w * 0.61f, h * 0.39f)
            lineTo(w * 0.54f, h * 0.54f)
            lineTo(w * 0.39f, h * 0.61f)
            lineTo(w * 0.46f, h * 0.46f)
            close()
        }
        drawPath(path = pointer, color = colors.accentSecondary.copy(alpha = 0.92f))

        // 中心轴点
        drawCircle(
            color = colors.cardBackground,
            radius = w * 0.036f,
            center = center,
        )
        drawCircle(
            color = colors.accent,
            radius = w * 0.036f,
            center = center,
            style = Stroke(width = 1.5.dp.toPx()),
        )

        // 外围书源节点装饰
        val topRightNode = Offset(w * 0.80f, h * 0.31f)
        drawCircle(color = colors.cardBackground, radius = w * 0.048f, center = topRightNode)
        drawCircle(
            color = colors.accent,
            radius = w * 0.048f,
            center = topRightNode,
            style = Stroke(width = 1.7.dp.toPx(), join = StrokeJoin.Round),
        )
        drawCircle(
            color = colors.accent.copy(alpha = 0.5f),
            radius = w * 0.038f,
            center = Offset(w * 0.20f, h * 0.69f),
        )
    }
}
