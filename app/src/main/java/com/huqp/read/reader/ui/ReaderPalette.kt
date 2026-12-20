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

    // 2. 纸质书（蒙肯/轻型胶版书纸）
    BackgroundTheme.PaperBook -> when (tone) {
        BackgroundTone.Light -> makePalette(0xF4F1EA, 0xEBE7DD, 0x252320, 0x888278, false, ReaderPaperStyle.Book, paperTexture, pageVignette)
        BackgroundTone.Standard -> makePalette(0xEFEBE2, 0xE5E0D4, 0x262420, 0x847D72, false, ReaderPaperStyle.Book, paperTexture, pageVignette)
        BackgroundTone.Deep -> makePalette(0xEAE5DA, 0xE0DACC, 0x282520, 0x7E776B, false, ReaderPaperStyle.Book, paperTexture, pageVignette)
    }

    // 3. 舒缓古纸（iOS 图书舒缓黄 + 古籍纸结合）
    BackgroundTheme.WarmCream -> when (tone) {
        BackgroundTone.Light -> makePalette(0xEFE1C4, 0xE6D6B4, 0x362C1F, 0x8C7B62, false, ReaderPaperStyle.Antique, paperTexture, pageVignette)
        BackgroundTone.Standard -> makePalette(0xECDCBC, 0xE2D0AC, 0x342A1E, 0x86755D, false, ReaderPaperStyle.Antique, paperTexture, pageVignette)
        BackgroundTone.Deep -> makePalette(0xE6D4B2, 0xDCC7A0, 0x31271B, 0x7E6D55, false, ReaderPaperStyle.Antique, paperTexture, pageVignette)
    }

    // 4. 茶青护眼（低蓝光低饱和护眼纸）
    BackgroundTheme.EyeGreen -> when (tone) {
        BackgroundTone.Light -> makePalette(0xDDE3D6, 0xD2DAC9, 0x273126, 0x727E70, false, ReaderPaperStyle.EyeCare, paperTexture, pageVignette)
        BackgroundTone.Standard -> makePalette(0xD5E0D1, 0xC9D6C4, 0x243126, 0x6C7D6F, false, ReaderPaperStyle.EyeCare, paperTexture, pageVignette)
        BackgroundTone.Deep -> makePalette(0xCAD8C7, 0xBDCEB9, 0x212F24, 0x627466, false, ReaderPaperStyle.EyeCare, paperTexture, pageVignette)
    }

    // 5. 暖炭深色（温和无冷蓝感夜间纸）
    BackgroundTheme.SoftDark -> when (tone) {
        BackgroundTone.Light -> makePalette(0x29241E, 0x332D26, 0xCBC2B4, 0x80776A, true, ReaderPaperStyle.None, PaperTexture.None, false)
        BackgroundTone.Standard -> makePalette(0x23201D, 0x2D2925, 0xC2BBB0, 0x787269, true, ReaderPaperStyle.None, PaperTexture.None, false)
        BackgroundTone.Deep -> makePalette(0x1A1816, 0x24211E, 0xB6B0A6, 0x6F6A62, true, ReaderPaperStyle.None, PaperTexture.None, false)
    }

    // 6. 纯黑夜间（OLED 暗房低眩光）
    BackgroundTheme.PureBlack -> when (tone) {
        BackgroundTone.Light -> makePalette(0x000000, 0x121213, 0xBAB6AE, 0x6C6963, true, ReaderPaperStyle.None, PaperTexture.None, false)
        BackgroundTone.Standard -> makePalette(0x000000, 0x121213, 0xACA8A0, 0x63605B, true, ReaderPaperStyle.None, PaperTexture.None, false)
        BackgroundTone.Deep -> makePalette(0x000000, 0x121213, 0x9B978F, 0x5B5853, true, ReaderPaperStyle.None, PaperTexture.None, false)
    }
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
    val forcedNight = settings.autoNightBySystem && appDark
    val resolvedTheme = if (forcedNight) BackgroundTheme.PureBlack else settings.backgroundTheme
    val resolvedTone = if (forcedNight && settings.backgroundTheme != BackgroundTheme.PureBlack) {
        BackgroundTone.Standard
    } else {
        settings.backgroundTone
    }
    return paletteFor(
        theme = resolvedTheme,
        tone = resolvedTone,
        paperTexture = settings.paperTexture,
        pageVignette = settings.pageVignette,
    )
}
