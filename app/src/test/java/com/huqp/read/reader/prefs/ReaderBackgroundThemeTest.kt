package com.huqp.read.reader.prefs

import com.huqp.read.reader.ui.ReaderPaperStyle
import com.huqp.read.reader.ui.paletteFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderBackgroundThemeTest {
    @Test
    fun cycleCoversAllSixThemesInDisplayOrder() {
        val order = BackgroundTheme.displayOrder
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
    fun defaultReaderSettingsEnableTactilePaperOptions() {
        val defaults = ReaderSettings()
        assertEquals(BackgroundTheme.PaperWhite, defaults.backgroundTheme)
        assertEquals(BackgroundTone.Standard, defaults.backgroundTone)
        assertEquals(PaperTexture.Book, defaults.paperTexture)
        assertTrue(defaults.pageVignette)
    }

    @Test
    fun darkPalettesSuppressPaperTextureAndVignetteWhileLightPalettesPreserveThem() {
        val antique = paletteFor(
            theme = BackgroundTheme.WarmCream,
            tone = BackgroundTone.Standard,
            paperTexture = PaperTexture.Book,
            pageVignette = true,
        )
        assertFalse(antique.isDark)
        assertEquals(ReaderPaperStyle.Antique, antique.paperStyle)
        assertEquals(PaperTexture.Book, antique.effectivePaperTexture)
        assertTrue(antique.effectivePageVignette)

        val dark = paletteFor(
            theme = BackgroundTheme.SoftDark,
            tone = BackgroundTone.Light,
            paperTexture = PaperTexture.Book,
            pageVignette = true,
        )
        assertTrue(dark.isDark)
        assertEquals(ReaderPaperStyle.None, dark.paperStyle)
        assertEquals(PaperTexture.None, dark.effectivePaperTexture)
        assertFalse(dark.effectivePageVignette)
    }
}
