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
 * 背景主题精简四档：净白 / 番茄柔黄 / 茶青护眼 / 深色夜间（对齐 iOS `BackgroundTheme`）。
 * 原「纸质书（PaperBook）」与「暖炭（SoftDark）」已分别并入「番茄柔黄」与「深色夜间」的色调档，
 * 经 [fromStoredName] 保持旧版持久化存档 100% 向后兼容。
 */
enum class BackgroundTheme(
    val shortLabel: String,
    val fullLabel: String,
    val isDark: Boolean,
) {
    PaperWhite("净白", "净白浅色", false),
    WarmCream("柔黄", "番茄柔黄", false),
    EyeGreen("护眼", "茶青护眼", false),
    PureBlack("夜间", "深色夜间", true),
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
        WarmCream -> when (tone) {
            BackgroundTone.Light -> "清浅"
            BackgroundTone.Standard -> "柔黄"
            BackgroundTone.Deep -> "暖黄"
        }
        EyeGreen -> when (tone) {
            BackgroundTone.Light -> "暖豆"
            BackgroundTone.Standard -> "茶青"
            BackgroundTone.Deep -> "深松"
        }
        PureBlack -> when (tone) {
            BackgroundTone.Light -> "暖炭"
            BackgroundTone.Standard -> "深炭"
            BackgroundTone.Deep -> "纯黑"
        }
    }

    companion object {
        /** 面板与设置页展示顺序：净白 → 柔黄（番茄）→ 护眼 → 夜间 */
        val displayOrder: List<BackgroundTheme> = listOf(
            PaperWhite, WarmCream, EyeGreen, PureBlack,
        )

        /** 兼容旧版 6 档存档：PaperBook → WarmCream，SoftDark → PureBlack */
        fun fromStoredName(raw: String?): BackgroundTheme = when (raw) {
            "PaperWhite" -> PaperWhite
            "WarmCream", "PaperBook" -> WarmCream
            "EyeGreen" -> EyeGreen
            "PureBlack", "SoftDark" -> PureBlack
            else -> PaperWhite
        }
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

/** 翻页模式：水平平移 / 仿真卷页 / 上下连续滚动 */
enum class PageTurnMode { Slide, Curl, Scroll }

/** 阅读偏好快照，阅读页据此实时重排 */
data class ReaderSettings(
    val fontSize: Float = DEFAULT_FONT_SIZE,
    /**
     * 底层行高倍率（`lineHeightPx = fontSizePx * lineSpacing`）。
     * UI 按 Office 单倍行距（`1.5 × 字号`）标定为 `1.0x`，范围 `0.8x ~ 2.0x`（底层 `1.20 ~ 3.00`）。
     */
    val lineSpacing: Float = DEFAULT_LINE_SPACING,
    /**
     * 字符间距（相对 `em` 字宽比例，`letterSpacingPx = letterSpacing * emPx`）。
     * 范围 `-0.10 ~ +0.50`（即 `-10% ~ +50%`，默认 `0.0` 标准字距）。
     */
    val letterSpacing: Float = DEFAULT_LETTER_SPACING,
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
    /** 换算后的 Office 标定行距倍数（0.8x ~ 2.0x，1.0x = Office 单倍行距） */
    val officeLineSpacing: Float
        get() = ((lineSpacing / OFFICE_LINE_SPACING_BASE) * 10f)
            .let { kotlin.math.round(it) / 10f }
            .coerceIn(MIN_OFFICE_LINE_SPACING, MAX_OFFICE_LINE_SPACING)

    companion object {
        const val DEFAULT_FONT_SIZE = 17f
        const val MIN_FONT_SIZE = 14f
        const val MAX_FONT_SIZE = 26f

        /** Office 默认单倍行距基准（中文 Word 默认五号字对齐网格 15.6pt / 10.5pt ≈ 1.50×字号） */
        const val OFFICE_LINE_SPACING_BASE = 1.5f
        const val DEFAULT_OFFICE_LINE_SPACING = 1.0f
        const val MIN_OFFICE_LINE_SPACING = 0.8f
        const val MAX_OFFICE_LINE_SPACING = 2.0f
        const val OFFICE_LINE_SPACING_STEP = 0.1f

        const val DEFAULT_LINE_SPACING = DEFAULT_OFFICE_LINE_SPACING * OFFICE_LINE_SPACING_BASE
        const val MIN_LINE_SPACING = MIN_OFFICE_LINE_SPACING * OFFICE_LINE_SPACING_BASE
        const val MAX_LINE_SPACING = MAX_OFFICE_LINE_SPACING * OFFICE_LINE_SPACING_BASE

        const val DEFAULT_LETTER_SPACING = 0f
        const val MIN_LETTER_SPACING = -0.10f
        const val MAX_LETTER_SPACING = 0.50f
        const val LETTER_SPACING_STEP = 0.05f

        /** Office 倍数（0.8 ~ 2.0，步进 0.1）转底层字号行高倍率（1.20 ~ 3.00） */
        fun lineSpacingFromOffice(officeMultiple: Float): Float {
            val snapped = (kotlin.math.round(officeMultiple * 10f) / 10f)
                .coerceIn(MIN_OFFICE_LINE_SPACING, MAX_OFFICE_LINE_SPACING)
            return snapped * OFFICE_LINE_SPACING_BASE
        }

        /** 将字距吸附到 5% 步进并限制在合法范围 [-0.10, +0.50] */
        fun snapLetterSpacing(value: Float): Float {
            val steps = kotlin.math.round(value / LETTER_SPACING_STEP)
            return (steps * LETTER_SPACING_STEP).coerceIn(MIN_LETTER_SPACING, MAX_LETTER_SPACING)
        }

        fun formatOfficeLineSpacing(officeMultiple: Float): String =
            String.format(java.util.Locale.ROOT, "%.1fx", officeMultiple)

        fun formatLetterSpacing(value: Float): String {
            val pct = kotlin.math.round(value * 100f).toInt()
            return when {
                pct == 0 -> "标准"
                pct > 0 -> "+$pct%"
                else -> "$pct%"
            }
        }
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
        val LETTER_SPACING = floatPreferencesKey("letter_spacing")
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
            fontSize = (p[Keys.FONT_SIZE] ?: ReaderSettings.DEFAULT_FONT_SIZE)
                .coerceIn(ReaderSettings.MIN_FONT_SIZE, ReaderSettings.MAX_FONT_SIZE),
            lineSpacing = (p[Keys.LINE_SPACING] ?: ReaderSettings.DEFAULT_LINE_SPACING)
                .coerceIn(ReaderSettings.MIN_LINE_SPACING, ReaderSettings.MAX_LINE_SPACING),
            letterSpacing = (p[Keys.LETTER_SPACING] ?: ReaderSettings.DEFAULT_LETTER_SPACING)
                .coerceIn(ReaderSettings.MIN_LETTER_SPACING, ReaderSettings.MAX_LETTER_SPACING),
            backgroundTheme = BackgroundTheme.fromStoredName(p[Keys.BACKGROUND_THEME]),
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

    suspend fun setOfficeLineSpacing(officeMultiple: Float) {
        setLineSpacing(ReaderSettings.lineSpacingFromOffice(officeMultiple))
    }

    suspend fun setLetterSpacing(value: Float) {
        context.readerDataStore.edit {
            it[Keys.LETTER_SPACING] = ReaderSettings.snapLetterSpacing(value)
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
