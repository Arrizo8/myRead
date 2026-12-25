package com.huqp.read.reader.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.huqp.read.reader.prefs.AppThemeMode
import com.huqp.read.reader.prefs.BackgroundTheme
import com.huqp.read.reader.prefs.BackgroundTone
import com.huqp.read.reader.prefs.PaperTexture
import com.huqp.read.reader.prefs.ReaderSettings

/** 纸张程序化纹理风格（不同浅色底对应不同纤维/云纹色调；深色底为 [None]）。 */
enum class ReaderPaperStyle { Clean, Book, Antique, EyeCare, None }

/**
 * 阅读器局部配色（独立于 App 主题的 ReaderPalette，1:1 对齐 iOS `AppTheme.swift`）。
 * 六档背景 × 三档深浅 × 纸感纹理 × 书页边晕自由组合。
 */
data class ReaderPalette(
    val backgroundHex: Int,
    val background: Color,
    val chromeBackground: Color,
    val text: Color,
    val secondary: Color,
    val isDark: Boolean,
    val paperStyle: ReaderPaperStyle,
    val paperTexture: PaperTexture,
    val pageVignette: Boolean,
) {
    /** 实际生效的纸纹强度（深色底保持纯净暗黑不叠加纸纹）。 */
    val effectivePaperTexture: PaperTexture
        get() = if (isDark || paperStyle == ReaderPaperStyle.None) PaperTexture.None else paperTexture

    /** 实际生效的书页边晕（仅浅色背景启用）。 */
    val effectivePageVignette: Boolean
        get() = !isDark && paperStyle != ReaderPaperStyle.None && pageVignette
}

private fun makePalette(
    bg: Int,
    chrome: Int,
    text: Int,
    secondary: Int,
    isDark: Boolean,
    paperStyle: ReaderPaperStyle,
    paperTexture: PaperTexture,
    pageVignette: Boolean,
): ReaderPalette = ReaderPalette(
    backgroundHex = bg,
    background = Color(0xFF000000L or (bg.toLong() and 0xFFFFFFL)),
    chromeBackground = Color(0xFF000000L or (chrome.toLong() and 0xFFFFFFL)),
    text = Color(0xFF000000L or (text.toLong() and 0xFFFFFFL)),
    secondary = Color(0xFF000000L or (secondary.toLong() and 0xFFFFFFL)),
    isDark = isDark,
    paperStyle = paperStyle,
    paperTexture = paperTexture,
    pageVignette = pageVignette,
)

fun paletteFor(
    theme: BackgroundTheme,
    tone: BackgroundTone = BackgroundTone.Standard,
    paperTexture: PaperTexture = PaperTexture.None,
    pageVignette: Boolean = false,
): ReaderPalette = when (theme) {
    // 1. 净白（系统浅色基础）
    BackgroundTheme.PaperWhite -> when (tone) {
        BackgroundTone.Light -> makePalette(0xFFFFFF, 0xF5F5F7, 0x1D1D1F, 0x8E8E93, false, ReaderPaperStyle.Clean, paperTexture, pageVignette)
        BackgroundTone.Standard -> makePalette(0xF9F8F5, 0xF1EFEA, 0x1F1F21, 0x8C8B87, false, ReaderPaperStyle.Clean, paperTexture, pageVignette)
        BackgroundTone.Deep -> makePalette(0xF4F3EF, 0xEAE8E2, 0x232325, 0x8A8985, false, ReaderPaperStyle.Clean, paperTexture, pageVignette)
    }

    // 2. 番茄柔黄（实测番茄小说经典柔米黄，清爽奶油暖底 + 高清晰暖墨黑，使用 Clean 轻盈纸感不发灰发脏）
    BackgroundTheme.WarmCream -> when (tone) {
        BackgroundTone.Light -> makePalette(0xF2ECD8, 0xEAE3CC, 0x241F12, 0x8F8873, false, ReaderPaperStyle.Clean, paperTexture, pageVignette)
        BackgroundTone.Standard -> makePalette(0xEBE5CE, 0xE3DCC2, 0x231E10, 0x8A836E, false, ReaderPaperStyle.Clean, paperTexture, pageVignette)
        BackgroundTone.Deep -> makePalette(0xE4DDBF, 0xDBD3B3, 0x262012, 0x837C67, false, ReaderPaperStyle.Clean, paperTexture, pageVignette)
    }

    // 3. 茶青护眼（低蓝光低饱和护眼纸）
    BackgroundTheme.EyeGreen -> when (tone) {
        BackgroundTone.Light -> makePalette(0xDDE3D6, 0xD2DAC9, 0x273126, 0x727E70, false, ReaderPaperStyle.EyeCare, paperTexture, pageVignette)
        BackgroundTone.Standard -> makePalette(0xD5E0D1, 0xC9D6C4, 0x243126, 0x6C7D6F, false, ReaderPaperStyle.EyeCare, paperTexture, pageVignette)
        BackgroundTone.Deep -> makePalette(0xCAD8C7, 0xBDCEB9, 0x212F24, 0x627466, false, ReaderPaperStyle.EyeCare, paperTexture, pageVignette)
    }

    // 4. 深色夜间（三档色调完整涵盖：暖炭 / 深炭 / OLED 纯黑）
    BackgroundTheme.PureBlack -> when (tone) {
        BackgroundTone.Light -> makePalette(0x23201D, 0x2D2925, 0xC2BBB0, 0x787269, true, ReaderPaperStyle.None, PaperTexture.None, false)
        BackgroundTone.Standard -> makePalette(0x141414, 0x1E1E1E, 0xB6B2AA, 0x6B6862, true, ReaderPaperStyle.None, PaperTexture.None, false)
        BackgroundTone.Deep -> makePalette(0x000000, 0x121213, 0xACA8A0, 0x63605B, true, ReaderPaperStyle.None, PaperTexture.None, false)
    }
}

/** 生效主题：开启自动夜间且应用处于深色模式时强制切 OLED 纯黑（不改变存储值） */
@Composable
fun rememberReaderPalette(settings: ReaderSettings): ReaderPalette {
    val systemDark = isSystemInDarkTheme()
    val appDark = when (settings.appThemeMode) {
        AppThemeMode.System -> systemDark
        AppThemeMode.Light -> false
        AppThemeMode.Dark -> true
    }
    val forcedNight = settings.autoNightBySystem && appDark
    val resolvedTheme = if (forcedNight) BackgroundTheme.PureBlack else settings.backgroundTheme
    val resolvedTone = if (forcedNight) BackgroundTone.Deep else settings.backgroundTone
    return paletteFor(
        theme = resolvedTheme,
        tone = resolvedTone,
        paperTexture = settings.paperTexture,
        pageVignette = settings.pageVignette,
    )
}
