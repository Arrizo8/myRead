package com.huqp.read.reader.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.huqp.read.reader.model.ContentChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** 应用全局外观模式：跟随系统 / 浅色 / 深色 */
enum class AppThemeMode(val label: String) {
    System("跟随系统"),
    Light("浅色"),
    Dark("深色"),
}

/** 背景主题五档：纸白 / 米黄护眼 / 柔和暗黑 / 纯黑夜间 / 豆沙绿护眼（U11 追加在末尾，兼容已存值） */
enum class BackgroundTheme { PaperWhite, WarmCream, SoftDark, PureBlack, EyeGreen }

/** 翻页模式：占位切页 / 仿真卷页（R3 攻坚） */
enum class PageTurnMode { Slide, Curl }

/** 阅读偏好快照，阅读页据此实时重排 */
data class ReaderSettings(
    val fontSize: Float = DEFAULT_FONT_SIZE,
    val lineSpacing: Float = DEFAULT_LINE_SPACING,
    val backgroundTheme: BackgroundTheme = BackgroundTheme.PaperWhite,
    val pageTurnMode: PageTurnMode = PageTurnMode.Curl,
    /** 应用处于深色模式时，阅读背景是否自动切纯黑夜间 */
    val autoNightBySystem: Boolean = true,
    /** 应用全局外观模式（跟随系统 / 浅色 / 深色） */
    val appThemeMode: AppThemeMode = AppThemeMode.System,
) {
    companion object {
        const val DEFAULT_FONT_SIZE = 17f
        const val MIN_FONT_SIZE = 14f
        const val MAX_FONT_SIZE = 26f
        const val DEFAULT_LINE_SPACING = 1.5f
        const val MIN_LINE_SPACING = 1.2f
        const val MAX_LINE_SPACING = 2.2f
    }
}

/**
 * 单本书的阅读进度（R6）。
 * [fraction] 为全书进度 0~1，保存时由阅读器按真实分页算出，书架进度条直接展示。
 * [updatedAt] 最后阅读时间戳（书架「最近阅读」排序依据）；旧版三段式存档解码为 0。
 */
data class ReadingProgress(
    val chapterIndex: Int,
    val pageIndex: Int,
    val fraction: Float,
    val updatedAt: Long = 0L,
) {
    fun encode(): String = "$chapterIndex:$pageIndex:$fraction:$updatedAt"

    companion object {
        const val KEY_PREFIX = "progress_"

        fun decode(raw: String): ReadingProgress? {
            val parts = raw.split(":")
            if (parts.size !in 3..4) return null
            val chapter = parts[0].toIntOrNull() ?: return null
            val page = parts[1].toIntOrNull() ?: return null
            val fraction = parts[2].toFloatOrNull() ?: return null
            val updatedAt = parts.getOrNull(3)?.toLongOrNull() ?: 0L
            return ReadingProgress(chapter, page, fraction.coerceIn(0f, 1f), updatedAt)
        }
    }
}

private val Context.readerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "reader_prefs",
)

/** 阅读偏好读写入口：Flow 读取 + 挂起写入 */
class ReaderPreferences(private val context: Context) {

    private object Keys {
        val FONT_SIZE = floatPreferencesKey("font_size")
        val LINE_SPACING = floatPreferencesKey("line_spacing")
        val BACKGROUND_THEME = stringPreferencesKey("background_theme")
        val PAGE_TURN_MODE = stringPreferencesKey("page_turn_mode")
        val AUTO_NIGHT = booleanPreferencesKey("auto_night_by_system")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val SHELF_CHANNEL = stringPreferencesKey("shelf_channel")
    }

    val settings: Flow<ReaderSettings> = context.readerDataStore.data.map { p ->
        ReaderSettings(
            fontSize = p[Keys.FONT_SIZE] ?: ReaderSettings.DEFAULT_FONT_SIZE,
            lineSpacing = p[Keys.LINE_SPACING] ?: ReaderSettings.DEFAULT_LINE_SPACING,
            backgroundTheme = p[Keys.BACKGROUND_THEME]
                ?.let { runCatching { BackgroundTheme.valueOf(it) }.getOrNull() }
                ?: BackgroundTheme.PaperWhite,
            pageTurnMode = p[Keys.PAGE_TURN_MODE]
                ?.let { runCatching { PageTurnMode.valueOf(it) }.getOrNull() }
                ?: PageTurnMode.Curl,
            autoNightBySystem = p[Keys.AUTO_NIGHT] ?: true,
            appThemeMode = p[Keys.APP_THEME_MODE]
                ?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.System,
        )
    }

    suspend fun setFontSize(value: Float) {
        context.readerDataStore.edit {
            it[Keys.FONT_SIZE] = value.coerceIn(
                ReaderSettings.MIN_FONT_SIZE, ReaderSettings.MAX_FONT_SIZE,
            )
        }
    }

    suspend fun setLineSpacing(value: Float) {
        context.readerDataStore.edit {
            it[Keys.LINE_SPACING] = value.coerceIn(
                ReaderSettings.MIN_LINE_SPACING, ReaderSettings.MAX_LINE_SPACING,
            )
        }
    }

