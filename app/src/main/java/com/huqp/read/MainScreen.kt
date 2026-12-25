package com.huqp.read

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.huqp.read.bookshelf.BookSearchState
import com.huqp.read.bookshelf.BookshelfScreen
import com.huqp.read.reader.model.ContentChannel
import com.huqp.read.settings.SettingsScreen
import com.huqp.read.source.SourceScreen
import com.huqp.read.ui.components.AppTabBar
import com.huqp.read.ui.theme.AppTheme
import com.huqp.read.ui.theme.MYReadTheme
import io.legado.app.data.entities.SearchBook

/**
 * 三页骨架导航壳：书架 / 书源 / 设置（保持极简 3 Tab，不设底部快切）。
 * 书架内部采用 B1 单行顶栏在「小说 / 漫画」两个空间之间切换；
 * 切到书源页时默认跟随当前书架频道定位到「小说源 / 漫画源」。
 */
@Composable
fun MainScreen(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    shelfChannel: ContentChannel = ContentChannel.Novel,
    onSelectShelfChannel: (ContentChannel) -> Unit = {},
    sourceChannel: ContentChannel = shelfChannel,
    onSelectSourceChannel: (ContentChannel) -> Unit = {},
    onOpenBook: (String) -> Unit = {},
    onImportClick: () -> Unit = {},
    onOpenSearchBook: (SearchBook) -> Unit = {},
    onOpenMarket: (ContentChannel) -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenOfflineManager: () -> Unit = {},
    importTick: Int = 0,
    // 搜索态由路由壳层持有（进详情再返回不丢结果）；默认值仅供 Preview 使用
    searchState: BookSearchState = remember { BookSearchState() },
    onCheckForUpdates: () -> Unit = {},
    autoUpdateCheck: Boolean? = null,
    onAutoUpdateCheck: (Boolean) -> Unit = {},
) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize(),
        ) {
            when (selectedTab) {
                0 -> BookshelfScreen(
                    channel = shelfChannel,
                    onSelectChannel = onSelectShelfChannel,
                    onOpenBook = onOpenBook,
                    onImportClick = onImportClick,
                    importTick = importTick,
                    searchState = searchState,
                    onOpenSearchBook = onOpenSearchBook,
                    onOpenMarket = onOpenMarket,
                    onOpenHistory = onOpenHistory,
                    onOpenOfflineManager = onOpenOfflineManager,
                )
                1 -> SourceScreen(
                    channel = sourceChannel,
                    onSelectChannel = onSelectSourceChannel,
                    onOpenMarket = onOpenMarket,
                )
                else -> SettingsScreen(
                    onOpenOfflineManager = onOpenOfflineManager,
                    onCheckForUpdates = onCheckForUpdates,
                    autoUpdateCheck = autoUpdateCheck,
                    onAutoUpdateCheck = onAutoUpdateCheck,
                )
            }
        }
        AppTabBar(selectedIndex = selectedTab, onSelect = onSelectTab)
    }
}

@Preview(name = "浅色", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun MainScreenLightPreview() {
    MYReadTheme(darkTheme = false) {
        var tab by remember { mutableIntStateOf(1) }
        MainScreen(selectedTab = tab, onSelectTab = { tab = it })
    }
}

@Preview(name = "深色", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun MainScreenDarkPreview() {
    MYReadTheme(darkTheme = true) {
        var tab by remember { mutableIntStateOf(1) }
        MainScreen(selectedTab = tab, onSelectTab = { tab = it })
    }
}
