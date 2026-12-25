package com.huqp.read.reader.prefs

import com.huqp.read.reader.ui.ReaderPaperStyle
import com.huqp.read.reader.ui.paletteFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderBackgroundThemeTest {
    @Test
    fun cycleCoversAllFourThemesInDisplayOrder() {
        val order = BackgroundTheme.displayOrder
        assertEquals(4, order.size)
        assertEquals(BackgroundTheme.entries.size, order.size)
        var cursor = order.first()
        val visited = mutableListOf<BackgroundTheme>()
        repeat(order.size) {
            visited.add(cursor)
            cursor = cursor.nextInCycle()
        }
        assertEquals(order, visited)
        assertEquals(order.first(), cursor)
    }

    @Test
    fun legacyThemeNamesMigrateCleanly() {
        assertEquals(BackgroundTheme.WarmCream, BackgroundTheme.fromStoredName("PaperBook"))
        assertEquals(BackgroundTheme.WarmCream, BackgroundTheme.fromStoredName("WarmCream"))
        assertEquals(BackgroundTheme.PureBlack, BackgroundTheme.fromStoredName("SoftDark"))
        assertEquals(BackgroundTheme.PureBlack, BackgroundTheme.fromStoredName("PureBlack"))
        assertEquals(BackgroundTheme.PaperWhite, BackgroundTheme.fromStoredName("Unknown"))
    }

    @Test
    fun defaultReaderSettingsEnableTactilePaperOptions() {
        val defaults = ReaderSettings()
        assertEquals(BackgroundTheme.PaperWhite, defaults.backgroundTheme)
        assertEquals(BackgroundTone.Standard, defaults.backgroundTone)
        assertEquals(PaperTexture.Book, defaults.paperTexture)
        assertTrue(defaults.pageVignette)
    }

    @Test
    fun darkPalettesSuppressPaperTextureAndVignetteWhileLightPalettesPreserveThem() {
        val fanqieCream = paletteFor(
            theme = BackgroundTheme.WarmCream,
            tone = BackgroundTone.Standard,
            paperTexture = PaperTexture.Book,
            pageVignette = true,
        )
        assertFalse(fanqieCream.isDark)
        assertEquals(0xEBE5CE, fanqieCream.backgroundHex)
        assertEquals(ReaderPaperStyle.Clean, fanqieCream.paperStyle)
        assertEquals(PaperTexture.Book, fanqieCream.effectivePaperTexture)
        assertTrue(fanqieCream.effectivePageVignette)

        val dark = paletteFor(
            theme = BackgroundTheme.PureBlack,
            tone = BackgroundTone.Light,
            paperTexture = PaperTexture.Book,
            pageVignette = true,
        )
        assertTrue(dark.isDark)
        assertEquals(0x23201D, dark.backgroundHex)
        assertEquals(ReaderPaperStyle.None, dark.paperStyle)
        assertEquals(PaperTexture.None, dark.effectivePaperTexture)
        assertFalse(dark.effectivePageVignette)
    }
}
