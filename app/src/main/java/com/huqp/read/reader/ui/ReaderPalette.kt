package com.huqp.read.reader.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.huqp.read.reader.prefs.AppThemeMode
import com.huqp.read.reader.prefs.BackgroundTheme
import com.huqp.read.reader.prefs.ReaderSettings

/**
 * 阅读器局部配色（独立于 App 主题的 ReaderPalette，见 P3 前置决策）。
 * 五档：纸白 / 米黄护眼 / 柔和暗黑 / 纯黑夜间 / 豆沙绿护眼。
 */
data class ReaderPalette(
    val background: Color,
    val text: Color,
    val secondary: Color,
)

fun paletteFor(theme: BackgroundTheme): ReaderPalette = when (theme) {
    BackgroundTheme.PaperWhite -> ReaderPalette(
        background = Color(0xFFFFFFFF),
        text = Color(0xFF1D1D1F),
        secondary = Color(0xFF8E8E93),
    )
    BackgroundTheme.WarmCream -> ReaderPalette(
        background = Color(0xFFF8F1E3),
        text = Color(0xFF3A3226),
        secondary = Color(0xFF9C8F7A),
    )
    // U11 · 柔和暗黑：比纯黑柔和的深灰底
    BackgroundTheme.SoftDark -> ReaderPalette(
        background = Color(0xFF1C1C1E),
        text = Color(0xFFA1A1A6),
        secondary = Color(0xFF6E6E73),
    )
    BackgroundTheme.PureBlack -> ReaderPalette(
        background = Color(0xFF000000),
        text = Color(0xFFC7C7CC),
        secondary = Color(0xFF6E6E73),
    )
    // U11 · 豆沙绿护眼
    BackgroundTheme.EyeGreen -> ReaderPalette(
        background = Color(0xFFC7EDCC),
        text = Color(0xFF2E3B30),
        secondary = Color(0xFF7D8F82),
    )
}

/** 生效主题：开启自动夜间且应用处于深色模式时强制纯黑（不改变存储值） */
@Composable
fun rememberReaderPalette(settings: ReaderSettings): ReaderPalette {
    val systemDark = isSystemInDarkTheme()
    val appDark = when (settings.appThemeMode) {
        AppThemeMode.System -> systemDark
        AppThemeMode.Light -> false
        AppThemeMode.Dark -> true
    }
    val effective = if (settings.autoNightBySystem && appDark) {
        BackgroundTheme.PureBlack
    } else {
        settings.backgroundTheme
    }
    return paletteFor(effective)
}
