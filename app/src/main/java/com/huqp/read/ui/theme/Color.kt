package com.huqp.read.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * App 自定义设计色板（现代雾蓝主题）：
 * 浅雾蓝画布 + 纯白卡片层级，主色 #2459A6 / 深色 #5C93E8。
 */
@Immutable
data class AppColors(
    /** 页面背景 */
    val background: Color,
    /** 分组区块、卡片底色 */
    val groupBackground: Color,
    /** 次级底色（胶囊步进器、工具圆底、占位/禁用态底色） */
    val secondaryBackground: Color,
    /** 纯白/深雾卡片（弹窗、底栏、悬浮容器） */
    val cardBackground: Color,
    val primaryText: Color,
    val secondaryText: Color,
    /** 极淡分隔线 */
    val divider: Color,
    /** 分组卡片极淡描边 */
    val cardBorder: Color,
    /** 强调色 / 选中态 / 主按钮底色 */
    val accent: Color,
    /** 柔和强调底色（底栏选中胶囊、空态插画底托、激活态轻底） */
    val accentSoft: Color,
    /** 亮雾蓝点缀（插画双色调装饰） */
    val accentSecondary: Color,
    val onAccent: Color,
    val statusOk: Color,
    val statusWarning: Color,
    val statusError: Color,
)

val LightAppColors = AppColors(
    background = Color(0xFFF3F6FA),
    groupBackground = Color(0xFFFFFFFF),
    secondaryBackground = Color(0xFFE8EDF5),
    cardBackground = Color(0xFFFFFFFF),
    primaryText = Color(0xFF1A2230),
    secondaryText = Color(0xFF6D788A),
    divider = Color(0xFFE4EAF2),
    cardBorder = Color(0xFFE6ECF4),
    accent = Color(0xFF2459A6),
    accentSoft = Color(0xFFE7EFFB),
    accentSecondary = Color(0xFF3B82D6),
    onAccent = Color(0xFFFFFFFF),
    statusOk = Color(0xFF28A745),
    statusWarning = Color(0xFFE59000),
    statusError = Color(0xFFD93B3B),
)

val DarkAppColors = AppColors(
    background = Color(0xFF10141B),
    groupBackground = Color(0xFF19202B),
    secondaryBackground = Color(0xFF242D3B),
    cardBackground = Color(0xFF19202B),
    primaryText = Color(0xFFEBF0F7),
    secondaryText = Color(0xFF8B97AB),
    divider = Color(0xFF263040),
    cardBorder = Color(0xFF232C3B),
    accent = Color(0xFF5C93E8),
    accentSoft = Color(0x295C93E8),
    accentSecondary = Color(0xFF7DB0F7),
    onAccent = Color(0xFF0C131F),
    statusOk = Color(0xFF34C759),
    statusWarning = Color(0xFFFFA51F),
    statusError = Color(0xFFFF5A52),
)

val LocalAppColors = staticCompositionLocalOf { LightAppColors }
