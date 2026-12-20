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

/**
 * 背景主题六档：净白 / 纸质书 / 舒缓古纸 / 茶青护眼 / 暖炭深色 / 纯黑夜间（对齐 iOS `BackgroundTheme`）。
 * 新增项追加在末尾，保持已存枚举名完全向后兼容。
 */
enum class BackgroundTheme(
    val shortLabel: String,
    val fullLabel: String,
    val isDark: Boolean,
) {
    PaperWhite("净白", "净白浅色", false),
    WarmCream("舒缓黄", "舒缓古纸", false),
    SoftDark("暖炭", "暖炭深色", true),
    PureBlack("纯黑", "纯黑夜间", true),
    EyeGreen("护眼", "茶青护眼", false),
    PaperBook("纸质", "纸质书", false),
    ;

    fun nextInCycle(): BackgroundTheme {
        val idx = displayOrder.indexOf(this)
        if (idx < 0) return PaperWhite
        return displayOrder[(idx + 1) % displayOrder.size]
    }

    /** 当前主题下三档深浅微调的专属标签（对齐 iOS `BackgroundTheme.toneLabel`）。 */
    fun toneLabel(tone: BackgroundTone): String = when (this) {
        PaperWhite -> when (tone) {
            BackgroundTone.Light -> "纯白"
            BackgroundTone.Standard -> "柔白"
            BackgroundTone.Deep -> "素白"
        }
        PaperBook -> when (tone) {
            BackgroundTone.Light -> "亮白"
            BackgroundTone.Standard -> "蒙肯"
            BackgroundTone.Deep -> "轻型"
        }
        WarmCream -> when (tone) {
            BackgroundTone.Light -> "明润"
            BackgroundTone.Standard -> "舒缓"
            BackgroundTone.Deep -> "古籍"
        }
        EyeGreen -> when (tone) {
            BackgroundTone.Light -> "暖豆"
            BackgroundTone.Standard -> "茶青"
            BackgroundTone.Deep -> "深松"
        }
        SoftDark -> when (tone) {
            BackgroundTone.Light -> "暖棕"
            BackgroundTone.Standard -> "暖炭"
            BackgroundTone.Deep -> "深炭"
        }
        PureBlack -> when (tone) {
            BackgroundTone.Light -> "偏亮"
            BackgroundTone.Standard -> "适中"
            BackgroundTone.Deep -> "低眩"
        }
    }

    companion object {
        /** 面板与设置页展示顺序：净白 → 纸质 → 舒缓黄 → 护眼 → 暖炭 → 纯黑 */
        val displayOrder: List<BackgroundTheme> = listOf(
            PaperWhite, PaperBook, WarmCream, EyeGreen, SoftDark, PureBlack,
        )
    }
}

/** 背景深浅微调三档（与 [BackgroundTheme] 自由搭配，对齐 iOS `BackgroundTone`）。 */
enum class BackgroundTone { Light, Standard, Deep }

/** 纸张纹理强度：纯色无纹 / 轻柔纸纹 / 实体书纸（对齐 iOS `PaperTexture`）。 */
enum class PaperTexture(val shortLabel: String, val fullLabel: String) {
    None("无纹", "纯色无纹"),
    Soft("轻柔", "轻柔纸纹"),
    Book("实体", "实体书纸"),
}

/** 翻页模式：占位切页 / 仿真卷页（R3 攻坚） */
enum class PageTurnMode { Slide, Curl }

