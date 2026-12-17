package com.huqp.read.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

private val LightScheme = lightColorScheme(
    primary = LightAppColors.accent,
    onPrimary = LightAppColors.onAccent,
    background = LightAppColors.background,
    onBackground = LightAppColors.primaryText,
    surface = LightAppColors.cardBackground,
    onSurface = LightAppColors.primaryText,
    surfaceVariant = LightAppColors.secondaryBackground,
    onSurfaceVariant = LightAppColors.secondaryText,
    surfaceContainerHigh = LightAppColors.cardBackground,
    outline = LightAppColors.divider,
)

private val DarkScheme = darkColorScheme(
    primary = DarkAppColors.accent,
    onPrimary = DarkAppColors.onAccent,
    background = DarkAppColors.background,
    onBackground = DarkAppColors.primaryText,
    surface = DarkAppColors.cardBackground,
    onSurface = DarkAppColors.primaryText,
    surfaceVariant = DarkAppColors.secondaryBackground,
    onSurfaceVariant = DarkAppColors.secondaryText,
    surfaceContainerHigh = DarkAppColors.cardBackground,
    outline = DarkAppColors.divider,
)

@Composable
fun MYReadTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val appColors = if (darkTheme) DarkAppColors else LightAppColors
    CompositionLocalProvider(LocalAppColors provides appColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            content = content,
        )
    }
}

/** 读取当前 App 自定义色板 */
object AppTheme {
    val colors: AppColors
        @Composable
        get() = LocalAppColors.current
}