    suspend fun setBackgroundTheme(value: BackgroundTheme) {
        context.readerDataStore.edit { it[Keys.BACKGROUND_THEME] = value.name }
    }

    suspend fun setPageTurnMode(value: PageTurnMode) {
        context.readerDataStore.edit { it[Keys.PAGE_TURN_MODE] = value.name }
    }

    suspend fun setAutoNightBySystem(value: Boolean) {
        context.readerDataStore.edit { it[Keys.AUTO_NIGHT] = value }
    }

    suspend fun setAppThemeMode(value: AppThemeMode) {
        context.readerDataStore.edit { it[Keys.APP_THEME_MODE] = value.name }
    }

    /** 记忆上次停留的书架频道（小说 / 漫画），冷启动自动恢复 */
    val shelfChannel: Flow<ContentChannel> = context.readerDataStore.data.map { p ->
        p[Keys.SHELF_CHANNEL]
            ?.let { runCatching { ContentChannel.valueOf(it) }.getOrNull() }
            ?: ContentChannel.Novel
    }

    suspend fun setShelfChannel(value: ContentChannel) {
        context.readerDataStore.edit { it[Keys.SHELF_CHANNEL] = value.name }
    }

    // ---- R6 · 每本书的阅读进度 ----

    /** 全部书籍进度：bookId → 进度（书架"正在阅读"用） */
    val allProgress: Flow<Map<String, ReadingProgress>> =
        context.readerDataStore.data.map { p ->
            p.asMap().mapNotNull { (key, value) ->
                val name = key.name
                if (name.startsWith(ReadingProgress.KEY_PREFIX) && value is String) {
                    ReadingProgress.decode(value)?.let { name.removePrefix(ReadingProgress.KEY_PREFIX) to it }
                } else {
                    null
                }
            }.toMap()
        }

    /** 单本书进度 Flow */
    fun progress(bookId: String): Flow<ReadingProgress?> =
        context.readerDataStore.data.map { p ->
            p[stringPreferencesKey(ReadingProgress.KEY_PREFIX + bookId)]
                ?.let { ReadingProgress.decode(it) }
        }

    suspend fun saveProgress(bookId: String, progress: ReadingProgress) {
        context.readerDataStore.edit {
            it[stringPreferencesKey(ReadingProgress.KEY_PREFIX + bookId)] = progress.encode()
        }
    }

    /** 清除某本书的阅读进度（从书库删除书籍时一并清理） */
    suspend fun clearProgress(bookId: String) {
        context.readerDataStore.edit {
            it.remove(stringPreferencesKey(ReadingProgress.KEY_PREFIX + bookId))
        }
    }

    // Room 和 DataStore 分开提交。先记下待迁移进度，重启时可以根据 Room 的提交结果补完。
    internal data class PendingSourceSwitch(
        val oldId: String,
        val newId: String,
        val switchedAt: Long,
        val progress: ReadingProgress?,
    )

    private object SourceSwitchKeys {
        val oldId = stringPreferencesKey("source_switch_old_id")
        val newId = stringPreferencesKey("source_switch_new_id")
        val switchedAt = longPreferencesKey("source_switch_time")
        val progress = stringPreferencesKey("source_switch_progress")
    }

    internal suspend fun pendingSourceSwitch(): PendingSourceSwitch? {
        val prefs = context.readerDataStore.data.first()
        return PendingSourceSwitch(
            prefs[SourceSwitchKeys.oldId] ?: return null,
            prefs[SourceSwitchKeys.newId] ?: return null,
            prefs[SourceSwitchKeys.switchedAt] ?: return null,
            prefs[SourceSwitchKeys.progress]?.let(ReadingProgress::decode),
        )
    }

    internal suspend fun stageSourceSwitch(switch: PendingSourceSwitch) {
        context.readerDataStore.edit { prefs ->
            prefs[SourceSwitchKeys.oldId] = switch.oldId
            prefs[SourceSwitchKeys.newId] = switch.newId
            prefs[SourceSwitchKeys.switchedAt] = switch.switchedAt
            switch.progress?.let { prefs[SourceSwitchKeys.progress] = it.encode() }
                ?: prefs.remove(SourceSwitchKeys.progress)
        }
    }

    internal suspend fun finishSourceSwitch(switch: PendingSourceSwitch, committed: Boolean) {
        context.readerDataStore.edit { prefs ->
            if (committed) {
                val key = stringPreferencesKey(ReadingProgress.KEY_PREFIX + switch.newId)
                val current = prefs[key]?.let(ReadingProgress::decode)
                if (current == null || current.updatedAt <= switch.switchedAt) {
                    val progress = switch.progress
                    if (progress == null) prefs.remove(key) else prefs[key] = progress.encode()
                }
                prefs.remove(stringPreferencesKey(ReadingProgress.KEY_PREFIX + switch.oldId))
            }
            prefs.remove(SourceSwitchKeys.oldId)
            prefs.remove(SourceSwitchKeys.newId)
            prefs.remove(SourceSwitchKeys.switchedAt)
            prefs.remove(SourceSwitchKeys.progress)
        }
    }
}