/** 阅读偏好快照，阅读页据此实时重排 */
data class ReaderSettings(
    val fontSize: Float = DEFAULT_FONT_SIZE,
    val lineSpacing: Float = DEFAULT_LINE_SPACING,
    val backgroundTheme: BackgroundTheme = BackgroundTheme.PaperWhite,
    val backgroundTone: BackgroundTone = BackgroundTone.Standard,
    val paperTexture: PaperTexture = PaperTexture.Book,
    val pageVignette: Boolean = true,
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
 * [chapterCount] 保存进度时全书总章数（用于章节更新后精确重算进度）；旧版存档解码为 0。
 */
data class ReadingProgress(
    val chapterIndex: Int,
    val pageIndex: Int,
    val fraction: Float,
    val updatedAt: Long = 0L,
    val chapterCount: Int = 0,
) {
    fun encode(): String = if (chapterCount > 0) {
        "$chapterIndex:$pageIndex:$fraction:$updatedAt:$chapterCount"
    } else {
        "$chapterIndex:$pageIndex:$fraction:$updatedAt"
    }

    /**
     * 按当前书籍总章数 [currentChapterCount] 实时换算全书进度（0~1）。
     *
     * - 已知保存进度时的基准总章数（[chapterCount] 或追更前总章数 [fallbackBaseChapterCount]）
     *   且旧 [fraction] 与 [chapterIndex] 自洽时，按 `(chapterIndex + 章内进度) / currentChapterCount` 精确重算；
     * - 旧版未记录总章数或已脱节的存档，按当前章所在合法区间 `[chapterIndex / N, (chapterIndex + 1) / N]` 修正，
     *   避免章节更新后仍停在旧百分比（如已有新章仍显示 100%）。
     */
    fun resolveFraction(
        currentChapterCount: Int,
        fallbackBaseChapterCount: Int = 0,
    ): Float {
        val clampedSaved = fraction.coerceIn(0f, 1f)
        if (currentChapterCount <= 0) return clampedSaved
        if (chapterIndex < 0) return 0f
        if (chapterIndex >= currentChapterCount) return 1f

        val baseCount = when {
            chapterCount > 0 -> chapterCount
            fallbackBaseChapterCount > 0 -> fallbackBaseChapterCount
            else -> 0
        }
        if (baseCount > 0) {
            if (baseCount == currentChapterCount && chapterCount > 0) {
                return clampedSaved
            }
            val chapterPosition = clampedSaved.toDouble() * baseCount
            val epsilon = 1e-3
            if (chapterPosition in (chapterIndex - epsilon)..(chapterIndex + 1.0 + epsilon)) {
                val normalizedPos = chapterPosition.coerceIn(
                    chapterIndex.toDouble(),
                    chapterIndex + 1.0,
                )
                return (normalizedPos / currentChapterCount).toFloat().coerceIn(0f, 1f)
            }
        }

        val minFraction = chapterIndex.toFloat() / currentChapterCount
        val maxFraction = (chapterIndex + 1f) / currentChapterCount
        return clampedSaved.coerceIn(minFraction, maxFraction)
    }

    /**
     * 展示用已读百分比（0~100）：未读到最后一章时最高显示 99%，避免大书新增少量章节时因精度显示 100%。
     */
    fun displayPercent(currentChapterCount: Int): Int {
        val resolved = resolveFraction(currentChapterCount)
        val raw = (resolved * 100f).toInt().coerceIn(0, 100)
        return if (currentChapterCount > 0 && chapterIndex < currentChapterCount - 1) {
            raw.coerceAtMost(99)
        } else {
            raw
        }
    }

    /**
     * 展示用进度条宽度比例（0~1），与 [displayPercent] 保持一致：未读到最后一章时不拉满。
     */
    fun displayBarFraction(currentChapterCount: Int): Float {
        val resolved = resolveFraction(currentChapterCount)
        return if (currentChapterCount > 0 && chapterIndex < currentChapterCount - 1) {
            resolved.coerceAtMost(0.99f)
        } else {
            resolved
        }
    }

    /**
     * 书籍总章数变化后生成重算后的持久化快照（保留 [updatedAt]，不打乱书架最近阅读排序）。
     * 目录异常短于当前阅读章时不覆写原始基准，避免书源偶发残缺目录破坏已有位置。
     */
    fun rebasedTo(
        newChapterCount: Int,
        previousChapterCount: Int = 0,
    ): ReadingProgress {
        if (newChapterCount <= 0 || chapterIndex !in 0 until newChapterCount) return this
        val updatedFraction = resolveFraction(
            currentChapterCount = newChapterCount,
            fallbackBaseChapterCount = previousChapterCount,
        )
        if (chapterCount == newChapterCount && kotlin.math.abs(fraction - updatedFraction) < 1e-6f) {
            return this
        }
        return copy(
            fraction = updatedFraction,
            chapterCount = newChapterCount,
        )
    }

    companion object {
        const val KEY_PREFIX = "progress_"

        fun decode(raw: String): ReadingProgress? {
            val parts = raw.split(":")
            if (parts.size !in 3..5) return null
            val chapter = parts[0].toIntOrNull() ?: return null
            val page = parts[1].toIntOrNull() ?: return null
            val fraction = parts[2].toFloatOrNull() ?: return null
            val updatedAt = parts.getOrNull(3)?.toLongOrNull() ?: 0L
            val chapterCount = parts.getOrNull(4)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            return ReadingProgress(chapter, page, fraction.coerceIn(0f, 1f), updatedAt, chapterCount)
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
        val BACKGROUND_TONE = stringPreferencesKey("background_tone")
        val PAPER_TEXTURE = stringPreferencesKey("paper_texture")
        val PAGE_VIGNETTE = booleanPreferencesKey("page_vignette")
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
            backgroundTone = p[Keys.BACKGROUND_TONE]
                ?.let { runCatching { BackgroundTone.valueOf(it) }.getOrNull() }
                ?: BackgroundTone.Standard,
            paperTexture = p[Keys.PAPER_TEXTURE]
                ?.let { runCatching { PaperTexture.valueOf(it) }.getOrNull() }
                ?: PaperTexture.Book,
            pageVignette = p[Keys.PAGE_VIGNETTE] ?: true,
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

    suspend fun setBackgroundTone(value: BackgroundTone) {
        context.readerDataStore.edit { it[Keys.BACKGROUND_TONE] = value.name }
    }

    suspend fun setPaperTexture(value: PaperTexture) {
        context.readerDataStore.edit { it[Keys.PAPER_TEXTURE] = value.name }
    }

    suspend fun setPageVignette(value: Boolean) {
        context.readerDataStore.edit { it[Keys.PAGE_VIGNETTE] = value }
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

    /**
     * 书架检查更新后按最新总章数批量同步持久化进度（仅重算百分比与总章数，保持 [ReadingProgress.updatedAt] 不变）。
     * [chapterCountUpdates] 映射：bookId → (最新总章数, 检查前总章数)。
     */
    suspend fun syncChapterCounts(chapterCountUpdates: Map<String, Pair<Int, Int>>) {
        if (chapterCountUpdates.isEmpty()) return
        context.readerDataStore.edit { prefs ->
            chapterCountUpdates.forEach { (bookId, counts) ->
                val (newCount, previousCount) = counts
                if (newCount <= 0) return@forEach
                val key = stringPreferencesKey(ReadingProgress.KEY_PREFIX + bookId)
                val current = prefs[key]?.let(ReadingProgress::decode) ?: return@forEach
                val rebased = current.rebasedTo(
                    newChapterCount = newCount,
                    previousChapterCount = previousCount,
                )
                if (rebased != current) {
                    prefs[key] = rebased.encode()
                }
            }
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
